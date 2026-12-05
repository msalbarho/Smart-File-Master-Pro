package com.smartfilemaster.pro.docs

import com.smartfilemaster.pro.R
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class XlsxCellType {
    EMPTY,
    TEXT,
    NUMBER,
    DATE,
    BOOLEAN,
    FORMULA,
    ERROR,
}

data class XlsxCell(
    val row: Int, // 0-indexed
    val col: Int, // 0-indexed
    val displayText: String,
    val rawValue: String,
    val formula: String? = null,
    val type: XlsxCellType = XlsxCellType.EMPTY,
    val isHeaderStyled: Boolean = false,
) {
    val ref: String get() = XlsxDocumentEngine.cellRef(row, col)
}

data class XlsxSheet(
    val name: String,
    val entryPath: String,
    val cells: Map<Pair<Int, Int>, XlsxCell>,
    val rowCount: Int,
    val colCount: Int,
    val mergedRanges: List<String> = emptyList(),
)

data class XlsxWorkbookModel(
    val filePath: String,
    val sheets: List<XlsxSheet>,
    val isEditable: Boolean,
    val readOnlyReason: String?,
    val warnings: List<String>,
    val baseline: DocumentFileBaseline,
    val hasUnsupportedFormulas: Boolean = false,
)

/**
 * Lightweight native offline OOXML (.xlsx) viewer and safe basic editor.
 * Preserves untouched worksheets, styles, charts, drawings, merged cells, and relationships
 * by using targeted worksheet XML cell updates (`inlineStr` for text, numeric `<v>`, formula `<f>`
 * with `fullCalcOnLoad="1"`).
 */
object XlsxDocumentEngine {

    private const val SS_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val XML_NS = "http://www.w3.org/XML/1998/namespace"
    private const val MAX_DISPLAY_ROWS = 500
    private const val MAX_DISPLAY_COLS = 40
    private val DATE_FORMATTER = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val BUILTIN_DATE_NUMFMT_IDS = setOf(14, 15, 16, 17, 18, 19, 20, 21, 22, 45, 46, 47)

    fun columnLabel(colIndex: Int): String {
        var idx = colIndex
        val sb = StringBuilder()
        while (idx >= 0) {
            val rem = idx % 26
            sb.append(('A'.code + rem).toChar())
            idx = (idx / 26) - 1
        }
        return sb.reverse().toString()
    }

    fun cellRef(rowIndex: Int, colIndex: Int): String = "${columnLabel(colIndex)}${rowIndex + 1}"

    fun parseCellRef(ref: String): Pair<Int, Int>? {
        val clean = ref.trim().uppercase(Locale.ROOT)
        var i = 0
        while (i < clean.length && clean[i] in 'A'..'Z') i++
        if (i == 0 || i == clean.length) return null
        val colPart = clean.substring(0, i)
        val rowNum = clean.substring(i).toIntOrNull() ?: return null
        if (rowNum <= 0) return null
        var col = 0
        for (ch in colPart) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return (rowNum - 1) to (col - 1)
    }

    fun interpretUserInput(row: Int, col: Int, rawInput: String): XlsxCell {
        val trimmed = rawInput.trim()
        return when {
            rawInput.isEmpty() -> XlsxCell(row, col, "", "", null, XlsxCellType.EMPTY)
            trimmed.startsWith("=") && trimmed.length > 1 -> {
                XlsxCell(row, col, trimmed, trimmed, formula = trimmed, type = XlsxCellType.FORMULA)
            }
            trimmed.equals("TRUE", ignoreCase = true) || trimmed.equals("FALSE", ignoreCase = true) -> {
                val norm = trimmed.uppercase(Locale.ROOT)
                XlsxCell(row, col, norm, norm, null, XlsxCellType.BOOLEAN)
            }
            trimmed.toDoubleOrNull()?.isFinite() == true &&
                !(trimmed.length > 1 && trimmed.startsWith("0") && !trimmed.startsWith("0.")) -> {
                XlsxCell(row, col, trimmed, trimmed, null, XlsxCellType.NUMBER)
            }
            else -> XlsxCell(row, col, rawInput, rawInput, null, XlsxCellType.TEXT)
        }
    }

    fun load(
        file: File,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): Result<XlsxWorkbookModel> = runCatching {
        if (!file.exists() || !file.isFile) {
            throw IOException(saver.message(R.string.engine_xlsx_missing, "ملف جدول البيانات غير موجود"))
        }
        val baseline = saver.captureBaseline(file)
        when (val validation = OoxmlSecurity.validateOoxmlPackageFile(file, OoxmlKind.XLSX, saver)) {
            is OoxmlValidationResult.Invalid -> throw IOException(validation.reason)
            OoxmlValidationResult.Valid -> Unit
        }

        ZipFile(file).use { zip ->
            val entryNames = zip.entries().asSequence().map { it.name }.toSet()
            val wbEntry = zip.getEntry("xl/workbook.xml")
                ?: throw IOException(saver.message(R.string.engine_xlsx_workbook, "المصنف لا يحتوي على xl/workbook.xml"))
            val wbXml = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, wbEntry))
            val rels = loadWorkbookRels(zip)
            val sharedStrings = loadSharedStrings(zip)
            val dateStyleIndices = loadDateStyleIndices(zip)

            val warnings = mutableListOf<String>()
            val readOnlyReasons = mutableListOf<String>()

            if (entryNames.any { it.endsWith("vbaProject.bin", ignoreCase = true) }) {
                readOnlyReasons.add(saver.message(R.string.engine_xlsx_macro, "يحتوي المصنف على وحدات ماكرو (.bin)؛ التحرير معطل لحماية الماكرو"))
            }
            if (entryNames.any { it.contains("activeX/", ignoreCase = true) }) {
                readOnlyReasons.add(saver.message(R.string.engine_xlsx_activex, "يحتوي المصنف على عناصر ActiveX محفوظة للقراءة فقط دون تنفيذ"))
            }
            if (entryNames.any { it.contains("embeddings/", ignoreCase = true) }) {
                warnings.add(saver.message(R.string.engine_xlsx_embedded, "يحتوي المصنف على كائنات مضمنة غير قابلة للتنفيذ ومحفوظة دون تغيير"))
            }
            if (!file.canWrite()) {
                readOnlyReasons.add(saver.message(R.string.engine_file_read_only, "الملف للقراءة فقط أو لا تتوفر صلاحية الكتابة"))
            }

            val sheets = mutableListOf<XlsxSheet>()
            var hasUnsupportedFormulas = false
            val sheetNodes = wbXml.getElementsByTagNameNS("*", "sheet")
            for (i in 0 until sheetNodes.length) {
                val sheetEl = sheetNodes.item(i) as? Element ?: continue
                val name = sheetEl.getAttribute("name").ifBlank { "Sheet${i + 1}" }
                val rId = sheetEl.getAttributeNS(R_NS, "id").ifBlank { sheetEl.getAttribute("r:id") }
                val target = rels[rId] ?: continue
                val sheetPath = normalizeXlPath(target)
                val sheetEntry = zip.getEntry(sheetPath) ?: continue
                val sheetXml = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, sheetEntry))
                if (containsUnsupportedFormulas(sheetXml)) hasUnsupportedFormulas = true
                val parsed = parseWorksheet(
                    sheetName = name,
                    entryPath = sheetPath,
                    xml = sheetXml,
                    sharedStrings = sharedStrings,
                    dateStyleIndices = dateStyleIndices,
                )
                if (parsed.second) {
                    warnings.add(saver.message(R.string.engine_xlsx_preview, "تم تحديد المعاينة للورقة \"$name\" ضمن الحدود الآمنة للعرض", name))
                }
                if (parsed.first.mergedRanges.isNotEmpty()) {
                    warnings.add(saver.message(R.string.engine_xlsx_merged, "توجد خلايا مدمجة في \"$name\"؛ سيتم الحفاظ عليها عند التعديل", name))
                }
                sheets.add(parsed.first)
            }

            if (sheets.isEmpty()) {
                throw IOException(saver.message(R.string.engine_xlsx_no_sheets, "لم يتم العثور على أوراق عمل صالحة داخل المصنف"))
            }

            XlsxWorkbookModel(
                filePath = file.absolutePath,
                sheets = sheets,
                isEditable = readOnlyReasons.isEmpty() && !hasUnsupportedFormulas,
                readOnlyReason = readOnlyReasons.firstOrNull(),
                warnings = warnings.distinct(),
                baseline = baseline,
                hasUnsupportedFormulas = hasUnsupportedFormulas,
            )
        }
    }

    suspend fun saveEdits(
        file: File,
        editedCellsBySheetPath: Map<String, Map<Pair<Int, Int>, XlsxCell>>,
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
                val bytes = buildUpdatedXlsxBytes(file, editedCellsBySheetPath, saver)
                out.write(bytes)
            },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.XLSX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    suspend fun saveAs(
        originalFile: File,
        destinationFile: File,
        editedCellsBySheetPath: Map<String, Map<Pair<Int, Int>, XlsxCell>>,
        overwrite: Boolean = false,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): DocumentSaveResult {
        return saver.saveAs(
            destinationFile = destinationFile,
            overwrite = overwrite,
            estimatedPayloadBytes = maxOf(8192L, originalFile.length()),
            writePayload = { out ->
                val bytes = buildUpdatedXlsxBytes(originalFile, editedCellsBySheetPath, saver)
                out.write(bytes)
            },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.XLSX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    suspend fun createEmptyXlsx(
        parentDir: File,
        fileName: String,
        sheetName: String = "Sheet1",
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): Result<File> {
        return saver.createNewDocument(
            parentDir = parentDir,
            fileName = fileName,
            writePayload = { out -> out.write(buildFreshXlsxBytes(sheetName)) },
            validator = { temp ->
                when (val res = OoxmlSecurity.validateOoxmlPackageFile(temp, OoxmlKind.XLSX, saver)) {
                    OoxmlValidationResult.Valid -> Result.success(Unit)
                    is OoxmlValidationResult.Invalid -> Result.failure(IOException(res.reason))
                }
            },
        )
    }

    fun buildFreshXlsxBytes(sheetName: String = "Sheet1"): ByteArray {
        val safeSheetName = sheetName.replace(Regex("[\\\\/?*\\[\\]:]"), "").ifBlank { "Sheet1" }.take(31)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", minimalContentTypesXml())
            writeZipEntry(zos, "_rels/.rels", minimalRootRelsXml())
            writeZipEntry(zos, "xl/_rels/workbook.xml.rels", minimalWorkbookRelsXml())
            writeZipEntry(zos, "xl/workbook.xml", minimalWorkbookXml(safeSheetName))
            writeZipEntry(zos, "xl/styles.xml", minimalStylesXml())
            writeZipEntry(zos, "xl/worksheets/sheet1.xml", minimalSheetXml())
        }
        return baos.toByteArray()
    }

    private fun buildUpdatedXlsxBytes(
        originalFile: File,
        editedCellsBySheetPath: Map<String, Map<Pair<Int, Int>, XlsxCell>>,
        saver: DocumentTransactionSaver = DocumentTransactionSaver(),
    ): ByteArray {
        val hasFormulaChanges = editedCellsBySheetPath.values.any { map ->
            map.values.any { !it.formula.isNullOrBlank() }
        }
        val baos = ByteArrayOutputStream()
        ZipFile(originalFile).use { zip ->
            val updatedEntries = HashMap<String, ByteArray>()
            for ((sheetPath, edits) in editedCellsBySheetPath) {
                if (edits.isEmpty()) continue
                val entry = zip.getEntry(sheetPath) ?: continue
                val doc = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry, messages = saver), messages = saver)
                if (containsUnsupportedFormulas(doc)) {
                    throw IOException(
                        saver.message(
                            R.string.ui_xlsx_grouped_formulas_read_only,
                            "يحتوي المصنف على صيغ مرتبطة. التحرير معطّل لحماية الصيغ ونتائجها.",
                        ),
                    )
                }
                applyCellEditsToSheetXml(doc, edits)
                updatedEntries[sheetPath] = OoxmlSecurity.serializeXml(doc)
            }
            if (hasFormulaChanges) {
                zip.getEntry("xl/workbook.xml")?.let { wbEntry ->
                    val wbDoc = OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, wbEntry, messages = saver), messages = saver)
                    ensureFullCalcOnLoad(wbDoc)
                    updatedEntries["xl/workbook.xml"] = OoxmlSecurity.serializeXml(wbDoc)
                }
            }

            ZipOutputStream(baos).use { zos ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!OoxmlSecurity.isSafeArchiveEntryName(entry.name)) continue
                    val data = updatedEntries[entry.name] ?: OoxmlSecurity.readEntryBytesBounded(
                        zip, entry, OoxmlSecurity.MAX_TOTAL_UNCOMPRESSED_BYTES, saver,
                    )
                    writeZipEntry(zos, entry.name, data)
                }
            }
        }
        return baos.toByteArray()
    }

    private fun applyCellEditsToSheetXml(doc: Document, edits: Map<Pair<Int, Int>, XlsxCell>) {
        val root = doc.documentElement
        val sheetData = findFirstChild(root, "sheetData")
            ?: doc.createElementNS(SS_NS, "sheetData").also { root.appendChild(it) }

        val rowMap = HashMap<Int, Element>()
        val rowChildren = sheetData.childNodes
        for (i in 0 until rowChildren.length) {
            val rowEl = rowChildren.item(i) as? Element ?: continue
            if (localName(rowEl) != "row") continue
            val rAttr = rowEl.getAttribute("r").toIntOrNull() ?: continue
            rowMap[rAttr - 1] = rowEl
        }

        val editsByRow = edits.entries.groupBy { it.key.first }
        for ((rowIdx, rowEntries) in editsByRow.toSortedMap()) {
            val rowNum1Based = rowIdx + 1
            val rowEl = rowMap[rowIdx] ?: doc.createElementNS(SS_NS, "row").apply {
                setAttribute("r", rowNum1Based.toString())
                insertRowSorted(sheetData, this, rowNum1Based)
                rowMap[rowIdx] = this
            }

            val cellMap = HashMap<Int, Element>()
            val cChildren = rowEl.childNodes
            for (j in 0 until cChildren.length) {
                val cEl = cChildren.item(j) as? Element ?: continue
                if (localName(cEl) != "c") continue
                val coord = parseCellRef(cEl.getAttribute("r")) ?: continue
                cellMap[coord.second] = cEl
            }

            for ((coord, editedCell) in rowEntries.sortedBy { it.key.second }) {
                val colIdx = coord.second
                val existingC = cellMap[colIdx]
                if (editedCell.type == XlsxCellType.EMPTY && editedCell.rawValue.isEmpty() && editedCell.formula.isNullOrBlank()) {
                    if (existingC != null) {
                        clearCellElement(existingC)
                    }
                    continue
                }
                val cEl = existingC ?: doc.createElementNS(SS_NS, "c").apply {
                    setAttribute("r", cellRef(rowIdx, colIdx))
                    insertCellSorted(rowEl, this, colIdx)
                    cellMap[colIdx] = this
                }
                writeCellElement(doc, cEl, editedCell)
            }
        }
    }

    private fun clearCellElement(cEl: Element) {
        cEl.removeAttribute("t")
        val toRemove = mutableListOf<Node>()
        for (i in 0 until cEl.childNodes.length) {
            toRemove.add(cEl.childNodes.item(i))
        }
        toRemove.forEach { cEl.removeChild(it) }
    }

    private fun writeCellElement(doc: Document, cEl: Element, cell: XlsxCell) {
        val toRemove = mutableListOf<Node>()
        for (i in 0 until cEl.childNodes.length) {
            toRemove.add(cEl.childNodes.item(i))
        }
        toRemove.forEach { cEl.removeChild(it) }

        val ns = cEl.namespaceURI ?: SS_NS
        val formulaText = cell.formula?.trim()?.removePrefix("=")
        if (!formulaText.isNullOrBlank()) {
            cEl.removeAttribute("t")
            val fEl = doc.createElementNS(ns, "f")
            fEl.textContent = formulaText
            cEl.appendChild(fEl)
            return
        }

        val num = cell.rawValue.trim().toDoubleOrNull()
        val isExplicitText = cell.type == XlsxCellType.TEXT ||
            (cell.rawValue.length > 1 && cell.rawValue.startsWith("0") && !cell.rawValue.startsWith("0."))
        when {
            cell.type == XlsxCellType.BOOLEAN -> {
                cEl.setAttribute("t", "b")
                val vEl = doc.createElementNS(ns, "v")
                vEl.textContent = if (cell.rawValue.equals("TRUE", ignoreCase = true) || cell.rawValue == "1") "1" else "0"
                cEl.appendChild(vEl)
            }
            !isExplicitText && (cell.type == XlsxCellType.NUMBER || cell.type == XlsxCellType.DATE) && num != null -> {
                cEl.removeAttribute("t")
                val vEl = doc.createElementNS(ns, "v")
                vEl.textContent = cell.rawValue.trim()
                cEl.appendChild(vEl)
            }
            else -> {
                cEl.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(ns, "is")
                val tEl = doc.createElementNS(ns, "t")
                if (cell.rawValue.startsWith(" ") || cell.rawValue.endsWith(" ")) {
                    tEl.setAttributeNS(XML_NS, "xml:space", "preserve")
                }
                tEl.textContent = cell.rawValue
                isEl.appendChild(tEl)
                cEl.appendChild(isEl)
            }
        }
    }

    private fun parseWorksheet(
        sheetName: String,
        entryPath: String,
        xml: Document,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>,
    ): Pair<XlsxSheet, Boolean> {
        val cells = LinkedHashMap<Pair<Int, Int>, XlsxCell>()
        var maxRow = 0
        var maxCol = 0
        var wasBounded = false

        val rowNodes = xml.getElementsByTagNameNS("*", "row")
        for (i in 0 until rowNodes.length) {
            val rowEl = rowNodes.item(i) as? Element ?: continue
            val rowIdxHint = (rowEl.getAttribute("r").toIntOrNull()?.minus(1)) ?: i
            if (rowIdxHint >= MAX_DISPLAY_ROWS) {
                wasBounded = true
                continue
            }
            val cNodes = rowEl.childNodes
            for (j in 0 until cNodes.length) {
                val cEl = cNodes.item(j) as? Element ?: continue
                if (localName(cEl) != "c") continue
                val coord = parseCellRef(cEl.getAttribute("r")) ?: continue
                if (coord.first >= MAX_DISPLAY_ROWS || coord.second >= MAX_DISPLAY_COLS) {
                    wasBounded = true
                    continue
                }
                val tAttr = cEl.getAttribute("t")
                val styleIdx = cEl.getAttribute("s").toIntOrNull()
                val fEl = findFirstChild(cEl, "f")
                val vEl = findFirstChild(cEl, "v")
                val isEl = findFirstChild(cEl, "is")

                val formula = fEl?.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let { "=$it" }
                val rawV = vEl?.textContent ?: ""

                val (display, raw, type) = when {
                    fEl != null -> {
                        val cached = resolveNonFormulaValue(tAttr, rawV, isEl, sharedStrings, styleIdx, dateStyleIndices)
                        Triple(cached.first.ifEmpty { formula.orEmpty() }, formula.orEmpty(), XlsxCellType.FORMULA)
                    }
                    tAttr == "s" -> {
                        val idx = rawV.trim().toIntOrNull()
                        val str = if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                        Triple(str, str, XlsxCellType.TEXT)
                    }
                    tAttr == "inlineStr" -> {
                        val str = collectInlineString(isEl)
                        Triple(str, str, XlsxCellType.TEXT)
                    }
                    tAttr == "str" -> Triple(rawV, rawV, XlsxCellType.TEXT)
                    tAttr == "b" -> {
                        val b = if (rawV.trim() == "1") "TRUE" else "FALSE"
                        Triple(b, b, XlsxCellType.BOOLEAN)
                    }
                    tAttr == "e" -> Triple(rawV, rawV, XlsxCellType.ERROR)
                    rawV.isNotEmpty() -> {
                        val num = rawV.trim().toDoubleOrNull()
                        if (num != null && styleIdx != null && styleIdx in dateStyleIndices) {
                            val dateStr = formatExcelSerialDate(num)
                            Triple(dateStr, rawV.trim(), XlsxCellType.DATE)
                        } else {
                            Triple(formatNumericDisplay(rawV.trim()), rawV.trim(), XlsxCellType.NUMBER)
                        }
                    }
                    else -> Triple("", "", XlsxCellType.EMPTY)
                }

                if (type != XlsxCellType.EMPTY || formula != null) {
                    cells[coord] = XlsxCell(
                        row = coord.first,
                        col = coord.second,
                        displayText = display,
                        rawValue = raw,
                        formula = formula,
                        type = type,
                        isHeaderStyled = coord.first == 0,
                    )
                    maxRow = maxOf(maxRow, coord.first + 1)
                    maxCol = maxOf(maxCol, coord.second + 1)
                }
            }
        }

        val mergedRanges = mutableListOf<String>()
        val mergeNodes = xml.getElementsByTagNameNS("*", "mergeCell")
        for (i in 0 until mergeNodes.length) {
            val el = mergeNodes.item(i) as? Element ?: continue
            el.getAttribute("ref").takeIf { it.isNotBlank() }?.let { mergedRanges.add(it) }
        }

        return XlsxSheet(
            name = sheetName,
            entryPath = entryPath,
            cells = cells,
            rowCount = maxOf(maxRow, 20),
            colCount = maxOf(maxCol, 8),
            mergedRanges = mergedRanges,
        ) to wasBounded
    }

    private fun containsUnsupportedFormulas(sheet: Document): Boolean {
        val formulas = sheet.getElementsByTagNameNS("*", "f")
        for (index in 0 until formulas.length) {
            val formula = formulas.item(index) as? Element ?: continue
            val type = formula.getAttribute("t")
            if ((type.isNotEmpty() && type != "normal") || formula.textContent.isNullOrBlank()) return true
        }
        return false
    }

    private fun resolveNonFormulaValue(
        tAttr: String,
        rawV: String,
        isEl: Element?,
        sharedStrings: List<String>,
        styleIdx: Int?,
        dateStyleIndices: Set<Int>,
    ): Triple<String, String, XlsxCellType> {
        return when {
            tAttr == "s" -> {
                val idx = rawV.trim().toIntOrNull()
                val str = if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                Triple(str, str, XlsxCellType.TEXT)
            }
            tAttr == "inlineStr" -> {
                val str = collectInlineString(isEl)
                Triple(str, str, XlsxCellType.TEXT)
            }
            tAttr == "str" -> Triple(rawV, rawV, XlsxCellType.TEXT)
            tAttr == "b" -> {
                val b = if (rawV.trim() == "1") "TRUE" else "FALSE"
                Triple(b, b, XlsxCellType.BOOLEAN)
            }
            tAttr == "e" -> Triple(rawV, rawV, XlsxCellType.ERROR)
            rawV.isNotEmpty() -> {
                val num = rawV.trim().toDoubleOrNull()
                if (num != null && styleIdx != null && styleIdx in dateStyleIndices) {
                    Triple(formatExcelSerialDate(num), rawV.trim(), XlsxCellType.DATE)
                } else {
                    Triple(formatNumericDisplay(rawV.trim()), rawV.trim(), XlsxCellType.NUMBER)
                }
            }
            else -> Triple("", "", XlsxCellType.EMPTY)
        }
    }

    fun formatExcelSerialDate(serial: Double): String {
        val wholeDays = serial.toInt()
        if (wholeDays <= 0 || wholeDays > 100_000) return formatNumericDisplay(serial.toString())
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
            clear()
            set(1899, Calendar.DECEMBER, 30)
            // Excel treats 1900 as leap year; days >= 60 already offset naturally via Dec 30 base
            add(Calendar.DAY_OF_YEAR, if (wholeDays < 60) wholeDays + 1 else wholeDays)
        }
        return synchronized(DATE_FORMATTER) {
            DATE_FORMATTER.format(cal.time)
        }
    }

    private fun formatNumericDisplay(raw: String): String {
        val d = raw.toDoubleOrNull() ?: return raw
        if (d % 1.0 == 0.0 && raw.length <= 15 && !raw.contains('e', ignoreCase = true)) {
            return d.toLong().toString()
        }
        return raw
    }

    private fun loadWorkbookRels(zip: ZipFile): Map<String, String> {
        val entry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return emptyMap()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptyMap()
        val map = mutableMapOf<String, String>()
        val rels = xml.getElementsByTagName("Relationship")
        for (i in 0 until rels.length) {
            val el = rels.item(i) as? Element ?: continue
            if (el.getAttribute("TargetMode").equals("External", ignoreCase = true)) continue
            val id = el.getAttribute("Id")
            val target = el.getAttribute("Target")
            if (id.isNotBlank() && target.isNotBlank() && OoxmlSecurity.isSafeArchiveEntryName(target)) {
                map[id] = target
            }
        }
        return map
    }

    private fun loadSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptyList()
        val list = mutableListOf<String>()
        val siNodes = xml.getElementsByTagNameNS("*", "si")
        for (i in 0 until siNodes.length) {
            val si = siNodes.item(i) as? Element ?: continue
            list.add(collectInlineString(si))
        }
        return list
    }

    private fun loadDateStyleIndices(zip: ZipFile): Set<Int> {
        val entry = zip.getEntry("xl/styles.xml") ?: return emptySet()
        val xml = runCatching { OoxmlSecurity.parseXmlStrict(OoxmlSecurity.readEntryBytesBounded(zip, entry)) }.getOrNull()
            ?: return emptySet()
        val customDateIds = HashSet<Int>()
        val numFmts = xml.getElementsByTagNameNS("*", "numFmt")
        for (i in 0 until numFmts.length) {
            val el = numFmts.item(i) as? Element ?: continue
            val id = el.getAttribute("numFmtId").toIntOrNull() ?: continue
            val code = el.getAttribute("formatCode").lowercase(Locale.ROOT)
            if ((code.contains("yy") || code.contains("mm") || code.contains("dd")) && !code.contains("red")) {
                customDateIds.add(id)
            }
        }
        val result = HashSet<Int>()
        val cellXfs = xml.getElementsByTagNameNS("*", "cellXfs").item(0) as? Element ?: return emptySet()
        var xfIndex = 0
        for (i in 0 until cellXfs.childNodes.length) {
            val xf = cellXfs.childNodes.item(i) as? Element ?: continue
            if (localName(xf) != "xf") continue
            val fmtId = xf.getAttribute("numFmtId").toIntOrNull()
            if (fmtId != null && (fmtId in BUILTIN_DATE_NUMFMT_IDS || fmtId in customDateIds)) {
                result.add(xfIndex)
            }
            xfIndex++
        }
        return result
    }

    private fun ensureFullCalcOnLoad(wbDoc: Document) {
        val root = wbDoc.documentElement
        val calcPr = findFirstChild(root, "calcPr")
            ?: wbDoc.createElementNS(root.namespaceURI ?: SS_NS, "calcPr").also { root.appendChild(it) }
        calcPr.setAttribute("fullCalcOnLoad", "1")
    }

    private fun collectInlineString(el: Element?): String {
        if (el == null) return ""
        val sb = StringBuilder()
        val tNodes = el.getElementsByTagNameNS("*", "t")
        for (i in 0 until tNodes.length) {
            sb.append(tNodes.item(i).textContent ?: "")
        }
        return sb.toString()
    }

    private fun normalizeXlPath(target: String): String {
        val clean = target.replace('\\', '/').trimStart('/')
        return if (clean.startsWith("xl/")) clean else "xl/$clean"
    }

    private fun findFirstChild(parent: Element, local: String): Element? {
        for (i in 0 until parent.childNodes.length) {
            val el = parent.childNodes.item(i) as? Element ?: continue
            if (localName(el) == local) return el
        }
        return null
    }

    private fun localName(el: Element): String = el.localName ?: el.tagName.substringAfter(':')

    private fun insertRowSorted(sheetData: Element, newRow: Element, rowNum1Based: Int) {
        for (i in 0 until sheetData.childNodes.length) {
            val existing = sheetData.childNodes.item(i) as? Element ?: continue
            if (localName(existing) != "row") continue
            val existingNum = existing.getAttribute("r").toIntOrNull() ?: continue
            if (existingNum > rowNum1Based) {
                sheetData.insertBefore(newRow, existing)
                return
            }
        }
        sheetData.appendChild(newRow)
    }

    private fun insertCellSorted(rowEl: Element, newCell: Element, colIdx: Int) {
        for (i in 0 until rowEl.childNodes.length) {
            val existing = rowEl.childNodes.item(i) as? Element ?: continue
            if (localName(existing) != "c") continue
            val coord = parseCellRef(existing.getAttribute("r")) ?: continue
            if (coord.second > colIdx) {
                rowEl.insertBefore(newCell, existing)
                return
            }
        }
        rowEl.appendChild(newCell)
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, data: ByteArray) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(data)
        zos.closeEntry()
    }

    private fun minimalContentTypesXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>""".toByteArray(Charsets.UTF_8)

    private fun minimalRootRelsXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

    private fun minimalWorkbookRelsXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

    private fun minimalWorkbookXml(sheetName: String): ByteArray {
        val escaped = sheetName
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="$escaped" sheetId="1" r:id="rId1"/></sheets>
</workbook>""".toByteArray(Charsets.UTF_8)
    }

    private fun minimalStylesXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts>
<fills count="1"><fill><patternFill patternType="none"/></fill></fills>
<borders count="1"><border/></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs>
</styleSheet>""".toByteArray(Charsets.UTF_8)

    private fun minimalSheetXml(): ByteArray = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetData/>
</worksheet>""".toByteArray(Charsets.UTF_8)
}
