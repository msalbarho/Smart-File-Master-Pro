package com.smartfilemaster.pro.ui.viewers

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.smartfilemaster.pro.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

enum class TextEncodingChoice(val label: String, val charsetName: String?) {
    AUTO("", null),
    UTF_8("UTF-8", "UTF-8"),
    UTF_16LE("UTF-16LE", "UTF-16LE"),
    UTF_16BE("UTF-16BE", "UTF-16BE"),
    WINDOWS_1256("Windows-1256 (AR)", "windows-1256"),
    ISO_8859_1("ISO-8859-1", "ISO-8859-1"),
}

data class LoadedTextDocument(
    val lines: List<String> = emptyList(),
    val detectedCharset: String = "UTF-8",
    val hadBom: Boolean = false,
    val totalBytes: Long = 0L,
    val loadedBytes: Int = 0,
    val isTruncated: Boolean = false,
    val looksBinary: Boolean = false,
    @StringRes val errorMessageRes: Int? = null,
)

object TextViewerUtils {

    const val DEFAULT_MAX_BYTES = 262_144 // 256 KB
    const val EXTENDED_MAX_BYTES = 1_048_576 // 1 MB hard ceiling

    private val KEYWORD_REGEX = Regex(
        """\b(fun|val|var|class|interface|object|enum|sealed|data|return|if|else|when|for|while|do|try|catch|finally|import|package|public|private|protected|internal|override|suspend|true|false|null|void|int|long|boolean|String|def|async|await|const|let|function|export|from|in|is|not|and|or|SELECT|FROM|WHERE|INSERT|UPDATE|DELETE)\b"""
    )
    private val STRING_REGEX = Regex(""""([^"\\]|\\.)*"|'([^'\\]|\\.)*'""")
    private val NUMBER_REGEX = Regex("""\b\d+(\.\d+)?\b""")
    private val XML_TAG_REGEX = Regex("""</?[A-Za-z0-9_:-]+|/?\s*>""")

    fun loadTextBounded(
        file: File,
        encodingChoice: TextEncodingChoice = TextEncodingChoice.AUTO,
        maxBytes: Int = DEFAULT_MAX_BYTES,
    ): LoadedTextDocument {
        if (!file.exists() || !file.isFile) {
            return LoadedTextDocument(errorMessageRes = R.string.err_file_not_found)
        }
        return runCatching {
            val totalSize = file.length()
            val capped = maxBytes.coerceIn(4096, EXTENDED_MAX_BYTES)
            val baos = ByteArrayOutputStream(minOf(totalSize.toInt().coerceAtLeast(0), capped))
            file.inputStream().use { input ->
                val buf = ByteArray(16384)
                var remaining = capped
                while (remaining > 0) {
                    val read = input.read(buf, 0, minOf(buf.size, remaining))
                    if (read == -1) break
                    baos.write(buf, 0, read)
                    remaining -= read
                }
            }
            val rawBytes = baos.toByteArray()
            val isTruncated = totalSize > rawBytes.size

            decodeBytes(
                rawBytes = rawBytes,
                totalBytes = totalSize,
                isTruncated = isTruncated,
                encodingChoice = encodingChoice,
            )
        }.getOrElse {
            LoadedTextDocument(errorMessageRes = R.string.err_read_failure)
        }
    }

    fun decodeBytes(
        rawBytes: ByteArray,
        totalBytes: Long = rawBytes.size.toLong(),
        isTruncated: Boolean = false,
        encodingChoice: TextEncodingChoice = TextEncodingChoice.AUTO,
    ): LoadedTextDocument {
        if (rawBytes.isEmpty()) {
            return LoadedTextDocument(
                lines = emptyList(),
                detectedCharset = encodingChoice.charsetName ?: "UTF-8",
                totalBytes = totalBytes,
                loadedBytes = 0,
                isTruncated = isTruncated,
            )
        }

        val (bomCharset, bomOffset) = detectBom(rawBytes)
        val (charsetName, dataOffset, hadBom) = when {
            encodingChoice != TextEncodingChoice.AUTO && encodingChoice.charsetName != null -> {
                val offset = if (bomCharset == encodingChoice.charsetName) bomOffset else 0
                Triple(encodingChoice.charsetName, offset, bomCharset != null)
            }
            bomCharset != null -> Triple(bomCharset, bomOffset, true)
            looksLikeUtf16Le(rawBytes) -> Triple("UTF-16LE", 0, false)
            looksLikeUtf16Be(rawBytes) -> Triple("UTF-16BE", 0, false)
            isValidUtf8(rawBytes) -> Triple("UTF-8", 0, false)
            else -> Triple("windows-1256", 0, false)
        }

        val charset = runCatching { Charset.forName(charsetName) }.getOrDefault(Charsets.UTF_8)
        val decoded = String(rawBytes, dataOffset, rawBytes.size - dataOffset, charset)
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val isBinary = isLikelyBinaryText(decoded)
        val lines = if (decoded.isEmpty()) emptyList() else decoded.split('\n')

        return LoadedTextDocument(
            lines = lines,
            detectedCharset = charset.name(),
            hadBom = hadBom,
            totalBytes = totalBytes,
            loadedBytes = rawBytes.size,
            isTruncated = isTruncated,
            looksBinary = isBinary,
        )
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
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return "UTF-16BE" to 2
            }
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return "UTF-16LE" to 2
            }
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
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes))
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

    fun findMatchLines(lines: List<String>, query: String): List<Int> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val result = ArrayList<Int>()
        lines.forEachIndexed { idx, line ->
            if (line.contains(q, ignoreCase = true)) {
                result.add(idx)
            }
        }
        return result
    }

    fun highlightCodeLine(
        line: String,
        extension: String,
        searchQuery: String,
        isDark: Boolean,
    ): AnnotatedString {
        if (line.isEmpty()) return AnnotatedString("")
        val ext = extension.lowercase(Locale.ROOT)
        val keywordColor = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
        val stringColor = if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D)
        val numberColor = if (isDark) Color(0xFFFCD34D) else Color(0xFFB45309)
        val commentColor = if (isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
        val tagColor = if (isDark) Color(0xFF7DD3FC) else Color(0xFF0369A1)
        val matchBg = if (isDark) Color(0xFFEAB308).copy(alpha = 0.36f) else Color(0xFFFDE047)

        return buildAnnotatedString {
            append(line)
            val trimmed = line.trimStart()
            val isCommentLine = (ext in setOf("py", "yaml", "yml", "sh", "ini", "cfg", "conf", "toml", "properties") && trimmed.startsWith("#")) ||
                (ext in setOf("kt", "kts", "java", "js", "mjs", "cjs", "ts", "c", "cpp", "h", "hpp", "cs", "go", "rs", "swift", "dart", "css", "scss") &&
                    (trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*")))

            if (isCommentLine) {
                addStyle(SpanStyle(color = commentColor), 0, line.length)
            } else {
                when (ext) {
                    "xml", "html", "htm", "xhtml" -> {
                        XML_TAG_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
                        }
                        STRING_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = stringColor), m.range.first, m.range.last + 1)
                        }
                    }
                    "json", "jsonc" -> {
                        NUMBER_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = numberColor), m.range.first, m.range.last + 1)
                        }
                        STRING_REGEX.findAll(line).forEach { m ->
                            val isKey = line.drop(m.range.last + 1).trimStart().startsWith(":")
                            addStyle(
                                SpanStyle(color = if (isKey) keywordColor else stringColor),
                                m.range.first,
                                m.range.last + 1,
                            )
                        }
                    }
                    "kt", "kts", "java", "js", "mjs", "cjs", "ts", "py", "c", "cpp", "h", "hpp", "cs", "go", "rs", "swift", "dart", "sql", "yaml", "yml", "css", "scss", "sh" -> {
                        NUMBER_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = numberColor), m.range.first, m.range.last + 1)
                        }
                        KEYWORD_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
                        }
                        STRING_REGEX.findAll(line).forEach { m ->
                            addStyle(SpanStyle(color = stringColor), m.range.first, m.range.last + 1)
                        }
                    }
                }
            }

            val q = searchQuery.trim()
            if (q.isNotEmpty()) {
                var searchFrom = 0
                while (searchFrom < line.length) {
                    val found = line.indexOf(q, startIndex = searchFrom, ignoreCase = true)
                    if (found < 0) break
                    addStyle(
                        SpanStyle(background = matchBg, fontWeight = FontWeight.Bold),
                        found,
                        found + q.length,
                    )
                    searchFrom = found + q.length.coerceAtLeast(1)
                }
            }
        }
    }
}
