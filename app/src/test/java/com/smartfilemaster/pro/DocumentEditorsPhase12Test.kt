package com.smartfilemaster.pro

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.smartfilemaster.pro.data.FileIoAdapter
import com.smartfilemaster.pro.data.LocalFileIoAdapter
import com.smartfilemaster.pro.docs.CsvTableParser
import com.smartfilemaster.pro.docs.DocxAlignment
import com.smartfilemaster.pro.docs.DocxBlock
import com.smartfilemaster.pro.docs.DocxDocumentEngine
import com.smartfilemaster.pro.docs.DocxParagraphStyle
import com.smartfilemaster.pro.docs.DocxRun
import com.smartfilemaster.pro.docs.DocumentSaveResult
import com.smartfilemaster.pro.docs.DocumentTransactionSaver
import com.smartfilemaster.pro.docs.LineSeparatorStyle
import com.smartfilemaster.pro.docs.OoxmlKind
import com.smartfilemaster.pro.docs.OoxmlSecurity
import com.smartfilemaster.pro.docs.OoxmlValidationResult
import com.smartfilemaster.pro.docs.TextDocumentCodec
import com.smartfilemaster.pro.docs.TextEncodeResult
import com.smartfilemaster.pro.docs.XlsxCell
import com.smartfilemaster.pro.docs.XlsxCellType
import com.smartfilemaster.pro.docs.XlsxDocumentEngine
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.components.NewDocumentDialog
import com.smartfilemaster.pro.ui.components.NewDocumentDialogContent
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.ui.viewers.DocxEditorScreen
import com.smartfilemaster.pro.ui.viewers.TextEncodingChoice
import com.smartfilemaster.pro.ui.viewers.TextViewerScreen
import com.smartfilemaster.pro.ui.viewers.XlsxEditorScreen
import com.smartfilemaster.pro.util.FileOpenTarget
import com.smartfilemaster.pro.util.ViewerRouting
import com.smartfilemaster.pro.viewmodel.NewDocumentKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h800dp")
class DocumentEditorsPhase12Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val tempDir: File = createTempDirectory("phase12_docs_test").toFile()

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    // =========================================================================
    // 1. Text / Code / Encoding / Line Ending / Unmappable / Safeguard Tests
    // =========================================================================

    @Test
    fun `text codec preserves utf8 arabic utf16 bom crlf and rejects unmappable characters`() {
        // UTF-8 Arabic + English + CRLF preservation
        val crlfArabicFile = File(tempDir, "notes.txt")
        crlfArabicFile.writeBytes("مرحبا بالعالم\r\nSecond Line\r\n".toByteArray(Charsets.UTF_8))
        val loadedUtf8 = TextDocumentCodec.loadForEditing(crlfArabicFile)
        assertTrue(loadedUtf8.isEditable)
        assertEquals("UTF-8", loadedUtf8.charsetName)
        assertFalse(loadedUtf8.hadBom)
        assertEquals(LineSeparatorStyle.CRLF, loadedUtf8.lineSeparator)
        assertEquals("مرحبا بالعالم\nSecond Line\n", loadedUtf8.normalizedText)

        val reEncodedUtf8 = TextDocumentCodec.encodeForSave(
            normalizedText = loadedUtf8.normalizedText + "سطر ثالث",
            charsetName = loadedUtf8.charsetName,
            includeBom = loadedUtf8.hadBom,
            lineSeparator = loadedUtf8.lineSeparator,
        )
        assertTrue(reEncodedUtf8 is TextEncodeResult.Success)
        val savedBytes = (reEncodedUtf8 as TextEncodeResult.Success).bytes
        assertEquals("مرحبا بالعالم\r\nSecond Line\r\nسطر ثالث", String(savedBytes, Charsets.UTF_8))

        // UTF-16LE BOM preservation
        val utf16File = File(tempDir, "unicode.txt")
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        utf16File.writeBytes(bom + "تقرير\nReport".toByteArray(Charsets.UTF_16LE))
        val loaded16 = TextDocumentCodec.loadForEditing(utf16File)
        assertTrue(loaded16.hadBom)
        assertEquals("UTF-16LE", loaded16.charsetName)
        assertEquals("تقرير\nReport", loaded16.normalizedText)
        val reEncoded16 = TextDocumentCodec.encodeForSave(
            normalizedText = loaded16.normalizedText,
            charsetName = loaded16.charsetName,
            includeBom = loaded16.hadBom,
            lineSeparator = loaded16.lineSeparator,
        ) as TextEncodeResult.Success
        assertEquals(0xFF.toByte(), reEncoded16.bytes[0])
        assertEquals(0xFE.toByte(), reEncoded16.bytes[1])

        // Windows-1256 Arabic encoding support
        val win1256 = Charset.forName("windows-1256")
        val ar1256Bytes = "مرحبا 123".toByteArray(win1256)
        val ar1256File = File(tempDir, "legacy_ar.txt").apply { writeBytes(ar1256Bytes) }
        val loaded1256 = TextDocumentCodec.loadForEditing(ar1256File, TextEncodingChoice.WINDOWS_1256)
        assertEquals("مرحبا 123", loaded1256.normalizedText)

        // Strict CodingErrorAction.REPORT rejects Arabic under ISO-8859-1 instead of silent '?'
        val unmappable = TextDocumentCodec.encodeForSave(
            normalizedText = "Hello مرحبا",
            charsetName = "ISO-8859-1",
            includeBom = false,
            lineSeparator = LineSeparatorStyle.LF,
        )
        assertTrue(unmappable is TextEncodeResult.UnmappableCharacters)
    }

    @Test
    fun `text codec enforces 1mb safe edit limit and csv parser preserves exact strings`() {
        val huge = File(tempDir, "huge.log")
        huge.writeBytes(ByteArray((TextDocumentCodec.MAX_EDITABLE_BYTES + 2048).toInt()) { 'A'.code.toByte() })
        val loadedHuge = TextDocumentCodec.loadForEditing(huge)
        assertFalse(loadedHuge.isEditable)
        assertTrue(loadedHuge.isTruncated)
        assertNotNull(loadedHuge.readOnlyReason)

        // Lossless CSV parsing & serialization
        val rawCsv = "ID,Name,Note\n\"00451\",\"أحمد, علي\",\"Line1\nLine2\"\n0009,\"Quote \"\"X\"\"\",\n"
        val delimiter = CsvTableParser.detectDelimiter(rawCsv, "data.csv")
        assertEquals(',', delimiter)
        val table = CsvTableParser.parse(rawCsv, delimiter)
        assertEquals(3, table.rows.size)
        assertEquals("00451", table.rows[1][0])
        assertEquals("أحمد, علي", table.rows[1][1])
        assertEquals("Line1\nLine2", table.rows[1][2])
        assertEquals("0009", table.rows[2][0])
        assertEquals("Quote \"X\"", table.rows[2][1])
        assertEquals("", table.rows[2][2])

        val serialized = CsvTableParser.serialize(table.rows, delimiter)
        val reparsed = CsvTableParser.parse(serialized, delimiter)
        assertEquals(table.rows, reparsed.rows)

        // TSV detection
        assertEquals('\t', CsvTableParser.detectDelimiter("A\tB\n1\t2\n", "items.tsv"))
    }

    // =========================================================================
    // 2. DOCX Creation, Targeted XML Editing & Untouched Asset Preservation
    // =========================================================================

    @Test
    fun `docx engine creates edits and preserves untouched styles media and header xml`() = runBlocking<Unit> {
        val docFile = File(tempDir, "report.docx")
        val createRes = DocxDocumentEngine.createEmptyDocx(tempDir, "report.docx", "عنوان المستند")
        assertTrue(createRes.isSuccess)
        assertEquals(OoxmlValidationResult.Valid, OoxmlSecurity.validateOoxmlPackageFile(docFile, OoxmlKind.DOCX))

        // Augment the DOCX with untouched custom styles, header1.xml, media image, and a table
        val mediaBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val headerBytes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:p><w:r><w:t>UNTOUCHED HEADER</w:t></w:r></w:p></w:hdr>""".toByteArray()
        val richDocXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p>
                  <w:r><w:t>الفقرة الأولى</w:t></w:r>
                </w:p>
                <w:tbl>
                  <w:tr>
                    <w:tc><w:p><w:r><w:t>A1</w:t></w:r></w:p></w:tc>
                    <w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc>
                  </w:tr>
                </w:tbl>
                <w:sectPr/>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray()

        val originalStylesBytes = readZipEntryBytes(docFile, "word/styles.xml")!!
        rewriteZipReplacingAndAdding(
            file = docFile,
            replacements = mapOf("word/document.xml" to richDocXml),
            additions = mapOf(
                "word/media/pic.png" to mediaBytes,
                "word/header1.xml" to headerBytes,
            ),
        )

        val loaded = DocxDocumentEngine.load(docFile).getOrThrow()
        assertTrue(loaded.isEditable)
        assertEquals(2, loaded.blocks.size)
        val p0 = loaded.blocks[0] as DocxBlock.Paragraph
        val t0 = loaded.blocks[1] as DocxBlock.Table
        assertEquals("الفقرة الأولى", p0.plainText)
        assertEquals("A1", t0.rows[0][0].text)

        // Apply formatting + Arabic RTL + table edit + new bullet list paragraph
        val editedBlocks = listOf(
            p0.copy(
                style = DocxParagraphStyle.HEADING_1,
                alignment = DocxAlignment.RIGHT,
                isRtl = true,
                runs = listOf(
                    DocxRun(
                        text = "عنوان معدّل بالعربية",
                        bold = true,
                        italic = true,
                        underline = true,
                        fontSizeSp = 22f,
                        colorHex = "1E3A8A",
                    )
                ),
            ),
            t0.copy(
                rows = listOf(
                    listOf(
                        t0.rows[0][0].copy(text = "تم التعديل"),
                        t0.rows[0][1],
                    )
                )
            ),
            DocxBlock.Paragraph(
                style = DocxParagraphStyle.BULLET_LIST,
                runs = listOf(DocxRun(text = "عنصر قائمة جديد")),
            ),
        )

        val saveRes = DocxDocumentEngine.saveExisting(docFile, editedBlocks, loaded.baseline)
        assertTrue(saveRes is DocumentSaveResult.Success)
        assertEquals(OoxmlValidationResult.Valid, OoxmlSecurity.validateOoxmlPackageFile(docFile, OoxmlKind.DOCX))

        // Verify untouched parts preserved byte-for-byte
        assertArrayEquals(originalStylesBytes, readZipEntryBytes(docFile, "word/styles.xml"))
        assertArrayEquals(mediaBytes, readZipEntryBytes(docFile, "word/media/pic.png"))
        assertArrayEquals(headerBytes, readZipEntryBytes(docFile, "word/header1.xml"))

        // Reload and verify edited content
        val reloaded = DocxDocumentEngine.load(docFile).getOrThrow()
        val rp0 = reloaded.blocks[0] as DocxBlock.Paragraph
        val rt0 = reloaded.blocks[1] as DocxBlock.Table
        val rp2 = reloaded.blocks[2] as DocxBlock.Paragraph
        assertEquals(DocxParagraphStyle.HEADING_1, rp0.style)
        assertEquals(DocxAlignment.RIGHT, rp0.alignment)
        assertEquals(true, rp0.isRtl)
        assertEquals("عنوان معدّل بالعربية", rp0.plainText)
        assertTrue(rp0.runs.first().bold)
        assertTrue(rp0.runs.first().italic)
        assertTrue(rp0.runs.first().underline)
        assertEquals("1E3A8A", rp0.runs.first().colorHex)
        assertEquals("تم التعديل", rt0.rows[0][0].text)
        assertEquals("B1", rt0.rows[0][1].text)
        assertEquals(DocxParagraphStyle.BULLET_LIST, rp2.style)
        assertEquals("عنصر قائمة جديد", rp2.plainText)
    }

    @Test
    fun `docx engine rejects xxe dtd and zip slip and degrades tracked changes to safe read only`() = runBlocking<Unit> {
        // 1. Zip-slip entry rejection
        val slipZip = File(tempDir, "slip.docx")
        ZipOutputStream(slipZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.xml"))
            zos.write("<evil/>".toByteArray())
            zos.closeEntry()
        }
        val slipCheck = OoxmlSecurity.validateOoxmlPackageFile(slipZip, OoxmlKind.DOCX)
        assertTrue(slipCheck is OoxmlValidationResult.Invalid)
        assertTrue(DocxDocumentEngine.load(slipZip).isFailure)

        // 2. XXE DOCTYPE rejection
        val xxeFile = File(tempDir, "xxe.docx")
        DocxDocumentEngine.createEmptyDocx(tempDir, "xxe.docx", "ok").getOrThrow()
        val xxeXml = """<?xml version="1.0"?><!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>""".toByteArray()
        rewriteZipReplacingAndAdding(xxeFile, mapOf("word/document.xml" to xxeXml), emptyMap())
        assertTrue(OoxmlSecurity.validateOoxmlPackageFile(xxeFile, OoxmlKind.DOCX) is OoxmlValidationResult.Invalid)
        assertTrue(DocxDocumentEngine.load(xxeFile).isFailure)

        // 3. Tracked changes -> read-only degradation + Save Editable Copy
        val trackedFile = File(tempDir, "tracked.docx")
        DocxDocumentEngine.createEmptyDocx(tempDir, "tracked.docx", "Base").getOrThrow()
        val trackedXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Visible Text</w:t></w:r><w:ins w:id="1"><w:r><w:t>Tracked</w:t></w:r></w:ins></w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray()
        rewriteZipReplacingAndAdding(trackedFile, mapOf("word/document.xml" to trackedXml), emptyMap())
        val trackedLoaded = DocxDocumentEngine.load(trackedFile).getOrThrow()
        assertFalse(trackedLoaded.isEditable)
        assertNotNull(trackedLoaded.readOnlyReason)

        val editableCopy = File(tempDir, "tracked_clean.docx")
        val copyRes = DocxDocumentEngine.saveAs(
            originalFile = trackedFile,
            destinationFile = editableCopy,
            blocks = trackedLoaded.blocks,
            compatibleCleanCopy = true,
        )
        assertTrue(copyRes is DocumentSaveResult.Success)
        assertTrue(DocxDocumentEngine.load(editableCopy).getOrThrow().isEditable)

        // 4. ActiveX control entry forces safe read-only mode
        val activeXFile = File(tempDir, "activex.docx")
        DocxDocumentEngine.createEmptyDocx(tempDir, "activex.docx", "Control").getOrThrow()
        rewriteZipReplacingAndAdding(
            activeXFile,
            replacements = emptyMap(),
            additions = mapOf("word/activeX/activeX1.xml" to "<ax:ocx xmlns:ax=\"http://example.com\"/>".toByteArray()),
        )
        val activeXLoaded = DocxDocumentEngine.load(activeXFile).getOrThrow()
        assertFalse(activeXLoaded.isEditable)
    }

    // =========================================================================
    // 3. XLSX Creation, Formula/Cell Edits, Multi-Sheet & Macro Guard Tests
    // =========================================================================

    @Test
    fun `xlsx engine creates edits numeric text date formula and preserves untouched sheet and merges`() = runBlocking<Unit> {
        val xlsxFile = File(tempDir, "budget.xlsx")
        val createRes = XlsxDocumentEngine.createEmptyXlsx(tempDir, "budget.xlsx", "Main")
        assertTrue(createRes.isSuccess)
        assertEquals(OoxmlValidationResult.Valid, OoxmlSecurity.validateOoxmlPackageFile(xlsxFile, OoxmlKind.XLSX))

        // Craft a two-sheet workbook with sharedStrings, formula + cached value, mergedCells, and untouched second sheet
        val secondSheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>KEEP_SHEET_2</t></is></c></row></sheetData></worksheet>""".toByteArray()
        val sheet1WithFormulaAndMerge = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1"><v>10</v></c>
                  <c r="C1"><v>20</v></c>
                  <c r="D1"><f>B1+C1</f><v>30</v></c>
                </row>
              </sheetData>
              <mergeCells count="1"><mergeCell ref="E1:F1"/></mergeCells>
            </worksheet>
        """.trimIndent().toByteArray()
        val sharedStrings = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="1" uniqueCount="1"><si><t>المنتج</t></si></sst>""".toByteArray()
        val wbXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Main" sheetId="1" r:id="rId1"/><sheet name="Archive" sheetId="2" r:id="rId2"/></sheets></workbook>""".toByteArray()
        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/></Relationships>""".toByteArray()

        rewriteZipReplacingAndAdding(
            file = xlsxFile,
            replacements = mapOf(
                "xl/workbook.xml" to wbXml,
                "xl/_rels/workbook.xml.rels" to wbRels,
                "xl/worksheets/sheet1.xml" to sheet1WithFormulaAndMerge,
            ),
            additions = mapOf(
                "xl/sharedStrings.xml" to sharedStrings,
                "xl/worksheets/sheet2.xml" to secondSheetXml,
            ),
        )

        val wb = XlsxDocumentEngine.load(xlsxFile).getOrThrow()
        assertTrue(wb.isEditable)
        assertEquals(2, wb.sheets.size)
        val mainSheet = wb.sheets[0]
        assertEquals("المنتج", mainSheet.cells[0 to 0]?.displayText)
        assertEquals("30", mainSheet.cells[0 to 3]?.displayText)
        assertEquals("=B1+C1", mainSheet.cells[0 to 3]?.rawValue)
        assertEquals(listOf("E1:F1"), mainSheet.mergedRanges)

        val editedMap = mapOf(
            mainSheet.entryPath to mapOf(
                (0 to 0) to XlsxDocumentEngine.interpretUserInput(0, 0, "اسم الصنف الجديد"),
                (0 to 1) to XlsxDocumentEngine.interpretUserInput(0, 1, "125.5"),
                (0 to 3) to XlsxDocumentEngine.interpretUserInput(0, 3, "=B1*2"),
                (1 to 0) to XlsxDocumentEngine.interpretUserInput(1, 0, "2026-11-28"),
                (1 to 1) to XlsxDocumentEngine.interpretUserInput(1, 1, "TRUE"),
            )
        )
        val saveRes = XlsxDocumentEngine.saveEdits(xlsxFile, editedMap, wb.baseline)
        assertTrue(saveRes is DocumentSaveResult.Success)
        assertEquals(OoxmlValidationResult.Valid, OoxmlSecurity.validateOoxmlPackageFile(xlsxFile, OoxmlKind.XLSX))

        // Untouched sheet2 preserved verbatim & fullCalcOnLoad set in workbook.xml
        assertArrayEquals(secondSheetXml, readZipEntryBytes(xlsxFile, "xl/worksheets/sheet2.xml"))
        val savedWbXml = String(readZipEntryBytes(xlsxFile, "xl/workbook.xml")!!, Charsets.UTF_8)
        assertTrue(savedWbXml.contains("fullCalcOnLoad=\"1\""))

        val reloaded = XlsxDocumentEngine.load(xlsxFile).getOrThrow()
        val s1 = reloaded.sheets[0]
        assertEquals("اسم الصنف الجديد", s1.cells[0 to 0]?.displayText)
        assertEquals("125.5", s1.cells[0 to 1]?.displayText)
        assertEquals("=B1*2", s1.cells[0 to 3]?.rawValue)
        assertEquals("2026-11-28", s1.cells[1 to 0]?.rawValue)
        assertEquals(XlsxCellType.BOOLEAN, s1.cells[1 to 1]?.type)
        assertEquals(listOf("E1:F1"), s1.mergedRanges)
        assertEquals("KEEP_SHEET_2", reloaded.sheets[1].cells[0 to 0]?.displayText)
    }

    @Test
    fun `xlsx engine forces read only on macro workbook and rejects corrupted archive`() = runBlocking<Unit> {
        val xlsm = File(tempDir, "macro.xlsm")
        XlsxDocumentEngine.createEmptyXlsx(tempDir, "macro.xlsm", "MacroSheet").getOrThrow()
        rewriteZipReplacingAndAdding(
            file = xlsm,
            replacements = emptyMap(),
            additions = mapOf("xl/vbaProject.bin" to byteArrayOf(1, 2, 3, 4)),
        )
        val loaded = XlsxDocumentEngine.load(xlsm).getOrThrow()
        assertFalse(loaded.isEditable)
        assertTrue(loaded.readOnlyReason?.contains("ماكرو") == true)

        val corrupt = File(tempDir, "corrupt.xlsx").apply { writeText("not a zip") }
        assertTrue(OoxmlSecurity.validateOoxmlPackageFile(corrupt, OoxmlKind.XLSX) is OoxmlValidationResult.Invalid)
        assertTrue(XlsxDocumentEngine.load(corrupt).isFailure)
    }

    @Test
    fun `xlsx shared formula follower keeps its cached display and cannot be overwritten as a number`() = runBlocking<Unit> {
        val workbook = XlsxDocumentEngine.createEmptyXlsx(tempDir, "shared-formulas.xlsx").getOrThrow()
        val sheetPath = "xl/worksheets/sheet1.xml"
        val sheetXml = """
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1"><f t="shared" si="0" ref="A1:A2">ROW()</f><v>1</v></c></row>
                <row r="2"><c r="A2"><f t="shared" si="0"/><v>2</v></c></row>
              </sheetData>
            </worksheet>
        """.trimIndent().toByteArray()
        rewriteZipReplacingAndAdding(workbook, mapOf(sheetPath to sheetXml), emptyMap())
        val original = workbook.readBytes()

        val loaded = XlsxDocumentEngine.load(workbook).getOrThrow()
        val follower = loaded.sheets.single().cells.getValue(1 to 0)
        assertFalse(loaded.isEditable)
        assertTrue(loaded.hasUnsupportedFormulas)
        assertEquals(XlsxCellType.FORMULA, follower.type)
        assertEquals("2", follower.displayText)
        assertEquals("", follower.rawValue)

        val replacement = XlsxDocumentEngine.interpretUserInput(1, 0, "2")
        val result = XlsxDocumentEngine.saveEdits(
            file = workbook,
            editedCellsBySheetPath = mapOf(sheetPath to mapOf((1 to 0) to replacement)),
            baseline = loaded.baseline,
        )
        assertTrue(result is DocumentSaveResult.Failure)
        assertArrayEquals(original, workbook.readBytes())
    }

    // =========================================================================
    // 4. Transactional Safe Saving & Fault-Injection Recovery Tests
    // =========================================================================

    @Test
    fun `transactional saver handles conflict saveAs collision space check validation fail and fault rollback`() = runBlocking<Unit> {
        val draftDir = File(tempDir, "drafts").apply { mkdirs() }
        val target = File(tempDir, "important.txt").apply { writeText("INITIAL_CONTENT") }
        val baseSaver = DocumentTransactionSaver(draftDir = draftDir)
        val baseline = baseSaver.captureBaseline(target)

        // 1. External conflict detection leaves file untouched
        target.writeText("MODIFIED_BY_OTHER_APP")
        target.setLastModified(baseline.lastModifiedMillis + 5000L)
        val conflictResult = baseSaver.saveExisting(
            targetFile = target,
            baseline = baseline,
            writePayload = { it.write("MY_NEW_TEXT".toByteArray()) },
        )
        assertTrue(conflictResult is DocumentSaveResult.ExternalConflict)
        assertEquals("MODIFIED_BY_OTHER_APP", target.readText())

        // Reset target and baseline
        target.writeText("STABLE_ORIGINAL")
        val stableBaseline = baseSaver.captureBaseline(target)

        // 2. Validator failure preserves original completely
        val validationFail = baseSaver.saveExisting(
            targetFile = target,
            baseline = stableBaseline,
            writePayload = { it.write("CORRUPT_PAYLOAD".toByteArray()) },
            validator = { Result.failure(IOException("Structural check failed")) },
        )
        assertTrue(validationFail is DocumentSaveResult.Failure)
        assertEquals("STABLE_ORIGINAL", target.readText())

        // 3. Low usable space aborts before modifying target
        val lowSpaceIo = object : FileIoAdapter by LocalFileIoAdapter() {
            override fun usableSpaceBytes(dir: File): Long = 128L
        }
        val lowSpaceSaver = DocumentTransactionSaver(io = lowSpaceIo, draftDir = draftDir)
        val lowSpaceRes = lowSpaceSaver.saveExisting(
            targetFile = target,
            baseline = stableBaseline,
            estimatedPayloadBytes = 8192L,
            writePayload = { it.write("SHOULD_NOT_WRITE".toByteArray()) },
        )
        assertTrue(lowSpaceRes is DocumentSaveResult.Failure)
        assertEquals("STABLE_ORIGINAL", target.readText())

        // 4. Crash simulation mid-commit preserves backup + app-private draft recovery
        val crashingSaver = DocumentTransactionSaver(
            draftDir = draftDir,
            onBeforeCommitReplace = { _, _, _ -> throw IOException("Simulated power loss during commit") },
        )
        val crashRes = crashingSaver.saveExisting(
            targetFile = target,
            baseline = stableBaseline,
            writePayload = { it.write("UNSAVED_DRAFT_PAYLOAD".toByteArray()) },
        )
        assertTrue(crashRes is DocumentSaveResult.Failure)
        val failure = crashRes as DocumentSaveResult.Failure
        assertTrue(failure.draftPreserved)
        assertEquals("STABLE_ORIGINAL", target.readText())
        // Simulate process restart with a fresh saver instance reading durable metadata on disk
        val restartedSaver = DocumentTransactionSaver(draftDir = draftDir)
        val recoveredDraft = restartedSaver.recoverLatestDraft(target)
        assertNotNull(recoveredDraft)
        assertEquals("UNSAVED_DRAFT_PAYLOAD", recoveredDraft!!.draftFile.readText())
        restartedSaver.clearDraft(target)

        // 5. Save As existing destination collision returns DestinationExists when overwrite=false
        val existingOther = File(tempDir, "existing_copy.txt").apply { writeText("DO_NOT_OVERWRITE") }
        val collision = baseSaver.saveAs(
            destinationFile = existingOther,
            overwrite = false,
            writePayload = { it.write("NEW_COPY".toByteArray()) },
        )
        assertTrue(collision is DocumentSaveResult.DestinationExists)
        assertEquals("DO_NOT_OVERWRITE", existingOther.readText())

        // Explicit overwrite succeeds and normalizes new baseline
        val overwriteOk = baseSaver.saveAs(
            destinationFile = existingOther,
            overwrite = true,
            writePayload = { it.write("NEW_COPY".toByteArray()) },
        )
        assertTrue(overwriteOk is DocumentSaveResult.Success)
        assertEquals("NEW_COPY", existingOther.readText())
    }

    // =========================================================================
    // 5. Viewer Routing & Compose Editor UI Tests
    // =========================================================================

    @Test
    fun `saver preserves destinations created or changed during staging`() = runBlocking<Unit> {
        val target = File(tempDir, "race.txt").apply { writeText("before") }
        val baseline = DocumentTransactionSaver().captureBaseline(target)
        val saver = DocumentTransactionSaver(onBeforeCommitReplace = { _, destination, _ ->
            destination.writeText("change")
            destination.setLastModified(baseline.lastModifiedMillis)
        })
        assertTrue(saver.saveExisting(target, baseline, writePayload = { it.write(65) }) is DocumentSaveResult.ExternalConflict)
        assertEquals("change", target.readText())

        val newcomer = File(tempDir, "new-race.txt")
        assertTrue(saver.saveAs(newcomer, writePayload = { it.write(65) }) is DocumentSaveResult.DestinationExists)
        assertEquals("change", newcomer.readText())
    }

    @Test
    fun `startup preserves incomplete saves and cleans only hash verified completed saves`() = runBlocking<Unit> {
        val drafts = File(tempDir, "startup-drafts")
        val target = File(tempDir, "startup.txt").apply { writeText("original") }
        val saver = DocumentTransactionSaver(draftDir = drafts, onBeforeCommitReplace = { _, _, _ ->
            throw IOException("Interrupted before publication")
        })
        val result = saver.saveExisting(target, saver.captureBaseline(target), writePayload = { it.write("edited".toByteArray()) })
        assertTrue(result is DocumentSaveResult.Failure)
        val backup = File((result as DocumentSaveResult.Failure).backupPreservedPath!!)
        val restarted = DocumentTransactionSaver(draftDir = drafts)
        assertEquals("edited", restarted.recoverCompletedSaves().single().draftFile.readText())
        assertEquals("original", target.readText())
        assertEquals("original", backup.readText())

        target.writeText("edited")
        assertTrue(restarted.recoverCompletedSaves().isEmpty())
        assertFalse(backup.exists())
        assertEquals("edited", target.readText())
    }

    @Test
    fun `viewer routing resolves docx xlsx xlsm csv tsv internally and keeps legacy office external`() {
        fun item(name: String, cat: FileCategory) = FileItem(
            name = name,
            path = "/tmp/$name",
            isDirectory = false,
            sizeBytes = 512L,
            lastModifiedMillis = 1000L,
            extension = name.substringAfterLast('.', ""),
            category = cat,
        )

        assertEquals(FileOpenTarget.TEXT, ViewerRouting.resolveFileOpenTarget(item("data.csv", FileCategory.XLS)))
        assertEquals(FileOpenTarget.TEXT, ViewerRouting.resolveFileOpenTarget(item("table.tsv", FileCategory.XLS)))
        assertEquals(FileOpenTarget.DOCX, ViewerRouting.resolveFileOpenTarget(item("memo.docx", FileCategory.DOC)))
        assertEquals(FileOpenTarget.XLSX, ViewerRouting.resolveFileOpenTarget(item("sheet.xlsx", FileCategory.XLS)))
        assertEquals(FileOpenTarget.XLSX, ViewerRouting.resolveFileOpenTarget(item("macro.xlsm", FileCategory.XLS)))

        // Legacy binary formats must remain external (no false internal claims)
        assertEquals(FileOpenTarget.EXTERNAL, ViewerRouting.resolveFileOpenTarget(item("legacy.doc", FileCategory.DOC)))
        assertEquals(FileOpenTarget.EXTERNAL, ViewerRouting.resolveFileOpenTarget(item("legacy.xls", FileCategory.XLS)))
        assertEquals(FileOpenTarget.EXTERNAL, ViewerRouting.resolveFileOpenTarget(item("legacy.xlsb", FileCategory.XLS)))
        assertEquals(FileOpenTarget.PDF, ViewerRouting.resolveFileOpenTarget(item("manual.pdf", FileCategory.PDF)))
    }

    @Test
    fun `text viewer toggles into edit mode marks unsaved changes and guards navigation`() {
        val txtFile = File(tempDir, "note.txt").apply { writeText("Initial note") }

        composeRule.setContent {
            SmartFileMasterTheme {
                TextViewerScreen(filePath = txtFile.absolutePath, onBack = {})
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("doc_edit_toggle_button").fetchSemanticsNodes().isNotEmpty()
        }
        // Default read-only: toggle button is visible, editor input not mounted yet
        composeRule.onNodeWithTag("doc_edit_toggle_button").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("text_editor_field").fetchSemanticsNodes().isEmpty())

        // Enter Edit Mode
        composeRule.onNodeWithTag("doc_edit_toggle_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("text_editor_field").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("text_editor_field").assertIsDisplayed()

        // Type text -> unsaved badge appears
        composeRule.onNodeWithTag("text_editor_field").performTextInput(" updated")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("doc_unsaved_badge").assertIsDisplayed()

        // Pressing Back triggers unsaved changes dialog
        composeRule.onNodeWithTag("text_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("unsaved_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("unsaved_discard_button").assertIsDisplayed()
        composeRule.onNodeWithTag("unsaved_continue_button").assertIsDisplayed()
    }

    @Test
    fun `docx editor opens cleanly and supports initialEditMode`() = runBlocking<Unit> {
        val docxFile = File(tempDir, "new_doc.docx")
        DocxDocumentEngine.createEmptyDocx(tempDir, "new_doc.docx", "Hello Word").getOrThrow()

        composeRule.setContent {
            SmartFileMasterTheme {
                DocxEditorScreen(
                    filePath = docxFile.absolutePath,
                    initialEditMode = true,
                    onBack = {},
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("doc_save_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("doc_edit_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("doc_save_button").assertIsDisplayed()
    }

    @Test
    fun `xlsx editor toggles into edit mode cleanly`() = runBlocking<Unit> {
        val xlsxFile = File(tempDir, "calc.xlsx")
        XlsxDocumentEngine.createEmptyXlsx(tempDir, "calc.xlsx", "Budget").getOrThrow()
        val workbookPath = "xl/workbook.xml"
        val relationshipsPath = "xl/_rels/workbook.xml.rels"
        val secondSheet = """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Second sheet</t></is></c></row></sheetData></worksheet>"""
        rewriteZipReplacingAndAdding(xlsxFile, mapOf(
            workbookPath to readZipEntryBytes(xlsxFile, workbookPath)!!.decodeToString().replace(
                "</sheets>", """<sheet name="Second" sheetId="2" r:id="rId99"/></sheets>""",
            ).encodeToByteArray(),
            relationshipsPath to readZipEntryBytes(xlsxFile, relationshipsPath)!!.decodeToString().replace(
                "</Relationships>",
                """<Relationship Id="rId99" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/></Relationships>""",
            ).encodeToByteArray(),
        ), mapOf("xl/worksheets/sheet2.xml" to secondSheet.encodeToByteArray()))

        composeRule.setContent {
            SmartFileMasterTheme {
                XlsxEditorScreen(
                    filePath = xlsxFile.absolutePath,
                    initialEditMode = false,
                    onBack = {},
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("doc_edit_toggle_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("doc_edit_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("doc_edit_toggle_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("doc_save_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("doc_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("xlsx_cell_input").assertIsDisplayed()
        composeRule.onNodeWithTag("xlsx_cell_apply_button").assertIsDisplayed()
        composeRule.onNodeWithTag("xlsx_sheet_tab_1").performClick()
        composeRule.onNodeWithTag("xlsx_cell_input").assertTextEquals("Second sheet")
        composeRule.onNodeWithTag("xlsx_sheet_tab_0").performClick()
        composeRule.onNodeWithTag("xlsx_cell_input").assertTextEquals("")
        composeRule.onNodeWithTag("xlsx_cell_input").performTextInput("12")
        composeRule.onNodeWithTag("doc_save_button").assertIsEnabled()
        composeRule.onNodeWithTag("xlsx_undo_button").performClick()
        composeRule.onNodeWithTag("xlsx_cell_input").assertTextEquals("")
        composeRule.onNodeWithTag("xlsx_redo_button").performClick()
        composeRule.onNodeWithTag("xlsx_cell_input").assertTextEquals("12")
    }

    @Test
    fun `new document dialog supports all document formats and updates extension`() {
        var chosenKind: NewDocumentKind? = null
        var chosenName: String? = null
        var dismissed = false

        composeRule.setContent {
            SmartFileMasterTheme {
                androidx.compose.material3.Surface {
                    NewDocumentDialogContent(
                        validator = { _, name -> if (name.isBlank()) "invalid" else null },
                        onDismiss = { dismissed = true },
                        onConfirm = { k, n ->
                            chosenKind = k
                            chosenName = n
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("new_doc_type_txt").assertIsDisplayed()
        composeRule.onNodeWithTag("new_doc_type_docx").assertIsDisplayed()
        composeRule.onNodeWithTag("new_doc_type_xlsx").assertIsDisplayed()
        composeRule.onNodeWithTag("new_doc_type_docx").performClick()
        composeRule.onNodeWithTag("new_document_name_field").assertTextContains("document.docx")
        composeRule.onNodeWithTag("new_doc_type_csv").performClick()
        composeRule.onNodeWithTag("new_document_name_field").assertTextContains("table.csv")
        composeRule.onNodeWithTag("new_document_confirm_button").performClick()
        composeRule.waitForIdle()

        assertEquals(NewDocumentKind.CSV, chosenKind)
        assertEquals("table.csv", chosenName)
        assertTrue(dismissed)
    }

    // =========================================================================
    // Test ZIP Helpers
    // =========================================================================

    private fun readZipEntryBytes(zipFile: File, entryName: String): ByteArray? {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry(entryName) ?: return null
            return zip.getInputStream(entry).use { it.readBytes() }
        }
    }

    private fun rewriteZipReplacingAndAdding(
        file: File,
        replacements: Map<String, ByteArray>,
        additions: Map<String, ByteArray>,
    ) {
        val existingEntries = LinkedHashMap<String, ByteArray>()
        ZipFile(file).use { zip ->
            val en = zip.entries()
            while (en.hasMoreElements()) {
                val entry = en.nextElement()
                if (!entry.isDirectory) {
                    existingEntries[entry.name] = replacements[entry.name] ?: zip.getInputStream(entry).use { it.readBytes() }
                }
            }
        }
        additions.forEach { (k, v) -> existingEntries[k] = v }
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            existingEntries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        file.writeBytes(baos.toByteArray())
    }
}
