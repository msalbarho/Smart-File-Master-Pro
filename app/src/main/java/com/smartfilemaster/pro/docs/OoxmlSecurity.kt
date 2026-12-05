package com.smartfilemaster.pro.docs

import com.smartfilemaster.pro.R
import org.w3c.dom.Document
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

enum class OoxmlKind {
    DOCX,
    XLSX,
}

sealed class OoxmlValidationResult {
    data object Valid : OoxmlValidationResult()
    data class Invalid(val reason: String) : OoxmlValidationResult()
}

/**
 * Security & structural validation utilities for OOXML packages (DOCX / XLSX).
 * Enforces XXE/DTD disablement, zip-slip traversal rejection, entry count/size/ratio caps,
 * and structural package completeness before committing any document save.
 */
object OoxmlSecurity {

    const val MAX_PACKAGE_BYTES: Long = 24L * 1024L * 1024L // 24 MB
    const val MAX_XML_ENTRY_BYTES: Long = 8L * 1024L * 1024L // 8 MB per XML entry
    const val MAX_MEDIA_ENTRY_BYTES: Long = 4L * 1024L * 1024L // 4 MB per embedded media entry
    const val MAX_TOTAL_UNCOMPRESSED_BYTES: Long = 32L * 1024L * 1024L // 32 MB ZIP bomb ceiling
    const val MAX_ENTRY_COUNT: Int = 512
    const val MAX_COMPRESSION_RATIO: Long = 100L
    const val RATIO_CHECK_MIN_BYTES: Long = 256L * 1024L

    fun newSecureDocumentBuilder(messages: DocumentTransactionSaver? = null): DocumentBuilder {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isValidating = false
            val expandsXIncludes = try {
                isXIncludeAware
            } catch (_: UnsupportedOperationException) {
                false
            }
            if (expandsXIncludes) isXIncludeAware = false
            isExpandEntityReferences = false
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }
        return factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ ->
                throw IOException(
                    messages?.message(R.string.ooxml_err_dtd_forbidden, "External XML entities and DTDs are forbidden")
                        ?: "External XML entities and DTDs are forbidden",
                )
            }
        }
    }

    fun parseXmlStrict(bytes: ByteArray, messages: DocumentTransactionSaver? = null): Document {
        fun msg(id: Int, fallback: String, vararg args: Any): String =
            messages?.message(id, fallback, *args) ?: fallback
        if (bytes.isEmpty()) throw IOException(msg(R.string.ooxml_err_empty_xml, "Empty XML content"))
        if (bytes.size.toLong() > MAX_XML_ENTRY_BYTES) {
            throw IOException(msg(R.string.ooxml_err_xml_memory, "XML entry exceeds safe memory limit (${bytes.size} bytes)", bytes.size))
        }
        if (containsUnsafeDtdOrEntityDeclaration(bytes)) {
            throw IOException(msg(R.string.ooxml_err_dtd_forbidden, "XML DOCTYPE and ENTITY declarations are forbidden"))
        }
        val document = ByteArrayInputStream(bytes).use { stream ->
            newSecureDocumentBuilder(messages).parse(stream)
        }
        var node: Node = document
        var depth = 0
        while (true) {
            val child = node.firstChild
            if (child != null) {
                if (++depth > 128) throw IOException(msg(R.string.ooxml_err_xml_depth, "XML nesting exceeds safe limit"))
                node = child
                continue
            }
            while (node !== document && node.nextSibling == null) {
                node = node.parentNode
                depth--
            }
            if (node === document) break
            node = node.nextSibling
        }
        return document
    }

    private fun containsUnsafeDtdOrEntityDeclaration(bytes: ByteArray): Boolean {
        // EBCDIC's XML autodetection signature is not ASCII-compatible.
        if (bytes.size >= 4 && bytes[0] == 0x4c.toByte() && bytes[1] == 0x6f.toByte() &&
            bytes[2] == 0xa7.toByte() && bytes[3] == 0x94.toByte()
        ) return true
        val declarations = arrayOf("<!DOCTYPE", "<!ENTITY")
        val matched = IntArray(declarations.size)
        for (byte in bytes) {
            if (byte == 0.toByte()) continue
            for (i in declarations.indices) {
                val declaration = declarations[i]
                matched[i] = when (byte.toInt().toChar()) {
                    declaration[matched[i]] -> matched[i] + 1
                    '<' -> 1
                    else -> 0
                }
                if (matched[i] == declaration.length) return true
            }
        }
        return false
    }

    fun serializeXml(doc: Document): ByteArray {
        val transformerFactory = TransformerFactory.newInstance().apply {
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalStylesheet", "") }
        }
        val transformer = transformerFactory.newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.METHOD, "xml")
            setOutputProperty(OutputKeys.INDENT, "no")
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }

    fun isSafeArchiveEntryName(name: String): Boolean {
        if (name.isBlank()) return false
        if (name.contains('\u0000')) return false
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.getOrNull(1) == ':') return false
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it == "." }) return false
        return true
    }

    fun readEntryBytesBounded(
        zip: ZipFile,
        entry: ZipEntry,
        maxBytes: Long = MAX_XML_ENTRY_BYTES,
        messages: DocumentTransactionSaver? = null,
    ): ByteArray {
        fun msg(id: Int, fallback: String, vararg args: Any): String =
            messages?.message(id, fallback, *args) ?: fallback
        if (!isSafeArchiveEntryName(entry.name)) {
            throw IOException(msg(R.string.ooxml_err_unsafe_entry, "Unsafe archive entry path: ${entry.name}", entry.name))
        }
        if (entry.size > maxBytes) {
            throw IOException(msg(R.string.ooxml_err_entry_size, "Archive entry '${entry.name}' exceeds size ceiling", entry.name))
        }
        val compressedSize = entry.compressedSize
        val baos = ByteArrayOutputStream()
        val crc = CRC32()
        zip.getInputStream(entry).use { input ->
            val buf = ByteArray(16 * 1024)
            var totalRead = 0L
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                totalRead += read
                if (totalRead > maxBytes || totalRead > entry.size) {
                    throw IOException(msg(R.string.ooxml_err_entry_decoded, "Archive entry '${entry.name}' exceeded max decoded size", entry.name))
                }
                if (compressedSize > 0L && totalRead > RATIO_CHECK_MIN_BYTES && (totalRead / compressedSize) > MAX_COMPRESSION_RATIO) {
                    throw IOException(msg(R.string.ooxml_err_entry_ratio, "Archive entry '${entry.name}' triggered compression ratio limit", entry.name))
                }
                baos.write(buf, 0, read)
                crc.update(buf, 0, read)
            }
            if (totalRead != entry.size || crc.value != entry.crc) {
                throw IOException(msg(R.string.ooxml_err_zip_integrity, "Invalid ZIP entry integrity"))
            }
        }
        return baos.toByteArray()
    }

    fun validateOoxmlPackageFile(
        file: File,
        expectedKind: OoxmlKind,
        messages: DocumentTransactionSaver? = null,
    ): OoxmlValidationResult {
        fun invalid(id: Int, fallback: String, vararg args: Any): OoxmlValidationResult.Invalid =
            OoxmlValidationResult.Invalid(messages?.message(id, fallback, *args) ?: fallback)

        if (!file.exists() || !file.isFile) {
            return invalid(R.string.engine_temporary_missing, "الملف المؤقت غير موجود")
        }
        val length = file.length()
        if (length <= 0L) {
            return invalid(R.string.engine_package_empty, "حزمة المستند فارغة")
        }
        if (length > MAX_PACKAGE_BYTES) {
            return invalid(R.string.engine_package_size, "حجم المستند يتجاوز الحد الآمن للمعالجة")
        }

        return runCatching {
            ZipFile(file).use { zip ->
                val seenEntries = HashSet<String>()
                var totalEntries = 0
                var totalUncompressed = 0L
                val entriesEnum = zip.entries()
                while (entriesEnum.hasMoreElements()) {
                    val entry = entriesEnum.nextElement()
                    totalEntries++
                    if (totalEntries > MAX_ENTRY_COUNT) {
                        return@use invalid(R.string.engine_package_entries, "عدد مكونات الحزمة يتجاوز الحد المسموح")
                    }
                    if (!isSafeArchiveEntryName(entry.name)) {
                        return@use invalid(R.string.engine_package_path, "مسار غير آمن داخل الحزمة: ${entry.name}", entry.name)
                    }
                    if (!seenEntries.add(entry.name)) {
                        return@use invalid(R.string.engine_package_duplicate, "عنصر مكرر داخل الحزمة: ${entry.name}", entry.name)
                    }
                    if (entry.name.equals("EncryptedPackage", ignoreCase = true) ||
                        entry.name.equals("EncryptionInfo", ignoreCase = true)
                    ) {
                        return@use invalid(R.string.engine_package_encrypted, "المستند مشفر أو محمي بكلمة مرور")
                    }
                    val reported = entry.size
                    if (reported > 0L) {
                        totalUncompressed += reported
                        if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                            return@use invalid(R.string.engine_package_expanded, "الحجم غير المضغوط للحزمة يتجاوز الحد الآمن")
                        }
                    }
                }

                val contentTypesEntry = zip.getEntry("[Content_Types].xml")
                    ?: return@use invalid(R.string.engine_package_content_types, "ينقص الملف [Content_Types].xml")
                val rootRelsEntry = zip.getEntry("_rels/.rels")
                    ?: return@use invalid(R.string.engine_package_relationships, "ينقص الملف _rels/.rels")

                parseXmlStrict(readEntryBytesBounded(zip, contentTypesEntry, messages = messages), messages)
                parseXmlStrict(readEntryBytesBounded(zip, rootRelsEntry, messages = messages), messages)

                when (expectedKind) {
                    OoxmlKind.DOCX -> {
                        val docEntry = zip.getEntry("word/document.xml")
                            ?: return@use invalid(R.string.engine_package_word_xml, "ينقص الملف الرئيسي word/document.xml")
                        val docXml = parseXmlStrict(readEntryBytesBounded(zip, docEntry, messages = messages), messages)
                        val bodyNodes = docXml.getElementsByTagNameNS("*", "body")
                        if (bodyNodes.length == 0 && docXml.getElementsByTagName("w:body").length == 0) {
                            return@use invalid(R.string.engine_package_word_body, "بنية word/document.xml تفتقر إلى العنصر body")
                        }
                    }
                    OoxmlKind.XLSX -> {
                        val wbEntry = zip.getEntry("xl/workbook.xml")
                            ?: return@use invalid(R.string.engine_package_workbook_xml, "ينقص الملف الرئيسي xl/workbook.xml")
                        val wbXml = parseXmlStrict(readEntryBytesBounded(zip, wbEntry, messages = messages), messages)
                        val sheets = wbXml.getElementsByTagNameNS("*", "sheet")
                        if (sheets.length == 0 && wbXml.getElementsByTagName("sheet").length == 0) {
                            return@use invalid(R.string.engine_package_sheets, "المصنف لا يحتوي على أي ورقة عمل صالحة")
                        }
                        val wbRels = zip.getEntry("xl/_rels/workbook.xml.rels")
                            ?: return@use invalid(R.string.engine_package_workbook_rels, "ينقص ملف علاقات المصنف xl/_rels/workbook.xml.rels")
                        parseXmlStrict(readEntryBytesBounded(zip, wbRels, messages = messages), messages)
                        val sheet1 = zip.entries().toList().firstOrNull {
                            it.name.startsWith("xl/worksheets/") && it.name.endsWith(".xml")
                        } ?: return@use invalid(R.string.engine_package_sheet_xml, "لا توجد أوراق عمل XML صالحة داخل xl/worksheets/")
                        parseXmlStrict(readEntryBytesBounded(zip, sheet1, messages = messages), messages)
                    }
                }

                OoxmlValidationResult.Valid
            }
        }.getOrElse { err ->
            invalid(R.string.engine_package_invalid, err.message ?: "ملف OOXML تالف أو غير صالح")
        }
    }
}
