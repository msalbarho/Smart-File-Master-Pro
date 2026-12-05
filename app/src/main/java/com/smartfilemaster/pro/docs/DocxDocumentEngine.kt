package com.smartfilemaster.pro.docs

import com.smartfilemaster.pro.R
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class DocxParagraphStyle(val labelAr: String) {
    NORMAL("نص عادي"),
    HEADING_1("عنوان 1"),
    HEADING_2("عنوان 2"),
    HEADING_3("عنوان 3"),
    BULLET_LIST("قائمة نقطية"),
    NUMBERED_LIST("قائمة مرقمة"),
}

enum class DocxAlignment {
    LEFT,
    CENTER,
    RIGHT,
    JUSTIFY,
}

data class DocxRun(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val fontSizeSp: Float? = null,
    val colorHex: String? = null,
)

data class DocxTableCell(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val xmlCellIndex: Int,
)

sealed class DocxBlock {
    abstract val id: String

    data class Paragraph(
        override val id: String = UUID.randomUUID().toString(),
        val xmlIndex: Int? = null,
        val style: DocxParagraphStyle = DocxParagraphStyle.NORMAL,
        val alignment: DocxAlignment = DocxAlignment.LEFT,
        val isRtl: Boolean? = null,
        val runs: List<DocxRun> = listOf(DocxRun(text = "")),
        val hasUnsupportedInlineChildren: Boolean = false,
    ) : DocxBlock() {
        val plainText: String get() = runs.joinToString("") { it.text }
    }

    data class Table(
        override val id: String = UUID.randomUUID().toString(),
        val xmlIndex: Int? = null,
        val rows: List<List<DocxTableCell>>,
        val isEditable: Boolean = true,
    ) : DocxBlock()

    data class EmbeddedImage(
        override val id: String = UUID.randomUUID().toString(),
        val xmlIndex: Int? = null,
        val relationshipId: String,
        val mediaEntryPath: String,
        val altText: String,
        val imageBytes: ByteArray?,
    ) : DocxBlock()

    data class UnsupportedNode(
        override val id: String = UUID.randomUUID().toString(),
        val xmlIndex: Int,
        val tagName: String,
        val label: String,
    ) : DocxBlock()
}

data class DocxDocumentModel(
    val filePath: String,
    val blocks: List<DocxBlock>,
    val isEditable: Boolean,
    val readOnlyReason: String?,
    val warnings: List<String>,
    val packageByteSize: Long,
    val baseline: DocumentFileBaseline,
)

/**
 * Native offline OOXML (.docx) parser, targeted editor, and package creator.
 * Uses Android's built-in ZIP + XXE-hardened DOM XML to avoid desktop POI bloat while
 * preserving untouched styles, themes, headers, footers, media, and relationships.
 */
object DocxDocumentEngine {

    private const val W_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val XML_NS = "http://www.w3.org/XML/1998/namespace"
    private const val A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val BULLET_NUM_ID = "901"
    private const val DECIMAL_NUM_ID = "902"

    fun load(
        file: File,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): Result<DocxDocumentModel> = runCatching {
        if (!file.exists() || !file.isFile) {
            throw IOException(saver.message(R.string.engine_docx_missing, "ملف المستند غير موجود"))
        }
        val baseline = saver.captureBaseline(file)
        when (val validation = OoxmlSecurity.validateOoxmlPackageFile(file, OoxmlKind.DOCX, saver)) {
            is OoxmlValidationResult.Invalid -> throw IOException(validation.reason)
            OoxmlValidationResult.Valid -> Unit
        }

        ZipFile(file).use { zip ->
            val entryNames = zip.entries().asSequence().map { it.name }.toSet()
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IOException(saver.message(R.string.engine_docx_xml, "المستند لا يحتوي على word/document.xml"))
            val docXml = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, docEntry))

            val relMap = loadRelationships(zip, "word/_rels/document.xml.rels")
            val numberingMap = loadNumberingKinds(zip)
            val headingStyleIds = loadHeadingStyleIds(zip)

            val warnings = mutableListOf<String>()
            val readOnlyReasons = mutableListOf<String>()

            if (entryNames.any { it.endsWith("vbaProject.bin", ignoreCase = true) }) {
                readOnlyReasons.add(saver.message(R.string.engine_docx_macro, "يحتوي المستند على وحدات ماكرو (.bin) ولا يُسمح بتعديلها"))
            }
            if (entryNames.any { it.contains("activeX/", ignoreCase = true) }) {
                readOnlyReasons.add(saver.message(R.string.engine_docx_activex, "يحتوي المستند على عناصر ActiveX محفوظة للقراءة فقط دون تنفيذ"))
            }
            if (entryNames.any { it.contains("embeddings/", ignoreCase = true) }) {
                warnings.add(saver.message(R.string.engine_docx_embedded, "يحتوي المستند على كائنات مضمنة غير قابلة للتنفيذ ومحفوظة دون تغيير"))
            }
            if (entryNames.any { it.equals("word/comments.xml", ignoreCase = true) }) {
                warnings.add(saver.message(R.string.engine_docx_comments, "يحتوي المستند على تعليقات محفوظة دون عرضها"))
            }
            if (docXml.getElementsByTagNameNS(W_NS, "ins").length > 0 ||
                docXml.getElementsByTagNameNS(W_NS, "del").length > 0
            ) {
                readOnlyReasons.add(saver.message(R.string.engine_docx_tracked, "يحتوي المستند على تتبع التغييرات (Track Changes)؛ التحرير المباشر معطل حفاظاً على المراجعات"))
            }
            if (!file.canWrite()) {
                readOnlyReasons.add(saver.message(R.string.engine_file_read_only, "الملف للقراءة فقط أو لا تتوفر صلاحية الكتابة"))
            }

            val body = findFirstElement(docXml.documentElement, W_NS, "body")
                ?: throw IOException(saver.message(R.string.engine_docx_body, "تعذر العثور على جسم المستند w:body"))

            val blocks = mutableListOf<DocxBlock>()
            var bodyXmlIndex = 0
            var totalEmbeddedMediaRead = 0L

            val children = body.childNodes
            for (i in 0 until children.length) {
                val node = children.item(i)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val elem = node as Element
                val local = elem.localName ?: elem.tagName.substringAfter(':')
                if (local == "sectPr") {
                    bodyXmlIndex++
                    continue
                }
                when (local) {
                    "p" -> {
                        val parsedBlocks = parseParagraphOrImages(
                            pElem = elem,
                            xmlIndex = bodyXmlIndex,
                            relMap = relMap,
                            numberingMap = numberingMap,
                            headingStyleIds = headingStyleIds,
                            zip = zip,
                            remainingMediaBudget = OoxmlSecurity.MAX_PACKAGE_BYTES - totalEmbeddedMediaRead,
                            onMediaLoaded = { bytesLen -> totalEmbeddedMediaRead += bytesLen },
                        )
                        blocks.addAll(parsedBlocks)
                    }
                    "tbl" -> {
                        val tableBlock = parseTable(elem, bodyXmlIndex)
                        if (!tableBlock.isEditable) {
                            warnings.add(saver.message(R.string.engine_docx_nested_table, "يوجد جدول مدمج أو متداخل محفوظ بصيغة للقراءة فقط لحماية بنيته"))
                        }
                        blocks.add(tableBlock)
                    }
                    else -> {
                        if (local !in setOf("bookmarkStart", "bookmarkEnd", "proofErr")) {
                            warnings.add(saver.message(R.string.engine_docx_advanced, "عنصر متقدم محفوظ دون تغيير: $local", local))
                        }
                        blocks.add(
                            DocxBlock.UnsupportedNode(
                                xmlIndex = bodyXmlIndex,
                                tagName = local,
                                label = saver.message(R.string.engine_docx_element, "عنصر محفوظ ($local)", local),
                            )
                        )
                    }
                }
                bodyXmlIndex++
            }

            if (blocks.none { it is DocxBlock.Paragraph || it is DocxBlock.Table || it is DocxBlock.EmbeddedImage }) {
                blocks.add(DocxBlock.Paragraph(runs = listOf(DocxRun(text = ""))))
            }

            DocxDocumentModel(
                filePath = file.absolutePath,
                blocks = blocks,
                isEditable = readOnlyReasons.isEmpty(),
                readOnlyReason = readOnlyReasons.firstOrNull(),
                warnings = warnings.distinct(),
                packageByteSize = file.length(),
                baseline = baseline,
            )
        }
    }

    suspend fun saveExisting(
        file: File,
        blocks: List<DocxBlock>,
        baseline: DocumentFileBaseline,
        allowExternalConflictOverride: Boolean = false,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): DocumentSaveResult {
        return saver.saveExisting(
            targetFile = file,
            baseline = baseline,
            allowExternalConflictOverride = allowExternalConflictOverride,
            estimatedPayloadBytes = maxOf(8192L, file.length()),
            writePayload = { out ->
                val bytes = buildUpdatedDocxBytes(originalFile = file, blocks = blocks, saver = saver)
                out.write(bytes)
            },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.DOCX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    suspend fun saveAs(
        originalFile: File?,
        destinationFile: File,
        blocks: List<DocxBlock>,
        overwrite: Boolean = false,
        compatibleCleanCopy: Boolean = false,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): DocumentSaveResult {
        return saver.saveAs(
            destinationFile = destinationFile,
            overwrite = overwrite,
            estimatedPayloadBytes = maxOf(8192L, originalFile?.length() ?: 8192L),
            writePayload = { out ->
                val bytes = if (!compatibleCleanCopy && originalFile != null && originalFile.exists()) {
                    buildUpdatedDocxBytes(originalFile = originalFile, blocks = blocks, saver = saver)
                } else {
                    buildFreshDocxBytes(blocks = blocks)
                }
                out.write(bytes)
            },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.DOCX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    suspend fun createEmptyDocx(
        parentDir: File,
        fileName: String,
        initialText: String = "",
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): Result<File> {
        val blocks = listOf(DocxBlock.Paragraph(runs = listOf(DocxRun(text = initialText))))
        return saver.createNewDocument(
            parentDir = parentDir,
            fileName = fileName,
            writePayload = { out -> out.write(buildFreshDocxBytes(blocks)) },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.DOCX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    fun buildFreshDocxBytes(blocks: List<DocxBlock>): ByteArray {
        val baos = ByteArrayOutputStream()
        val hasLists = blocks.any {
            it is DocxBlock.Paragraph &&
                (it.style == DocxParagraphStyle.BULLET_LIST || it.style == DocxParagraphStyle.NUMBERED_LIST)
        }

        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", minimalContentTypesXml(includeNumbering = hasLists))
            writeZipEntry(zos, "_rels/.rels", minimalRootRelsXml())
            writeZipEntry(zos, "word/_rels/document.xml.rels", minimalDocRelsXml(includeNumbering = hasLists))
            writeZipEntry(zos, "word/styles.xml", minimalStylesXml())
            if (hasLists) {
                writeZipEntry(zos, "word/numbering.xml", minimalNumberingXml())
            }
            val doc = OoxmlSecurity.newSecureDocumentBuilder().newDocument()
            val wDoc = doc.createElementNS(W_NS, "w:document").apply {
                setAttribute("xmlns:w", W_NS)
                setAttribute("xmlns:r", R_NS)
            }
            doc.appendChild(wDoc)
            val body = doc.createElementNS(W_NS, "w:body")
            wDoc.appendChild(body)

            for (block in blocks) {
                when (block) {
                    is DocxBlock.Paragraph -> body.appendChild(createParagraphElement(doc, block))
                    is DocxBlock.Table -> body.appendChild(createTableElement(doc, block))
                    is DocxBlock.EmbeddedImage,
                    is DocxBlock.UnsupportedNode -> Unit
                }
            }
            val sectPr = doc.createElementNS(W_NS, "w:sectPr")
            body.appendChild(sectPr)
            writeZipEntry(zos, "word/document.xml", OoxmlSecurity.serializeXml(doc))
        }
        return baos.toByteArray()
    }

    private fun buildUpdatedDocxBytes(
        originalFile: File,
        blocks: List<DocxBlock>,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipFile(originalFile).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IOException(saver.message(R.string.engine_docx_xml, "word/document.xml مفقود"))
            val docXml = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, docEntry, messages = saver), messages = saver)
            val body = findFirstElement(docXml.documentElement, W_NS, "body")
                ?: throw IOException(saver.message(R.string.engine_docx_body, "w:body مفقود"))

            val needsLists = blocks.any {
                it is DocxBlock.Paragraph &&
                    (it.style == DocxParagraphStyle.BULLET_LIST || it.style == DocxParagraphStyle.NUMBERED_LIST)
            }
            val hasNumbering = zip.getEntry("word/numbering.xml") != null
            val needsInjectedNumbering = needsLists && !hasNumbering

            // Snapshot original direct element children of body by xmlIndex so preserved elements
            // (sectPr, complex tables, images, unsupported tags) stay untouched cleanly.
            val originalBodyElements = mutableListOf<Element>()
            val nl = body.childNodes
            for (i in 0 until nl.length) {
                val n = nl.item(i)
                if (n.nodeType == Node.ELEMENT_NODE) {
                    originalBodyElements.add(n as Element)
                }
            }
            val sectPrElement = originalBodyElements.lastOrNull {
                (it.localName ?: it.tagName.substringAfter(':')) == "sectPr"
            }

            // Clear non-sectPr elements and reassemble in block order
            for (elem in originalBodyElements) {
                if (elem !== sectPrElement) {
                    body.removeChild(elem)
                }
            }

            val existingNumberingNums = loadNumberingNumIdsByStyle(zip)
            val reattachedOriginalIndices = HashSet<Int>()

            for (block in blocks) {
                val xmlNode: Element? = when (block) {
                    is DocxBlock.EmbeddedImage,
                    is DocxBlock.UnsupportedNode -> {
                        val idx = (block as? DocxBlock.EmbeddedImage)?.xmlIndex
                            ?: (block as? DocxBlock.UnsupportedNode)?.xmlIndex
                        if (idx != null && idx in originalBodyElements.indices && reattachedOriginalIndices.add(idx)) {
                            originalBodyElements[idx]
                        } else null
                    }
                    is DocxBlock.Table -> {
                        val idx = block.xmlIndex
                        if (!block.isEditable && idx != null && idx in originalBodyElements.indices && reattachedOriginalIndices.add(idx)) {
                            originalBodyElements[idx]
                        } else if (idx != null && idx in originalBodyElements.indices && reattachedOriginalIndices.add(idx)) {
                            updateExistingTableElement(docXml, originalBodyElements[idx], block)
                        } else {
                            createTableElement(docXml, block)
                        }
                    }
                    is DocxBlock.Paragraph -> {
                        val idx = block.xmlIndex
                        val existingP = if (idx != null && idx in originalBodyElements.indices && reattachedOriginalIndices.add(idx)) {
                            originalBodyElements[idx]
                        } else null
                        if (block.hasUnsupportedInlineChildren && existingP != null) {
                            existingP
                        } else if (existingP != null && (existingP.localName ?: existingP.tagName.substringAfter(':')) == "p") {
                            updateExistingParagraphElement(
                                doc = docXml,
                                pElem = existingP,
                                block = block,
                                bulletNumId = existingNumberingNums.first ?: BULLET_NUM_ID,
                                decimalNumId = existingNumberingNums.second ?: DECIMAL_NUM_ID,
                            )
                        } else {
                            createParagraphElement(
                                doc = docXml,
                                block = block,
                                bulletNumId = existingNumberingNums.first ?: BULLET_NUM_ID,
                                decimalNumId = existingNumberingNums.second ?: DECIMAL_NUM_ID,
                            )
                        }
                    }
                }
                if (xmlNode != null) {
                    if (sectPrElement != null) {
                        body.insertBefore(xmlNode, sectPrElement)
                    } else {
                        body.appendChild(xmlNode)
                    }
                }
            }

            val updatedDocBytes = OoxmlSecurity.serializeXml(docXml)
            val updatedContentTypes = if (needsInjectedNumbering) {
                zip.getEntry("[Content_Types].xml")?.let {
                    addNumberingOverrideToContentTypes(OoxmlSecurity.readEntryBytesBounded(zip, it))
                }
            } else null
            val updatedDocRels = if (needsInjectedNumbering) {
                zip.getEntry("word/_rels/document.xml.rels")?.let {
                    addNumberingRelToDocRels(OoxmlSecurity.readEntryBytesBounded(zip, it))
                }
            } else null

            ZipOutputStream(baos).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!OoxmlSecurity.isSafeArchiveEntryName(entry.name)) continue
                    val replacementBytes: ByteArray? = when (entry.name) {
                        "word/document.xml" -> updatedDocBytes
                        "[Content_Types].xml" -> updatedContentTypes
                        "word/_rels/document.xml.rels" -> updatedDocRels
                        else -> null
                    }
                    val data = replacementBytes ?: OoxmlSecurity.readEntryBytesBounded(
                        zip, entry, OoxmlSecurity.MAX_TOTAL_UNCOMPRESSED_BYTES,
                    )
                    writeZipEntry(zos, entry.name, data)
                }
                if (needsInjectedNumbering) {
                    writeZipEntry(zos, "word/numbering.xml", minimalNumberingXml())
                }
            }
        }
        return baos.toByteArray()
    }

    private fun parseParagraphOrImages(
        pElem: Element,
        xmlIndex: Int,
        relMap: Map<String, String>,
        numberingMap: Map<String, Boolean>,
        headingStyleIds: Map<String, DocxParagraphStyle>,
        zip: ZipFile,
        remainingMediaBudget: Long,
        onMediaLoaded: (Long) -> Unit,
    ): List<DocxBlock> {
        val result = mutableListOf<DocxBlock>()
        val pPr = findFirstDirectChild(pElem, W_NS, "pPr")
        val pStyleVal = pPr?.let { findFirstDirectChild(it, W_NS, "pStyle")?.getAttributeNS(W_NS, "val")?.ifBlank { null } }
            ?: pPr?.let { findFirstDirectChild(it, W_NS, "pStyle")?.getAttribute("w:val")?.ifBlank { null } }
        val numPr = pPr?.let { findFirstDirectChild(it, W_NS, "numPr") }
        val numId = numPr?.let {
            findFirstDirectChild(it, W_NS, "numId")?.let { n ->
                n.getAttributeNS(W_NS, "val").ifBlank { n.getAttribute("w:val") }
            }
        }

        val style = when {
            pStyleVal != null && headingStyleIds[pStyleVal] != null -> headingStyleIds[pStyleVal]!!
            pStyleVal != null && pStyleVal.equals("Heading1", ignoreCase = true) -> DocxParagraphStyle.HEADING_1
            pStyleVal != null && pStyleVal.equals("Heading2", ignoreCase = true) -> DocxParagraphStyle.HEADING_2
            pStyleVal != null && pStyleVal.equals("Heading3", ignoreCase = true) -> DocxParagraphStyle.HEADING_3
            !numId.isNullOrBlank() && numId != "0" -> {
                val isBullet = numberingMap[numId] ?: true
                if (isBullet) DocxParagraphStyle.BULLET_LIST else DocxParagraphStyle.NUMBERED_LIST
            }
            else -> DocxParagraphStyle.NORMAL
        }

        val jcVal = pPr?.let {
            findFirstDirectChild(it, W_NS, "jc")?.let { j ->
                j.getAttributeNS(W_NS, "val").ifBlank { j.getAttribute("w:val") }
            }
        }?.lowercase(Locale.ROOT)
        val alignment = when (jcVal) {
            "center" -> DocxAlignment.CENTER
            "right", "end" -> DocxAlignment.RIGHT
            "both", "distribute" -> DocxAlignment.JUSTIFY
            else -> DocxAlignment.LEFT
        }

        val bidiElem = pPr?.let { findFirstDirectChild(it, W_NS, "bidi") }
        val isRtl = bidiElem?.let {
            val v = it.getAttributeNS(W_NS, "val").ifBlank { it.getAttribute("w:val") }
            v != "0" && !v.equals("false", ignoreCase = true)
        }

        val runs = mutableListOf<DocxRun>()
        var hasUnsupportedInline = false
        val children = pElem.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType != Node.ELEMENT_NODE) continue
            val elem = child as Element
            val local = elem.localName ?: elem.tagName.substringAfter(':')
            when (local) {
                "pPr" -> Unit
                "r" -> {
                    val blips = elem.getElementsByTagNameNS(A_NS, "blip")
                    if (blips.length > 0) {
                        for (b in 0 until blips.length) {
                            val blip = blips.item(b) as Element
                            val relId = blip.getAttributeNS(R_NS, "embed").ifBlank { blip.getAttribute("r:embed") }
                            val target = relMap[relId]
                            if (relId.isNotBlank() && target != null) {
                                val normalizedMediaPath = normalizeWordMediaPath(target)
                                val entry = zip.getEntry(normalizedMediaPath)
                                val bytes = if (entry != null &&
                                    entry.size in 1..OoxmlSecurity.MAX_MEDIA_ENTRY_BYTES &&
                                    entry.size <= remainingMediaBudget
                                ) {
                                    runCatching {
                                        OoxmlSecurity.readEntryBytesBounded(zip, entry, OoxmlSecurity.MAX_MEDIA_ENTRY_BYTES).also {
                                            onMediaLoaded(it.size.toLong())
                                        }
                                    }.getOrNull()
                                } else null
                                result.add(
                                    DocxBlock.EmbeddedImage(
                                        xmlIndex = xmlIndex,
                                        relationshipId = relId,
                                        mediaEntryPath = normalizedMediaPath,
                                        altText = File(normalizedMediaPath).name,
                                        imageBytes = bytes,
                                    )
                                )
                            }
                        }
                    } else {
                        val parsedRun = parseRunElement(elem)
                        if (parsedRun != null) runs.add(parsedRun)
                    }
                }
                else -> {
                    if (local !in setOf("bookmarkStart", "bookmarkEnd", "proofErr")) {
                        hasUnsupportedInline = true
                    }
                    val fallbackText = collectElementText(elem)
                    if (fallbackText.isNotEmpty()) {
                        runs.add(DocxRun(text = fallbackText))
                    }
                }
            }
        }

        if (result.isNotEmpty() && runs.isEmpty()) {
            return result
        }
        val normalizedRuns = if (runs.isEmpty()) listOf(DocxRun(text = "")) else runs
        val paragraph = DocxBlock.Paragraph(
            xmlIndex = xmlIndex,
            style = style,
            alignment = alignment,
            isRtl = isRtl,
            runs = normalizedRuns,
            hasUnsupportedInlineChildren = hasUnsupportedInline,
        )
        return listOf(paragraph) + result
    }

    private fun parseRunElement(rElem: Element): DocxRun? {
        val rPr = findFirstDirectChild(rElem, W_NS, "rPr")
        val bold = rPr?.let { findBoolProp(it, "b") } ?: false
        val italic = rPr?.let { findBoolProp(it, "i") } ?: false
        val underline = rPr?.let {
            val u = findFirstDirectChild(it, W_NS, "u") ?: return@let false
            val v = u.getAttributeNS(W_NS, "val").ifBlank { u.getAttribute("w:val") }
            v != "none"
        } ?: false
        val fontSizeSp = rPr?.let {
            val sz = findFirstDirectChild(it, W_NS, "sz") ?: findFirstDirectChild(it, W_NS, "szCs")
            val halfPts = sz?.let { s -> s.getAttributeNS(W_NS, "val").ifBlank { s.getAttribute("w:val") } }?.toFloatOrNull()
            halfPts?.let { hp -> (hp / 2f).coerceIn(8f, 48f) }
        }
        val colorHex = rPr?.let {
            val c = findFirstDirectChild(it, W_NS, "color")
            val v = c?.let { ce -> ce.getAttributeNS(W_NS, "val").ifBlank { ce.getAttribute("w:val") } }
            v?.takeIf { hex -> hex.matches(Regex("[0-9A-Fa-f]{6}")) }
        }

        val sb = StringBuilder()
        val children = rElem.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType != Node.ELEMENT_NODE) continue
            val elem = child as Element
            when (elem.localName ?: elem.tagName.substringAfter(':')) {
                "t", "delText" -> sb.append(elem.textContent ?: "")
                "br", "cr" -> sb.append('\n')
                "tab" -> sb.append('\t')
            }
        }
        if (sb.isEmpty()) return null
        return DocxRun(
            text = sb.toString(),
            bold = bold,
            italic = italic,
            underline = underline,
            fontSizeSp = fontSizeSp,
            colorHex = colorHex,
        )
    }

    private fun parseTable(tblElem: Element, xmlIndex: Int): DocxBlock.Table {
        val nestedTables = tblElem.getElementsByTagNameNS(W_NS, "tbl")
        val hasNested = nestedTables.length > 0
        val hasSpan = tblElem.getElementsByTagNameNS(W_NS, "gridSpan").length > 0 ||
            tblElem.getElementsByTagNameNS(W_NS, "vMerge").length > 0

        val rows = mutableListOf<List<DocxTableCell>>()
        val children = tblElem.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val tr = node as Element
            if ((tr.localName ?: tr.tagName.substringAfter(':')) != "tr") continue
            val cells = mutableListOf<DocxTableCell>()
            var cellIdx = 0
            val trChildren = tr.childNodes
            for (j in 0 until trChildren.length) {
                val cNode = trChildren.item(j)
                if (cNode.nodeType != Node.ELEMENT_NODE) continue
                val tc = cNode as Element
                if ((tc.localName ?: tc.tagName.substringAfter(':')) != "tc") continue
                val pTexts = mutableListOf<String>()
                val tcChildren = tc.childNodes
                for (k in 0 until tcChildren.length) {
                    val pNode = tcChildren.item(k)
                    if (pNode.nodeType == Node.ELEMENT_NODE &&
                        ((pNode as Element).localName ?: pNode.tagName.substringAfter(':')) == "p"
                    ) {
                        pTexts.add(collectElementText(pNode))
                    }
                }
                cells.add(DocxTableCell(text = pTexts.joinToString("\n"), xmlCellIndex = cellIdx++))
            }
            if (cells.isNotEmpty()) rows.add(cells)
        }
        return DocxBlock.Table(
            xmlIndex = xmlIndex,
            rows = rows,
            isEditable = !hasNested && !hasSpan,
        )
    }

    private fun updateExistingParagraphElement(
        doc: Document,
        pElem: Element,
        block: DocxBlock.Paragraph,
        bulletNumId: String,
        decimalNumId: String,
    ): Element {
        // Remove existing runs while keeping pPr cleanly
        val toRemove = mutableListOf<Node>()
        val children = pElem.childNodes
        for (i in 0 until children.length) {
            val c = children.item(i)
            if (c.nodeType == Node.ELEMENT_NODE) {
                val local = (c as Element).localName ?: c.tagName.substringAfter(':')
                if (local != "pPr") toRemove.add(c)
            }
        }
        toRemove.forEach { pElem.removeChild(it) }

        val pPr = findFirstDirectChild(pElem, W_NS, "pPr") ?: doc.createElementNS(W_NS, "w:pPr").also {
            pElem.insertBefore(it, pElem.firstChild)
        }
        applyParagraphProps(doc, pPr, block, bulletNumId, decimalNumId)
        for (run in block.runs) {
            pElem.appendChild(createRunElement(doc, run))
        }
        return pElem
    }

    private fun createParagraphElement(
        doc: Document,
        block: DocxBlock.Paragraph,
        bulletNumId: String = BULLET_NUM_ID,
        decimalNumId: String = DECIMAL_NUM_ID,
    ): Element {
        val p = doc.createElementNS(W_NS, "w:p")
        val pPr = doc.createElementNS(W_NS, "w:pPr")
        p.appendChild(pPr)
        applyParagraphProps(doc, pPr, block, bulletNumId, decimalNumId)
        for (run in block.runs) {
            p.appendChild(createRunElement(doc, run))
        }
        return p
    }

    private fun applyParagraphProps(
        doc: Document,
        pPr: Element,
        block: DocxBlock.Paragraph,
        bulletNumId: String,
        decimalNumId: String,
    ) {
        removeDirectChildren(pPr, W_NS, "pStyle")
        removeDirectChildren(pPr, W_NS, "numPr")
        removeDirectChildren(pPr, W_NS, "jc")
        removeDirectChildren(pPr, W_NS, "bidi")

        val styleVal = when (block.style) {
            DocxParagraphStyle.HEADING_1 -> "Heading1"
            DocxParagraphStyle.HEADING_2 -> "Heading2"
            DocxParagraphStyle.HEADING_3 -> "Heading3"
            DocxParagraphStyle.BULLET_LIST,
            DocxParagraphStyle.NUMBERED_LIST -> "ListParagraph"
            DocxParagraphStyle.NORMAL -> null
        }
        if (styleVal != null) {
            pPr.appendChild(doc.createElementNS(W_NS, "w:pStyle").apply {
                setAttribute("w:val", styleVal)
            })
        }

        if (block.style == DocxParagraphStyle.BULLET_LIST || block.style == DocxParagraphStyle.NUMBERED_LIST) {
            val numPr = doc.createElementNS(W_NS, "w:numPr")
            numPr.appendChild(doc.createElementNS(W_NS, "w:ilvl").apply { setAttribute("w:val", "0") })
            val numId = if (block.style == DocxParagraphStyle.BULLET_LIST) bulletNumId else decimalNumId
            numPr.appendChild(doc.createElementNS(W_NS, "w:numId").apply { setAttribute("w:val", numId) })
            pPr.appendChild(numPr)
        }

        val jcVal = when (block.alignment) {
            DocxAlignment.LEFT -> "left"
            DocxAlignment.CENTER -> "center"
            DocxAlignment.RIGHT -> "right"
            DocxAlignment.JUSTIFY -> "both"
        }
        pPr.appendChild(doc.createElementNS(W_NS, "w:jc").apply { setAttribute("w:val", jcVal) })

        if (block.isRtl == true) {
            pPr.appendChild(doc.createElementNS(W_NS, "w:bidi"))
        } else if (block.isRtl == false) {
            pPr.appendChild(doc.createElementNS(W_NS, "w:bidi").apply { setAttribute("w:val", "0") })
        }
    }

    private fun createRunElement(doc: Document, run: DocxRun): Element {
        val r = doc.createElementNS(W_NS, "w:r")
        val hasProps = run.bold || run.italic || run.underline || run.fontSizeSp != null || !run.colorHex.isNullOrBlank()
        if (hasProps) {
            val rPr = doc.createElementNS(W_NS, "w:rPr")
            if (run.bold) rPr.appendChild(doc.createElementNS(W_NS, "w:b"))
            if (run.italic) rPr.appendChild(doc.createElementNS(W_NS, "w:i"))
            if (run.underline) {
                rPr.appendChild(doc.createElementNS(W_NS, "w:u").apply { setAttribute("w:val", "single") })
            }
            run.colorHex?.takeIf { it.matches(Regex("[0-9A-Fa-f]{6}")) }?.let { hex ->
                rPr.appendChild(doc.createElementNS(W_NS, "w:color").apply { setAttribute("w:val", hex.uppercase(Locale.ROOT)) })
            }
            run.fontSizeSp?.let { sp ->
                val halfPts = (sp * 2f).toInt().coerceIn(16, 96).toString()
                rPr.appendChild(doc.createElementNS(W_NS, "w:sz").apply { setAttribute("w:val", halfPts) })
                rPr.appendChild(doc.createElementNS(W_NS, "w:szCs").apply { setAttribute("w:val", halfPts) })
            }
            r.appendChild(rPr)
        }

        val parts = run.text.split('\n')
        parts.forEachIndexed { idx, linePart ->
            if (idx > 0) {
                r.appendChild(doc.createElementNS(W_NS, "w:br"))
            }
            val t = doc.createElementNS(W_NS, "w:t")
            if (linePart.startsWith(" ") || linePart.endsWith(" ") || linePart.contains("  ")) {
                t.setAttributeNS(XML_NS, "xml:space", "preserve")
            }
            t.textContent = linePart
            r.appendChild(t)
        }
        return r
    }

    private fun updateExistingTableElement(doc: Document, tblElem: Element, block: DocxBlock.Table): Element {
        val trElements = mutableListOf<Element>()
        val children = tblElem.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE &&
                ((n as Element).localName ?: n.tagName.substringAfter(':')) == "tr"
            ) {
                trElements.add(n)
            }
        }
        block.rows.forEachIndexed { rIdx, rowCells ->
            val tr = trElements.getOrNull(rIdx) ?: return@forEachIndexed
            val tcElements = mutableListOf<Element>()
            val trChildren = tr.childNodes
            for (j in 0 until trChildren.length) {
                val c = trChildren.item(j)
                if (c.nodeType == Node.ELEMENT_NODE &&
                    ((c as Element).localName ?: c.tagName.substringAfter(':')) == "tc"
                ) {
                    tcElements.add(c)
                }
            }
            rowCells.forEachIndexed { cIdx, cell ->
                val tc = tcElements.getOrNull(cIdx) ?: return@forEachIndexed
                val existingP = findFirstDirectChild(tc, W_NS, "p")
                val tcPr = findFirstDirectChild(tc, W_NS, "tcPr")
                val toRemove = mutableListOf<Node>()
                for (k in 0 until tc.childNodes.length) {
                    val child = tc.childNodes.item(k)
                    if (child !== tcPr) toRemove.add(child)
                }
                toRemove.forEach { tc.removeChild(it) }
                val newP = if (existingP != null) {
                    updateExistingParagraphElement(
                        doc = doc,
                        pElem = existingP,
                        block = DocxBlock.Paragraph(runs = listOf(DocxRun(text = cell.text))),
                        bulletNumId = BULLET_NUM_ID,
                        decimalNumId = DECIMAL_NUM_ID,
                    )
                } else {
                    createParagraphElement(doc, DocxBlock.Paragraph(runs = listOf(DocxRun(text = cell.text))))
                }
                tc.appendChild(newP)
            }
        }
        return tblElem
    }

    private fun createTableElement(doc: Document, block: DocxBlock.Table): Element {
        val tbl = doc.createElementNS(W_NS, "w:tbl")
        for (row in block.rows) {
            val tr = doc.createElementNS(W_NS, "w:tr")
            for (cell in row) {
                val tc = doc.createElementNS(W_NS, "w:tc")
                tc.appendChild(createParagraphElement(doc, DocxBlock.Paragraph(runs = listOf(DocxRun(text = cell.text)))))
                tr.appendChild(tc)
            }
            tbl.appendChild(tr)
        }
        return tbl
    }

    private fun loadRelationships(zip: ZipFile, path: String): Map<String, String> {
        val entry = zip.getEntry(path) ?: return emptyMap()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        val nodes = xml.getElementsByTagName("Relationship")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val mode = el.getAttribute("TargetMode")
            if (mode.equals("External", ignoreCase = true)) continue
            val id = el.getAttribute("Id")
            val target = el.getAttribute("Target")
            if (id.isNotBlank() && target.isNotBlank() && OoxmlSecurity.isSafeArchiveEntryName(target)) {
                map[id] = target
            }
        }
        return map
    }

    private fun loadNumberingKinds(zip: ZipFile): Map<String, Boolean> {
        val entry = zip.getEntry("word/numbering.xml") ?: return emptyMap()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptyMap()
        val abstractIsBullet = mutableMapOf<String, Boolean>()
        val abstractNodes = xml.getElementsByTagNameNS(W_NS, "abstractNum")
        for (i in 0 until abstractNodes.length) {
            val el = abstractNodes.item(i) as? Element ?: continue
            val absId = el.getAttributeNS(W_NS, "abstractNumId").ifBlank { el.getAttribute("w:abstractNumId") }
            val numFmt = el.getElementsByTagNameNS(W_NS, "numFmt").item(0) as? Element
            val fmtVal = numFmt?.let { it.getAttributeNS(W_NS, "val").ifBlank { it.getAttribute("w:val") } }
            if (absId.isNotBlank()) {
                abstractIsBullet[absId] = fmtVal.equals("bullet", ignoreCase = true)
            }
        }
        val result = mutableMapOf<String, Boolean>()
        val numNodes = xml.getElementsByTagNameNS(W_NS, "num")
        for (i in 0 until numNodes.length) {
            val el = numNodes.item(i) as? Element ?: continue
            val numId = el.getAttributeNS(W_NS, "numId").ifBlank { el.getAttribute("w:numId") }
            val absRef = el.getElementsByTagNameNS(W_NS, "abstractNumId").item(0) as? Element
            val absId = absRef?.let { it.getAttributeNS(W_NS, "val").ifBlank { it.getAttribute("w:val") } }
            if (numId.isNotBlank() && absId != null) {
                result[numId] = abstractIsBullet[absId] ?: true
            }
        }
        return result
    }

    private fun loadNumberingNumIdsByStyle(zip: ZipFile): Pair<String?, String?> {
        val map = loadNumberingKinds(zip)
        val bulletId = map.entries.firstOrNull { it.value }?.key
        val decimalId = map.entries.firstOrNull { !it.value }?.key
        return bulletId to decimalId
    }

    private fun loadHeadingStyleIds(zip: ZipFile): Map<String, DocxParagraphStyle> {
        val entry = zip.getEntry("word/styles.xml") ?: return emptyMap()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptyMap()
        val map = mutableMapOf<String, DocxParagraphStyle>()
        val styles = xml.getElementsByTagNameNS(W_NS, "style")
        for (i in 0 until styles.length) {
            val el = styles.item(i) as? Element ?: continue
            val id = el.getAttributeNS(W_NS, "styleId").ifBlank { el.getAttribute("w:styleId") }
            val nameEl = findFirstDirectChild(el, W_NS, "name")
            val name = nameEl?.let { it.getAttributeNS(W_NS, "val").ifBlank { it.getAttribute("w:val") } } ?: id
            when (name.lowercase(Locale.ROOT)) {
                "heading 1", "heading1" -> map[id] = DocxParagraphStyle.HEADING_1
                "heading 2", "heading2" -> map[id] = DocxParagraphStyle.HEADING_2
                "heading 3", "heading3" -> map[id] = DocxParagraphStyle.HEADING_3
            }
        }
        return map
    }

    private fun normalizeWordMediaPath(target: String): String {
        val clean = target.replace('\\', '/').trimStart('/')
        return if (clean.startsWith("word/")) clean else "word/$clean"
    }

    private fun collectElementText(element: Element): String {
        val sb = StringBuilder()
        val texts = element.getElementsByTagNameNS(W_NS, "t")
        for (i in 0 until texts.length) {
            sb.append(texts.item(i).textContent ?: "")
        }
        return sb.toString()
    }

    private fun findBoolProp(rPr: Element, localName: String): Boolean {
        val prop = findFirstDirectChild(rPr, W_NS, localName) ?: return false
        val v = prop.getAttributeNS(W_NS, "val").ifBlank { prop.getAttribute("w:val") }
        return v != "0" && !v.equals("false", ignoreCase = true)
    }

    private fun findFirstElement(root: Element, ns: String, localName: String): Element? {
        if ((root.localName ?: root.tagName.substringAfter(':')) == localName &&
            (root.namespaceURI == ns || root.namespaceURI == null)
        ) return root
        val nl = root.getElementsByTagNameNS(ns, localName)
        return if (nl.length > 0) nl.item(0) as? Element else null
    }

    private fun findFirstDirectChild(parent: Element, ns: String, localName: String): Element? {
        val nl = parent.childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val el = n as Element
                val l = el.localName ?: el.tagName.substringAfter(':')
                if (l == localName && (el.namespaceURI == ns || el.namespaceURI == null)) {
                    return el
                }
            }
        }
        return null
    }

    private fun removeDirectChildren(parent: Element, ns: String, localName: String) {
        val matches = mutableListOf<Node>()
        val nl = parent.childNodes
        for (i in 0 until nl.length) {
            val n = nl.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val el = n as Element
                val l = el.localName ?: el.tagName.substringAfter(':')
                if (l == localName && (el.namespaceURI == ns || el.namespaceURI == null)) {
                    matches.add(el)
                }
            }
        }
        matches.forEach { parent.removeChild(it) }
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    private fun addNumberingOverrideToContentTypes(raw: ByteArray): ByteArray {
        val xml = OoxmlSecurity.parseXmlStrict(raw)
        val overrides = xml.getElementsByTagName("Override")
        for (i in 0 until overrides.length) {
            val el = overrides.item(i) as? Element ?: continue
            if (el.getAttribute("PartName") == "/word/numbering.xml") return raw
        }
        val overrideEl = xml.createElementNS(xml.documentElement.namespaceURI, "Override").apply {
            setAttribute("PartName", "/word/numbering.xml")
            setAttribute("ContentType", "application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml")
        }
        xml.documentElement.appendChild(overrideEl)
        return OoxmlSecurity.serializeXml(xml)
    }

    private fun addNumberingRelToDocRels(raw: ByteArray): ByteArray {
        val xml = OoxmlSecurity.parseXmlStrict(raw)
        val rels = xml.getElementsByTagName("Relationship")
        val usedIds = HashSet<String>()
        for (i in 0 until rels.length) {
            val el = rels.item(i) as? Element ?: continue
            usedIds.add(el.getAttribute("Id"))
            if (el.getAttribute("Target") == "numbering.xml" || el.getAttribute("Target") == "/word/numbering.xml") {
                return raw
            }
        }
        var idx = 1
        while ("rIdNum$idx" in usedIds) idx++
        val rel = xml.createElementNS(xml.documentElement.namespaceURI, "Relationship").apply {
            setAttribute("Id", "rIdNum$idx")
            setAttribute("Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering")
            setAttribute("Target", "numbering.xml")
        }
        xml.documentElement.appendChild(rel)
        return OoxmlSecurity.serializeXml(xml)
    }

    private fun minimalContentTypesXml(includeNumbering: Boolean): ByteArray {
        val numberingOverride = if (includeNumbering) {
            """<Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>"""
        } else ""
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
$numberingOverride
</Types>""".toByteArray(Charsets.UTF_8)
    }

    private fun minimalRootRelsXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

    private fun minimalDocRelsXml(includeNumbering: Boolean): ByteArray {
        val numberingRel = if (includeNumbering) {
            """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>"""
        } else ""
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
$numberingRel
</Relationships>""".toByteArray(Charsets.UTF_8)
    }

    private fun minimalStylesXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:rPr><w:b/><w:sz w:val="36"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="ListParagraph"><w:name w:val="List Paragraph"/></w:style>
</w:styles>""".toByteArray(Charsets.UTF_8)

    private fun minimalNumberingXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:abstractNum w:abstractNumId="901"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/><w:lvlText w:val="•"/></w:lvl></w:abstractNum>
<w:abstractNum w:abstractNumId="902"><w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="decimal"/><w:lvlText w:val="%1."/></w:lvl></w:abstractNum>
<w:num w:numId="$BULLET_NUM_ID"><w:abstractNumId w:val="901"/></w:num>
<w:num w:numId="$DECIMAL_NUM_ID"><w:abstractNumId w:val="902"/></w:num>
</w:numbering>""".toByteArray(Charsets.UTF_8)
}
