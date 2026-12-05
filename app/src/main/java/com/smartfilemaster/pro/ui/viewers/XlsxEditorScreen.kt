package com.smartfilemaster.pro.ui.viewers

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.docs.DocumentSaveResult
import com.smartfilemaster.pro.docs.DocumentTransactionSaver
import com.smartfilemaster.pro.docs.XlsxCell
import com.smartfilemaster.pro.docs.XlsxCellType
import com.smartfilemaster.pro.docs.XlsxDocumentEngine
import com.smartfilemaster.pro.docs.XlsxWorkbookModel
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class XlsxLeaveAction {
    CLOSE,
    EXIT_EDIT,
}

@Composable
fun XlsxEditorScreen(
    filePath: String,
    initialEditMode: Boolean = false,
    onFileSaved: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val saver = remember(context) {
        DocumentTransactionSaver(draftDir = File(context.filesDir, "sfm_doc_drafts"), messageContext = context)
    }

    var currentFilePath by remember(filePath) { mutableStateOf(filePath) }
    val file = remember(currentFilePath) { File(currentFilePath) }
    var reloadNonce by remember(currentFilePath) { mutableIntStateOf(0) }

    var workbook by remember(currentFilePath) { mutableStateOf<XlsxWorkbookModel?>(null) }
    var loadError by remember(currentFilePath) { mutableStateOf<String?>(null) }
    var isLoading by remember(currentFilePath) { mutableStateOf(true) }

    var selectedSheetIndex by remember(currentFilePath) { mutableIntStateOf(0) }
    var selectedCoord by remember(currentFilePath) { mutableStateOf(0 to 0) }
    var isEditMode by remember(filePath) { mutableStateOf(false) }
    var editedCellsBySheetPath by remember(currentFilePath) {
        mutableStateOf<Map<String, Map<Pair<Int, Int>, XlsxCell>>>(emptyMap())
    }
    var cellDraftText by remember(currentFilePath) { mutableStateOf("") }
    val history = remember(currentFilePath) { EditHistoryStack<Map<String, Map<Pair<Int, Int>, XlsxCell>>>() }
    var isSaving by remember { mutableStateOf(false) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var pendingLeave by remember { mutableStateOf<XlsxLeaveAction?>(null) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var overwriteCandidate by remember { mutableStateOf<File?>(null) }
    var externalConflict by remember { mutableStateOf<DocumentSaveResult.ExternalConflict?>(null) }

    LaunchedEffect(currentFilePath, reloadNonce) {
        isLoading = true
        loadError = null
        val res = withContext(Dispatchers.IO) { XlsxDocumentEngine.load(file, saver) }
        res.onSuccess { wb ->
            workbook = wb
            selectedSheetIndex = selectedSheetIndex.coerceIn(0, (wb.sheets.size - 1).coerceAtLeast(0))
            editedCellsBySheetPath = emptyMap()
            history.clear()
            val firstCell = wb.sheets.getOrNull(selectedSheetIndex)?.cells?.get(selectedCoord)
            cellDraftText = firstCell?.formula ?: firstCell?.rawValue ?: ""
            if (initialEditMode && wb.isEditable && reloadNonce == 0) {
                isEditMode = true
            }
        }.onFailure { err ->
            loadError = err.message ?: context.getString(R.string.ui_excel_open_error)
        }
        isLoading = false
    }

    val activeSheet = workbook?.sheets?.getOrNull(selectedSheetIndex)
    val sheetEdits = activeSheet?.let { editedCellsBySheetPath[it.entryPath].orEmpty() }.orEmpty()

    fun currentCellAt(row: Int, col: Int): XlsxCell? {
        return sheetEdits[row to col] ?: activeSheet?.cells?.get(row to col)
    }

    val selectedCell = currentCellAt(selectedCoord.first, selectedCoord.second)
    val hasCellDraft = isEditMode && activeSheet != null &&
        cellDraftText != (selectedCell?.formula ?: selectedCell?.rawValue.orEmpty())
    val isDirty = isEditMode && (hasCellDraft || editedCellsBySheetPath.values.any { it.isNotEmpty() })

    fun selectCell(coord: Pair<Int, Int>) {
        selectedCoord = coord
        // A sheet change and its first-cell selection happen in the same callback.
        val sheet = workbook?.sheets?.getOrNull(selectedSheetIndex)
        val cell = sheet?.let { editedCellsBySheetPath[it.entryPath]?.get(coord) ?: it.cells[coord] }
        cellDraftText = cell?.formula ?: cell?.rawValue ?: ""
    }

    fun applyCellEdit(coord: Pair<Int, Int>, rawInput: String) {
        val sheet = activeSheet ?: return
        val newCell = parseUserInputToCell(coord.first, coord.second, rawInput)
        history.pushSnapshot(editedCellsBySheetPath)
        val currentMap = editedCellsBySheetPath[sheet.entryPath].orEmpty().toMutableMap()
        currentMap[coord] = newCell
        editedCellsBySheetPath = editedCellsBySheetPath.toMutableMap().apply {
            put(sheet.entryPath, currentMap)
        }
        cellDraftText = newCell.formula ?: newCell.rawValue
    }

    fun applyPendingCell() {
        if (hasCellDraft) applyCellEdit(selectedCoord, cellDraftText)
    }

    fun requestLeave(action: XlsxLeaveAction) {
        if (isDirty) {
            pendingLeave = action
        } else {
            when (action) {
                XlsxLeaveAction.CLOSE -> onBack()
                XlsxLeaveAction.EXIT_EDIT -> isEditMode = false
            }
        }
    }

    fun performSave(allowConflictOverride: Boolean = false, afterSuccess: (() -> Unit)? = null) {
        val wb = workbook ?: return
        if (isSaving) return
        applyPendingCell()
        isSaving = true
        scope.launch {
            val res = XlsxDocumentEngine.saveEdits(
                file = file,
                editedCellsBySheetPath = editedCellsBySheetPath,
                baseline = wb.baseline,
                allowExternalConflictOverride = allowConflictOverride,
                saver = saver,
            )
            isSaving = false
            when (res) {
                is DocumentSaveResult.Success -> {
                    editedCellsBySheetPath = emptyMap()
                    reloadNonce++
                    onFileSaved(res.savedFile.absolutePath)
                    snackbarHostState.showSnackbar(context.getString(R.string.doc_saved_toast))
                    afterSuccess?.invoke()
                }
                is DocumentSaveResult.ExternalConflict -> externalConflict = res
                is DocumentSaveResult.DestinationExists -> Unit
                is DocumentSaveResult.Failure -> snackbarHostState.showSnackbar(res.reason)
            }
        }
    }

    fun performSaveAs(dest: File, overwrite: Boolean = false) {
        if (isSaving) return
        applyPendingCell()
        isSaving = true
        scope.launch {
            val res = XlsxDocumentEngine.saveAs(
                originalFile = file,
                destinationFile = dest,
                editedCellsBySheetPath = editedCellsBySheetPath,
                overwrite = overwrite,
                saver = saver,
            )
            isSaving = false
            when (res) {
                is DocumentSaveResult.Success -> {
                    showSaveAsDialog = false
                    overwriteCandidate = null
                    currentFilePath = res.savedFile.absolutePath
                    editedCellsBySheetPath = emptyMap()
                    reloadNonce++
                    onFileSaved(res.savedFile.absolutePath)
                    snackbarHostState.showSnackbar(context.getString(R.string.doc_saved_toast))
                }
                is DocumentSaveResult.DestinationExists -> overwriteCandidate = res.destinationFile
                is DocumentSaveResult.Failure -> snackbarHostState.showSnackbar(res.reason)
                is DocumentSaveResult.ExternalConflict -> Unit
            }
        }
    }

    BackHandler { requestLeave(XlsxLeaveAction.CLOSE) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = appColors.background,
        topBar = {
            Column {
                Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(58.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { requestLeave(XlsxLeaveAction.CLOSE) }, modifier = Modifier.testTag("xlsx_back_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (isDirty) "${file.name} *" else file.name,
                                    fontFamily = RobotoFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(textDirection = TextDirection.Content),
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (isDirty) UnsavedChangesBadge()
                            }
                            val wb = workbook
                            val modeLabel = if (isEditMode) stringResource(R.string.doc_mode_editing) else stringResource(R.string.doc_mode_read_only)
                            Text(
                                text = stringResource(R.string.ui_xlsx_sheet_count, modeLabel, wb?.sheets?.size ?: 0),
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                            )
                        }
                        if (workbook?.isEditable == true) {
                            DocumentEditToggleButton(
                                isEditing = isEditMode,
                                enabled = !isLoading,
                                onToggle = {
                                    if (isEditMode) requestLeave(XlsxLeaveAction.EXIT_EDIT) else isEditMode = true
                                },
                            )
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                if (workbook != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.doc_action_save_as), fontFamily = NotoSansArabicFontFamily) },
                                        onClick = { showMoreMenu = false; showSaveAsDialog = true },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                    onClick = { showMoreMenu = false; FileFormatters.shareFiles(context, listOf(file)) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        if (!FileFormatters.openFileExternally(context, file)) {
                                            Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (isEditMode) {
                    Surface(color = appColors.listSurface, contentColor = appColors.textPrimary) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { performSave() },
                                enabled = isDirty && !isSaving,
                                modifier = Modifier.testTag("doc_save_button"),
                            ) {
                                Icon(Icons.Rounded.Save, stringResource(R.string.action_save), tint = if (isDirty) appColors.activeAccent else appColors.textSecondary)
                            }
                            IconButton(
                                onClick = { showSaveAsDialog = true },
                                enabled = !isSaving,
                                modifier = Modifier.testTag("doc_save_as_button"),
                            ) {
                                Icon(Icons.Rounded.SaveAs, stringResource(R.string.doc_action_save_as))
                            }
                            IconButton(
                                onClick = {
                                    applyPendingCell()
                                    history.undo(editedCellsBySheetPath)?.let {
                                        editedCellsBySheetPath = it
                                        selectCell(selectedCoord)
                                    }
                                },
                                enabled = (hasCellDraft || history.canUndo) && !isSaving,
                                modifier = Modifier.testTag("xlsx_undo_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.doc_action_undo))
                            }
                            IconButton(
                                onClick = {
                                    history.redo(editedCellsBySheetPath)?.let {
                                        editedCellsBySheetPath = it
                                        selectCell(selectedCoord)
                                    }
                                },
                                enabled = !hasCellDraft && history.canRedo && !isSaving,
                                modifier = Modifier.testTag("xlsx_redo_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.doc_action_redo))
                            }
                            IconButton(
                                onClick = {
                                    val cell = currentCellAt(selectedCoord.first, selectedCoord.second)
                                    val txt = cell?.formula ?: cell?.displayText ?: ""
                                    clipboardManager.setText(AnnotatedString(txt))
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.doc_action_copy))
                            }
                            IconButton(
                                onClick = {
                                    val clip = clipboardManager.getText()?.text ?: return@IconButton
                                    applyCellEdit(selectedCoord, clip)
                                },
                            ) {
                                Icon(Icons.Rounded.ContentPaste, stringResource(R.string.doc_action_paste))
                            }
                            IconButton(onClick = { applyCellEdit(selectedCoord, "") }) {
                                Icon(Icons.AutoMirrored.Rounded.Backspace, stringResource(R.string.ui_clear_cell))
                            }
                            TextButton(
                                onClick = { requestLeave(XlsxLeaveAction.EXIT_EDIT) },
                                modifier = Modifier.testTag("doc_exit_edit_button"),
                            ) {
                                Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.doc_action_exit_edit), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .background(appColors.listSurface),
        ) {
            val wb = workbook
            if (wb?.hasUnsupportedFormulas == true) {
                ReadOnlyNoticeBanner(reason = stringResource(R.string.ui_xlsx_grouped_formulas_read_only))
            } else if (wb != null && !wb.isEditable && wb.readOnlyReason != null) {
                ReadOnlyNoticeBanner(reason = wb.readOnlyReason)
            }
            if (wb != null && wb.warnings.isNotEmpty()) {
                Text(
                    text = wb.warnings.joinToString(" • "),
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 11.5.sp,
                    color = appColors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.background)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }

            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = appColors.activeAccent)
                    }
                }
                loadError != null -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(loadError!!, fontFamily = NotoSansArabicFontFamily, color = appColors.textPrimary)
                            TextButton(onClick = { FileFormatters.openFileExternally(context, file) }) {
                                Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                            }
                        }
                    }
                }
                activeSheet != null -> {
                    // Sheet selector row
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(appColors.background)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(wb?.sheets.orEmpty()) { idx, sheet ->
                            FilterChip(
                                selected = idx == selectedSheetIndex,
                                onClick = {
                                    applyPendingCell()
                                    selectedSheetIndex = idx
                                    selectCell(0 to 0)
                                },
                                label = { Text(sheet.name, fontFamily = RobotoFontFamily, fontSize = 12.sp) },
                                modifier = Modifier.testTag("xlsx_sheet_tab_$idx"),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

                    // Formula / Cell Inspector + Inline Editor Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(appColors.listSurface)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            color = appColors.selectionBg,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = XlsxDocumentEngine.cellRef(selectedCoord.first, selectedCoord.second),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                color = appColors.activeAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (isEditMode) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(appColors.background)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                BasicTextField(
                                    value = cellDraftText,
                                    onValueChange = { cellDraftText = it },
                                    readOnly = isSaving,
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = RobotoFontFamily,
                                        fontSize = 13.5.sp,
                                        color = appColors.textPrimary,
                                        textDirection = TextDirection.Content,
                                    ),
                                    cursorBrush = SolidColor(appColors.activeAccent),
                                    modifier = Modifier.fillMaxWidth().testTag("xlsx_cell_input"),
                                )
                            }
                            IconButton(
                                onClick = { applyCellEdit(selectedCoord, cellDraftText) },
                                modifier = Modifier.testTag("xlsx_cell_apply_button"),
                            ) {
                                Icon(Icons.Rounded.Check, stringResource(R.string.ui_apply_to_cell), tint = appColors.activeAccent)
                            }
                        } else {
                            val badge = selectedCell?.formula?.let { "fx: $it  →  " }.orEmpty()
                            Text(
                                text = "$badge${selectedCell?.displayText ?: ""}".ifEmpty { stringResource(R.string.ui_empty_cell) },
                                fontFamily = RobotoFontFamily,
                                fontSize = 13.sp,
                                color = appColors.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

                    // 2D Spreadsheet Grid
                    val hScroll = rememberScrollState()
                    val visibleCols = activeSheet.colCount.coerceAtLeast(8)
                    val visibleRows = activeSheet.rowCount.coerceAtLeast(20)
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(hScroll)
                            .testTag("xlsx_grid"),
                    ) {
                        item {
                            Row(modifier = Modifier.background(appColors.background)) {
                                Box(
                                    modifier = Modifier
                                        .width(46.dp)
                                        .height(34.dp)
                                        .border(0.5.dp, appColors.divider),
                                )
                                for (c in 0 until visibleCols) {
                                    Box(
                                        modifier = Modifier
                                            .width(116.dp)
                                            .height(34.dp)
                                            .border(0.5.dp, appColors.divider),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = XlsxDocumentEngine.columnLabel(c),
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = appColors.textSecondary,
                                        )
                                    }
                                }
                            }
                        }
                        items(visibleRows) { r ->
                            Row {
                                Box(
                                    modifier = Modifier
                                        .width(46.dp)
                                        .height(40.dp)
                                        .background(appColors.background)
                                        .border(0.5.dp, appColors.divider),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = (r + 1).toString(),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        color = appColors.textSecondary,
                                    )
                                }
                                for (c in 0 until visibleCols) {
                                    val cell = currentCellAt(r, c)
                                    val isSelected = selectedCoord == (r to c)
                                    Box(
                                        modifier = Modifier
                                            .width(116.dp)
                                            .height(40.dp)
                                            .background(
                                                when {
                                                    isSelected -> appColors.selectionBg
                                                    cell?.type == XlsxCellType.FORMULA -> appColors.activeAccent.copy(alpha = 0.06f)
                                                    else -> appColors.listSurface
                                                },
                                            )
                                            .border(
                                                width = if (isSelected) 1.5.dp else 0.5.dp,
                                                color = if (isSelected) appColors.activeAccent else appColors.divider,
                                            )
                                            .clickable {
                                                applyPendingCell()
                                                selectCell(r to c)
                                            }
                                            .padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(
                                            text = cell?.displayText.orEmpty(),
                                            fontFamily = RobotoFontFamily,
                                            fontWeight = if (r == 0 || cell?.isHeaderStyled == true) FontWeight.SemiBold else FontWeight.Normal,
                                            fontSize = 12.5.sp,
                                            color = appColors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = TextStyle(textDirection = TextDirection.Content),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingLeave?.let { action ->
        UnsavedChangesDialog(
            onSave = {
                pendingLeave = null
                performSave {
                    when (action) {
                        XlsxLeaveAction.CLOSE -> onBack()
                        XlsxLeaveAction.EXIT_EDIT -> isEditMode = false
                    }
                }
            },
            onDiscard = {
                pendingLeave = null
                editedCellsBySheetPath = emptyMap()
                history.clear()
                selectCell(selectedCoord)
                when (action) {
                    XlsxLeaveAction.CLOSE -> onBack()
                    XlsxLeaveAction.EXIT_EDIT -> isEditMode = false
                }
            },
            onContinue = { pendingLeave = null },
        )
    }

    if (showSaveAsDialog) {
        DocumentSaveAsDialog(
            directory = file.parentFile ?: context.filesDir,
            suggestedFileName = "${file.nameWithoutExtension}_copy.xlsx",
            onDismiss = { showSaveAsDialog = false },
            onConfirmSaveAs = { dest -> performSaveAs(dest, overwrite = false) },
        )
    }

    overwriteCandidate?.let { dest ->
        DocumentOverwriteConfirmDialog(
            destinationName = dest.name,
            onConfirmOverwrite = { performSaveAs(dest, overwrite = true) },
            onDismiss = { overwriteCandidate = null },
        )
    }

    externalConflict?.let { conflict ->
        DocumentExternalConflictDialog(
            deletedExternally = conflict.deletedExternally,
            onSaveAs = { externalConflict = null; showSaveAsDialog = true },
            onReloadOriginal = {
                externalConflict = null
                isEditMode = false
                reloadNonce++
            },
            onExplicitReplace = {
                externalConflict = null
                performSave(allowConflictOverride = true)
            },
            onCancel = { externalConflict = null },
        )
    }
}

private fun parseUserInputToCell(row: Int, col: Int, rawInput: String): XlsxCell =
    XlsxDocumentEngine.interpretUserInput(row, col, rawInput)

