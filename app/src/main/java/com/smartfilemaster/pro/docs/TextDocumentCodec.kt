package com.smartfilemaster.pro.docs

import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.ui.viewers.TextEncodingChoice
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.UnmappableCharacterException
import java.util.Locale

enum class LineSeparatorStyle(val sequence: String, val label: String) {
    LF("\n", "LF"),
    CRLF("\r\n", "CRLF"),
    CR("\r", "CR"),
}

data class EditableTextPayload(
    val normalizedText: String,
    val charsetName: String,
    val hadBom: Boolean,
    val lineSeparator: LineSeparatorStyle,
    val totalBytes: Long,
    val baseline: DocumentFileBaseline,
    val isEditable: Boolean,
    val looksBinary: Boolean,
    val isTruncated: Boolean,
    val readOnlyReason: String? = null,
    val errorMessage: String? = null,
)

sealed class TextEncodeResult {
    data class Success(
        val bytes: ByteArray,
        val charsetName: String,
        val includedBom: Boolean,
        val lineSeparator: LineSeparatorStyle,
    ) : TextEncodeResult()

    data class UnmappableCharacters(
        val charsetName: String,
        val reason: String,
    ) : TextEncodeResult()
}

/**
 * Lossless encoding, BOM, and line-separator engine for native offline text/code/CSV editing.
 */
object TextDocumentCodec {

    const val MAX_EDITABLE_BYTES: Long = 1_048_576L // 1 MB safe mobile editing ceiling

    private val EDITABLE_TEXT_EXTENSIONS = setOf(
        "txt", "csv", "tsv", "json", "jsonc", "xml", "xhtml", "html", "htm",
        "css", "scss", "sass", "less", "js", "mjs", "cjs", "jsx", "ts", "tsx",
        "md", "markdown", "yaml", "yml", "ini", "cfg", "conf", "properties",
        "env", "gitignore", "toml", "log", "sql", "kt", "kts", "java", "py",
        "pyw", "c", "cpp", "cc", "h", "hpp", "cs", "go", "rs", "swift", "dart",
        "php", "rb", "sh", "bash", "zsh", "ps1", "gradle", "vue", "svelte",
        "cmake", "pro", "bat", "cmd",
    )

    fun isSafeEditableTextExtension(fileName: String): Boolean {
        val ext = com.smartfilemaster.pro.model.FileCategory.extractCompoundExtension(fileName)
        if (ext.isEmpty()) return true // Extensionless text files allowed when non-binary
        return ext in EDITABLE_TEXT_EXTENSIONS
    }

    fun loadForEditing(
        file: File,
        encodingChoice: TextEncodingChoice = TextEncodingChoice.AUTO,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): EditableTextPayload {
        if (!file.exists() || !file.isFile) {
            return EditableTextPayload(
                normalizedText = "",
                charsetName = "UTF-8",
                hadBom = false,
                lineSeparator = LineSeparatorStyle.LF,
                totalBytes = 0L,
                baseline = saver.captureBaseline(file),
                isEditable = false,
                looksBinary = false,
                isTruncated = false,
                errorMessage = saver.message(R.string.engine_text_missing, "الملف غير موجود"),
            )
        }

        return runCatching {
            val totalBytes = file.length()
            val baseline = saver.captureBaseline(file)
            if (totalBytes > MAX_EDITABLE_BYTES) {
                return@runCatching EditableTextPayload(
                    normalizedText = "",
                    charsetName = "UTF-8",
                    hadBom = false,
                    lineSeparator = LineSeparatorStyle.LF,
                    totalBytes = totalBytes,
                    baseline = baseline,
                    isEditable = false,
                    looksBinary = false,
                    isTruncated = true,
                    readOnlyReason = saver.message(R.string.engine_text_preview_limit, "حجم الملف يتجاوز حد التحرير الآمن (1 MB) — العرض للقراءة فقط"),
                )
            }

            val rawBytes = file.inputStream().use { input ->
                val expected = ByteArray(totalBytes.toInt())
                java.io.DataInputStream(input).readFully(expected)
                if (input.read() != -1) throw java.io.IOException("File size changed while reading")
                expected
            }
            if (DocumentTransactionSaver.sha256Hex(rawBytes) != baseline.sha256) {
                throw java.io.IOException("File changed while reading")
            }
            decodeForEditing(
                rawBytes = rawBytes,
                encodingChoice = encodingChoice,
                baseline = baseline,
                fileWritable = file.canWrite(),
                fileName = file.name,
                messages = saver,
            )
        }.getOrElse { err ->
            EditableTextPayload(
                normalizedText = "",
                charsetName = "UTF-8",
                hadBom = false,
                lineSeparator = LineSeparatorStyle.LF,
                totalBytes = runCatching { file.length() }.getOrDefault(0L),
                baseline = saver.captureBaseline(file),
                isEditable = false,
                looksBinary = false,
                isTruncated = false,
                errorMessage = saver.message(R.string.engine_text_read_failed, "تعذر قراءة الملف: ${err.message ?: "خطأ غير معروف"}"),
            )
        }
    }

    fun decodeForEditing(
        rawBytes: ByteArray,
        encodingChoice: TextEncodingChoice = TextEncodingChoice.AUTO,
        baseline: DocumentFileBaseline = DocumentFileBaseline("", false, 0L, 0L, null),
        fileWritable: Boolean = true,
        fileName: String = "document.txt",
        messages: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): EditableTextPayload {
        if (rawBytes.isEmpty()) {
            val chosen = encodingChoice.charsetName ?: "UTF-8"
            return EditableTextPayload(
                normalizedText = "",
                charsetName = chosen,
                hadBom = false,
                lineSeparator = LineSeparatorStyle.LF,
                totalBytes = 0L,
                baseline = baseline,
                isEditable = fileWritable && isSafeEditableTextExtension(fileName),
                looksBinary = false,
                isTruncated = false,
                readOnlyReason = if (!fileWritable) messages.message(R.string.engine_text_read_only, "الملف للقراءة فقط") else null,
            )
        }

        val (bomCharset, bomOffset) = detectBom(rawBytes)
        val (charsetName, dataOffset, hadBom) = when {
            encodingChoice != TextEncodingChoice.AUTO && encodingChoice.charsetName != null -> {
                val offset = if (bomCharset == encodingChoice.charsetName) bomOffset else 0
                Triple(encodingChoice.charsetName, offset, bomCharset != null && bomCharset == encodingChoice.charsetName)
            }
            bomCharset != null -> Triple(bomCharset, bomOffset, true)
            looksLikeUtf16Le(rawBytes) -> Triple("UTF-16LE", 0, false)
            looksLikeUtf16Be(rawBytes) -> Triple("UTF-16BE", 0, false)
            isValidUtf8(rawBytes) -> Triple("UTF-8", 0, false)
            else -> Triple("windows-1256", 0, false)
        }

        val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
        val rawString = String(rawBytes, dataOffset, rawBytes.size - dataOffset, charset)
            .removePrefix("\uFEFF")

        val isBinary = isLikelyBinaryText(rawString)
        val detectedSep = detectLineSeparator(rawString)
        val normalized = rawString
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val readOnlyReason = when {
            isBinary -> messages.message(R.string.engine_text_binary, "هذا الملف يحتوي على بيانات ثنائية غير نصية ولا يدعم التحرير النصي")
            !isSafeEditableTextExtension(fileName) -> messages.message(R.string.engine_text_type, "نوع الملف غير مصنف كملف نصي قابل للتحرير")
            !fileWritable -> messages.message(R.string.engine_file_read_only, "الملف للقراءة فقط أو لا تتوفر صلاحية الكتابة")
            else -> null
        }

        return EditableTextPayload(
            normalizedText = normalized,
            charsetName = charset.name(),
            hadBom = hadBom,
            lineSeparator = detectedSep,
            totalBytes = rawBytes.size.toLong(),
            baseline = baseline,
            isEditable = readOnlyReason == null,
            looksBinary = isBinary,
            isTruncated = false,
            readOnlyReason = readOnlyReason,
        )
    }

    fun detectLineSeparator(rawText: String): LineSeparatorStyle {
        var crlf = 0
        var lf = 0
        var cr = 0
        var i = 0
        while (i < rawText.length) {
            when (rawText[i]) {
                '\r' -> {
                    if (i + 1 < rawText.length && rawText[i + 1] == '\n') {
                        crlf++
                        i += 2
                        continue
                    } else {
                        cr++
                    }
                }
                '\n' -> lf++
            }
            i++
        }
        return when {
            crlf >= lf && crlf >= cr && crlf > 0 -> LineSeparatorStyle.CRLF
            cr > lf && cr > crlf -> LineSeparatorStyle.CR
            else -> LineSeparatorStyle.LF
        }
    }

    fun encodeForSave(
        normalizedText: String,
        charsetName: String,
        includeBom: Boolean,
        lineSeparator: LineSeparatorStyle,
        messages: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): TextEncodeResult {
        val withOriginalNewlines = if (lineSeparator == LineSeparatorStyle.LF) {
            normalizedText
        } else {
            normalizedText.replace("\n", lineSeparator.sequence)
        }

        val resolvedCharset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
        val canonicalName = resolvedCharset.name().uppercase(Locale.ROOT)
        val encoder = resolvedCharset.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        val encodedPayload = try {
            val buf = encoder.encode(CharBuffer.wrap(withOriginalNewlines))
            ByteArray(buf.remaining()).also { buf.get(it) }
        } catch (_: UnmappableCharacterException) {
            return TextEncodeResult.UnmappableCharacters(
                charsetName = resolvedCharset.name(),
                reason = messages.message(R.string.engine_text_encoding_chars, "النص يحتوي على أحرف أو رموز لا يدعمها الترميز ${resolvedCharset.name()}", resolvedCharset.name()),
            )
        } catch (_: Exception) {
            return TextEncodeResult.UnmappableCharacters(
                charsetName = resolvedCharset.name(),
                reason = messages.message(R.string.engine_text_encoding_failed, "تعذر ترميز النص باستخدام ${resolvedCharset.name()}", resolvedCharset.name()),
            )
        }

        val bomBytes = if (includeBom) bomBytesForCharset(canonicalName) else ByteArray(0)
        val out = ByteArrayOutputStream(bomBytes.size + encodedPayload.size)
        if (bomBytes.isNotEmpty()) out.write(bomBytes)
        out.write(encodedPayload)
        return TextEncodeResult.Success(
            bytes = out.toByteArray(),
            charsetName = resolvedCharset.name(),
            includedBom = bomBytes.isNotEmpty(),
            lineSeparator = lineSeparator,
        )
    }

    private fun bomBytesForCharset(upperName: String): ByteArray {
        return when (upperName) {
            "UTF-8" -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            "UTF-16LE" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            "UTF-16BE" -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            "UTF-32LE" -> byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00)
            "UTF-32BE" -> byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte())
            else -> ByteArray(0)
        }
    }

    private fun detectBom(bytes: ByteArray): Pair<String?, Int> {
        if (bytes.size >= 4) {
            if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() && bytes[2] == 0xFE.toByte() && bytes[3] == 0xFF.toByte()) {
                return "UTF-32BE" to 4
            }
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() && bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()) {
                return "UTF-32LE" to 4
            }
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return "UTF-8" to 3
        }
        if (bytes.size >= 2) {
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return "UTF-16BE" to 2
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return "UTF-16LE" to 2
        }
        return null to 0
    }

    private fun looksLikeUtf16Le(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val sample = minOf(bytes.size, 256)
        var oddZeroes = 0
        var evenNonZeroes = 0
        var i = 0
        while (i + 1 < sample) {
            if (bytes[i] != 0.toByte() && bytes[i + 1] == 0.toByte()) {
                evenNonZeroes++
                oddZeroes++
            }
            i += 2
        }
        return oddZeroes >= 4 && oddZeroes >= (sample / 6) && evenNonZeroes >= 4
    }

    private fun looksLikeUtf16Be(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val sample = minOf(bytes.size, 256)
        var evenZeroes = 0
        var i = 0
        while (i + 1 < sample) {
            if (bytes[i] == 0.toByte() && bytes[i + 1] != 0.toByte()) {
                evenZeroes++
            }
            i += 2
        }
        return evenZeroes >= 4 && evenZeroes >= (sample / 6)
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean {
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isLikelyBinaryText(text: String): Boolean {
        if (text.isEmpty()) return false
        val sampleLen = minOf(text.length, 4096)
        var suspiciousControl = 0
        for (i in 0 until sampleLen) {
            val ch = text[i]
            if (ch == '\u0000' || (ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t')) {
                suspiciousControl++
            }
        }
        return suspiciousControl > (sampleLen * 0.05)
    }
}
