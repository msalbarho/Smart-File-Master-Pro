package com.smartfilemaster.pro.ui.viewers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.docs.DocxAlignment
import com.smartfilemaster.pro.docs.DocxBlock
import com.smartfilemaster.pro.docs.DocxDocumentEngine
import com.smartfilemaster.pro.docs.DocxDocumentModel
import com.smartfilemaster.pro.docs.DocxParagraphStyle
import com.smartfilemaster.pro.docs.DocxRun
import com.smartfilemaster.pro.docs.DocumentSaveResult
import com.smartfilemaster.pro.docs.DocumentTransactionSaver
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class DocxLeaveAction {
    CLOSE,
    EXIT_EDIT,
}

private val DOCX_COLOR_PALETTE = listOf(
    null to R.string.ui_automatic,
    "1E293B" to R.string.ui_color_navy,
    "1D4ED8" to R.string.ui_color_blue,
    "B91C1C" to R.string.ui_color_red,
    "15803D" to R.string.ui_color_green,
    "B45309" to R.string.ui_color_gold,
)

@Composable
fun DocxEditorScreen(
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

    var model by remember(currentFilePath) { mutableStateOf<DocxDocumentModel?>(null) }
    var loadError by remember(currentFilePath) { mutableStateOf<String?>(null) }
    var isLoading by remember(currentFilePath) { mutableStateOf(true) }

    var blocks by remember(currentFilePath) { mutableStateOf<List<DocxBlock>>(emptyList()) }
    var savedSignature by remember(currentFilePath) { mutableStateOf<List<DocxBlock>>(emptyList()) }
    var isEditMode by remember(filePath) { mutableStateOf(false) }
    var selectedBlockId by remember(currentFilePath) { mutableStateOf<String?>(null) }
    var activeSelection by remember { mutableStateOf(TextRange(0)) }
    val history = remember(currentFilePath) { EditHistoryStack<List<DocxBlock>>() }
    var isSaving by remember { mutableStateOf(false) }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showColorMenu by remember { mutableStateOf(false) }
    var showStyleMenu by remember { mutableStateOf(false) }
    var pendingLeave by remember { mutableStateOf<DocxLeaveAction?>(null) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var compatibleCleanCopyMode by remember { mutableStateOf(false) }
    var overwriteCandidate by remember { mutableStateOf<File?>(null) }
    var externalConflict by remember { mutableStateOf<DocumentSaveResult.ExternalConflict?>(null) }

    val isDirty = isEditMode && blocks != savedSignature

    LaunchedEffect(currentFilePath, reloadNonce) {
        isLoading = true
        loadError = null
        val result = withContext(Dispatchers.IO) { DocxDocumentEngine.load(file, saver) }
        result.onSuccess { loaded ->
            model = loaded
            blocks = loaded.blocks
            savedSignature = loaded.blocks
            history.clear()
            selectedBlockId = loaded.blocks.firstOrNull { it is DocxBlock.Paragraph }?.id
            if (initialEditMode && loaded.isEditable && reloadNonce == 0) {
                isEditMode = true
            }
        }.onFailure { err ->
            loadError = err.message ?: context.getString(R.string.ui_word_open_error)
        }
        isLoading = false
    }

    fun updateBlocks(next: List<DocxBlock>, recordHistory: Boolean = true) {
        if (next == blocks) return
        if (recordHistory) history.pushSnapshot(blocks)
        blocks = next
    }

    fun requestLeave(action: DocxLeaveAction) {
        if (isDirty) {
            pendingLeave = action
        } else {
            when (action) {
                DocxLeaveAction.CLOSE -> onBack()
                DocxLeaveAction.EXIT_EDIT -> isEditMode = false
            }
        }
    }

    fun performSave(allowConflictOverride: Boolean = false, afterSuccess: (() -> Unit)? = null) {
        val loaded = model ?: return
        scope.launch {
            isSaving = true
            val res = DocxDocumentEngine.saveExisting(
                file = file,
                blocks = blocks,
                baseline = loaded.baseline,
                allowExternalConflictOverride = allowConflictOverride,
                saver = saver,
            )
            isSaving = false
            when (res) {
                is DocumentSaveResult.Success -> {
                    model = loaded.copy(baseline = res.newBaseline)
                    savedSignature = blocks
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
        scope.launch {
            isSaving = true
            val res = DocxDocumentEngine.saveAs(
                originalFile = file,
                destinationFile = dest,
                blocks = blocks,
                overwrite = overwrite,
                compatibleCleanCopy = compatibleCleanCopyMode,
                saver = saver,
            )
            isSaving = false
            when (res) {
                is DocumentSaveResult.Success -> {
                    showSaveAsDialog = false
                    overwriteCandidate = null
                    compatibleCleanCopyMode = false
                    currentFilePath = res.savedFile.absolutePath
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

    val selectedParagraph = blocks.filterIsInstance<DocxBlock.Paragraph>().find { it.id == selectedBlockId }

    fun mutateSelectedParagraph(transform: (DocxBlock.Paragraph) -> DocxBlock.Paragraph) {
        val target = selectedParagraph ?: return
        updateBlocks(blocks.map { if (it.id == target.id && it is DocxBlock.Paragraph) transform(it) else it })
    }

    BackHandler { requestLeave(DocxLeaveAction.CLOSE) }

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
                        IconButton(
                            onClick = { requestLeave(DocxLeaveAction.CLOSE) },
                            modifier = Modifier.testTag("docx_back_button"),
                        ) {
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
                            val modeLabel = if (isEditMode) stringResource(R.string.doc_mode_editing) else stringResource(R.string.doc_mode_read_only)
                            Text(
                                text = "$modeLabel • DOCX • ${FileFormatters.formatSize(model?.packageByteSize ?: file.length())}",
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (model?.isEditable == true) {
                            DocumentEditToggleButton(
                                isEditing = isEditMode,
                                enabled = !isLoading,
                                onToggle = {
                                    if (isEditMode) requestLeave(DocxLeaveAction.EXIT_EDIT) else isEditMode = true
                                },
                            )
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.testTag("docx_more_button")) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                if (model != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.doc_action_save_as), fontFamily = NotoSansArabicFontFamily) },
                                        onClick = { showMoreMenu = false; compatibleCleanCopyMode = false; showSaveAsDialog = true },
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
                                onClick = { compatibleCleanCopyMode = false; showSaveAsDialog = true },
                                enabled = !isSaving,
                                modifier = Modifier.testTag("doc_save_as_button"),
                            ) {
                                Icon(Icons.Rounded.SaveAs, stringResource(R.string.doc_action_save_as))
                            }
                            IconButton(
                                onClick = { history.undo(blocks)?.let { blocks = it } },
                                enabled = history.canUndo && !isSaving,
                                modifier = Modifier.testTag("docx_undo_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.doc_action_undo))
                            }
                            IconButton(
                                onClick = { history.redo(blocks)?.let { blocks = it } },
                                enabled = history.canRedo && !isSaving,
                                modifier = Modifier.testTag("docx_redo_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.doc_action_redo))
                            }
                            val firstRun = selectedParagraph?.runs?.firstOrNull()
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        val nextBold = !(p.runs.all { it.bold })
                                        p.copy(runs = p.runs.map { it.copy(bold = nextBold) })
                                    }
                                },
                                enabled = selectedParagraph != null,
                                modifier = Modifier.testTag("docx_bold_button"),
                            ) {
                                Icon(Icons.Rounded.FormatBold, stringResource(R.string.ui_bold), tint = if (firstRun?.bold == true) appColors.activeAccent else appColors.textPrimary)
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        val nextItalic = !(p.runs.all { it.italic })
                                        p.copy(runs = p.runs.map { it.copy(italic = nextItalic) })
                                    }
                                },
                                enabled = selectedParagraph != null,
                                modifier = Modifier.testTag("docx_italic_button"),
                            ) {
                                Icon(Icons.Rounded.FormatItalic, stringResource(R.string.ui_italic), tint = if (firstRun?.italic == true) appColors.activeAccent else appColors.textPrimary)
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        val nextUnderline = !(p.runs.all { it.underline })
                                        p.copy(runs = p.runs.map { it.copy(underline = nextUnderline) })
                                    }
                                },
                                enabled = selectedParagraph != null,
                                modifier = Modifier.testTag("docx_underline_button"),
                            ) {
                                Icon(Icons.Rounded.FormatUnderlined, stringResource(R.string.ui_underline), tint = if (firstRun?.underline == true) appColors.activeAccent else appColors.textPrimary)
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        p.copy(runs = p.runs.map { it.copy(fontSizeSp = ((it.fontSizeSp ?: 14f) - 1f).coerceAtLeast(10f)) })
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.TextDecrease, stringResource(R.string.ui_smaller_text))
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        p.copy(runs = p.runs.map { it.copy(fontSizeSp = ((it.fontSizeSp ?: 14f) + 1f).coerceAtMost(32f)) })
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.TextIncrease, stringResource(R.string.ui_larger_text))
                            }
                            Box {
                                IconButton(onClick = { showColorMenu = true }, enabled = selectedParagraph != null) {
                                    Icon(Icons.Rounded.FormatColorText, stringResource(R.string.ui_text_color))
                                }
                                DropdownMenu(expanded = showColorMenu, onDismissRequest = { showColorMenu = false }) {
                                    DOCX_COLOR_PALETTE.forEach { (hex, label) ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(label), fontFamily = NotoSansArabicFontFamily) },
                                            onClick = {
                                                showColorMenu = false
                                                mutateSelectedParagraph { p -> p.copy(runs = p.runs.map { it.copy(colorHex = hex) }) }
                                            },
                                        )
                                    }
                                }
                            }
                            Box {
                                TextButton(onClick = { showStyleMenu = true }, enabled = selectedParagraph != null) {
                                    Text(selectedParagraph?.style?.let { paragraphStyleLabel(it) } ?: stringResource(R.string.ui_style), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                                }
                                DropdownMenu(expanded = showStyleMenu, onDismissRequest = { showStyleMenu = false }) {
                                    DocxParagraphStyle.entries.forEach { style ->
                                        DropdownMenuItem(
                                            text = { Text(paragraphStyleLabel(style), fontFamily = NotoSansArabicFontFamily) },
                                            onClick = {
                                                showStyleMenu = false
                                                mutateSelectedParagraph { it.copy(style = style) }
                                            },
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        p.copy(style = if (p.style == DocxParagraphStyle.BULLET_LIST) DocxParagraphStyle.NORMAL else DocxParagraphStyle.BULLET_LIST)
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.ui_bulleted_list))
                            }
                            IconButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        p.copy(style = if (p.style == DocxParagraphStyle.NUMBERED_LIST) DocxParagraphStyle.NORMAL else DocxParagraphStyle.NUMBERED_LIST)
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.FormatListNumbered, stringResource(R.string.ui_numbered_list))
                            }
                            IconButton(onClick = { mutateSelectedParagraph { it.copy(alignment = DocxAlignment.RIGHT) } }, enabled = selectedParagraph != null) {
                                Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, stringResource(R.string.ui_align_right))
                            }
                            IconButton(onClick = { mutateSelectedParagraph { it.copy(alignment = DocxAlignment.CENTER) } }, enabled = selectedParagraph != null) {
                                Icon(Icons.Rounded.FormatAlignCenter, stringResource(R.string.ui_align_center))
                            }
                            IconButton(onClick = { mutateSelectedParagraph { it.copy(alignment = DocxAlignment.LEFT) } }, enabled = selectedParagraph != null) {
                                Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, stringResource(R.string.ui_align_left))
                            }
                            TextButton(
                                onClick = {
                                    mutateSelectedParagraph { p ->
                                        val nextRtl = !(p.isRtl ?: false)
                                        p.copy(
                                            isRtl = nextRtl,
                                            alignment = if (nextRtl) DocxAlignment.RIGHT else DocxAlignment.LEFT,
                                        )
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Text(if (selectedParagraph?.isRtl == true) "RTL" else "LTR", fontFamily = RobotoFontFamily, fontSize = 12.sp)
                            }
                            IconButton(
                                onClick = {
                                    val newP = DocxBlock.Paragraph(runs = listOf(DocxRun(text = "")))
                                    val insertIdx = blocks.indexOfFirst { it.id == selectedBlockId }.let { if (it >= 0) it + 1 else blocks.size }
                                    val mutable = blocks.toMutableList()
                                    mutable.add(insertIdx, newP)
                                    updateBlocks(mutable)
                                    selectedBlockId = newP.id
                                },
                                modifier = Modifier.testTag("docx_add_paragraph_button"),
                            ) {
                                Icon(Icons.Rounded.Add, stringResource(R.string.ui_add_paragraph))
                            }
                            IconButton(
                                onClick = {
                                    val sel = selectedParagraph ?: return@IconButton
                                    val min = minOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    val max = maxOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    val slice = if (min == max) sel.plainText else sel.plainText.substring(min, max)
                                    clipboardManager.setText(AnnotatedString(slice))
                                    if (min != max) {
                                        mutateSelectedParagraph { p ->
                                            val updatedText = p.plainText.removeRange(min, max)
                                            val baseRun = p.runs.firstOrNull() ?: DocxRun(text = "")
                                            p.copy(runs = listOf(baseRun.copy(text = updatedText)))
                                        }
                                        activeSelection = TextRange(min)
                                    }
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.ContentCut, stringResource(R.string.doc_action_cut))
                            }
                            IconButton(
                                onClick = {
                                    val sel = selectedParagraph ?: return@IconButton
                                    val min = minOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    val max = maxOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    val slice = if (min == max) sel.plainText else sel.plainText.substring(min, max)
                                    clipboardManager.setText(AnnotatedString(slice))
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.ContentCopy, stringResource(R.string.doc_action_copy))
                            }
                            IconButton(
                                onClick = {
                                    val clip = clipboardManager.getText()?.text ?: return@IconButton
                                    val sel = selectedParagraph ?: return@IconButton
                                    val min = minOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    val max = maxOf(activeSelection.start, activeSelection.end).coerceIn(0, sel.plainText.length)
                                    mutateSelectedParagraph { p ->
                                        val updatedText = p.plainText.replaceRange(min, max, clip)
                                        val baseRun = p.runs.firstOrNull() ?: DocxRun(text = "")
                                        p.copy(runs = listOf(baseRun.copy(text = updatedText)))
                                    }
                                    activeSelection = TextRange(min + clip.length)
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.ContentPaste, stringResource(R.string.doc_action_paste))
                            }
                            IconButton(
                                onClick = {
                                    val sel = selectedParagraph ?: return@IconButton
                                    activeSelection = TextRange(0, sel.plainText.length)
                                },
                                enabled = selectedParagraph != null,
                            ) {
                                Icon(Icons.Rounded.SelectAll, stringResource(R.string.doc_action_select_all))
                            }
                            if (blocks.count { it is DocxBlock.Paragraph } > 1 && selectedParagraph != null) {
                                IconButton(
                                    onClick = {
                                        val targetId = selectedParagraph.id
                                        val remaining = blocks.filterNot { it.id == targetId }
                                        updateBlocks(remaining)
                                        selectedBlockId = remaining.firstOrNull { it is DocxBlock.Paragraph }?.id
                                    },
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.ui_delete_paragraph))
                                }
                            }
                            TextButton(
                                onClick = { requestLeave(DocxLeaveAction.EXIT_EDIT) },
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
                .background(appColors.background),
        ) {
            val loadedModel = model
            if (loadedModel != null && !loadedModel.isEditable && loadedModel.readOnlyReason != null) {
                ReadOnlyNoticeBanner(
                    reason = loadedModel.readOnlyReason,
                    actionLabel = stringResource(R.string.doc_save_editable_copy),
                    onAction = {
                        compatibleCleanCopyMode = true
                        showSaveAsDialog = true
                    },
                )
            }
            if (loadedModel != null && loadedModel.warnings.isNotEmpty()) {
                Text(
                    text = loadedModel.warnings.joinToString(" • "),
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 11.5.sp,
                    color = appColors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.listSurface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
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
                else -> {
                    var numberedCounter = 0
                    val contentBody: @Composable () -> Unit = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            Surface(
                                color = appColors.listSurface,
                                tonalElevation = 1.dp,
                                modifier = Modifier
                                    .widthIn(max = 720.dp)
                                    .fillMaxSize()
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 14.dp, vertical = 14.dp)
                                        .testTag("docx_content_list"),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    itemsIndexed(blocks, key = { _, block -> block.id }) { _, block ->
                                        when (block) {
                                            is DocxBlock.Paragraph -> {
                                                if (block.style == DocxParagraphStyle.NUMBERED_LIST) {
                                                    numberedCounter++
                                                } else {
                                                    numberedCounter = 0
                                                }
                                                val prefix = when (block.style) {
                                                    DocxParagraphStyle.BULLET_LIST -> "• "
                                                    DocxParagraphStyle.NUMBERED_LIST -> "$numberedCounter. "
                                                    else -> ""
                                                }
                                                DocxParagraphView(
                                                    block = block,
                                                    prefix = prefix,
                                                    isEditMode = isEditMode && !block.hasUnsupportedInlineChildren,
                                                    isSelected = isEditMode && selectedBlockId == block.id,
                                                    activeSelection = if (selectedBlockId == block.id) activeSelection else null,
                                                    onFocus = { selectedBlockId = block.id },
                                                    onTextValueChange = { tfv ->
                                                        selectedBlockId = block.id
                                                        activeSelection = tfv.selection
                                                        if (tfv.text != block.plainText) {
                                                            val templateRun = block.runs.firstOrNull() ?: DocxRun(text = "")
                                                            val updated = block.copy(runs = listOf(templateRun.copy(text = tfv.text)))
                                                            updateBlocks(blocks.map { if (it.id == block.id) updated else it })
                                                        }
                                                    },
                                                )
                                            }
                                            is DocxBlock.Table -> {
                                                DocxTableView(
                                                    table = block,
                                                    isEditMode = isEditMode && block.isEditable,
                                                    onCellChange = { rIdx, cIdx, newText ->
                                                        val updatedRows = block.rows.mapIndexed { ri, row ->
                                                            if (ri != rIdx) row
                                                            else row.mapIndexed { ci, cell ->
                                                                if (ci != cIdx) cell else cell.copy(text = newText)
                                                            }
                                                        }
                                                        updateBlocks(blocks.map { if (it.id == block.id) block.copy(rows = updatedRows) else it })
                                                    },
                                                )
                                            }
                                            is DocxBlock.EmbeddedImage -> {
                                                DocxImageView(block)
                                            }
                                            is DocxBlock.UnsupportedNode -> {
                                                Text(
                                                    text = block.label,
                                                    fontFamily = NotoSansArabicFontFamily,
                                                    fontSize = 11.5.sp,
                                                    color = appColors.textSecondary,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(appColors.background)
                                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isEditMode) {
                        contentBody()
                    } else {
                        SelectionContainer { contentBody() }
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
                        DocxLeaveAction.CLOSE -> onBack()
                        DocxLeaveAction.EXIT_EDIT -> isEditMode = false
                    }
                }
            },
            onDiscard = {
                pendingLeave = null
                blocks = savedSignature
                history.clear()
                when (action) {
                    DocxLeaveAction.CLOSE -> onBack()
                    DocxLeaveAction.EXIT_EDIT -> isEditMode = false
                }
            },
            onContinue = { pendingLeave = null },
        )
    }

    if (showSaveAsDialog) {
        val suffix = if (compatibleCleanCopyMode) "_editable" else "_copy"
        DocumentSaveAsDialog(
            directory = file.parentFile ?: context.filesDir,
            suggestedFileName = "${file.nameWithoutExtension}$suffix.docx",
            onDismiss = { showSaveAsDialog = false; compatibleCleanCopyMode = false },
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
            onSaveAs = { externalConflict = null; compatibleCleanCopyMode = false; showSaveAsDialog = true },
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

@Composable
private fun DocxParagraphView(
    block: DocxBlock.Paragraph,
    prefix: String,
    isEditMode: Boolean,
    isSelected: Boolean,
    activeSelection: TextRange?,
    onFocus: () -> Unit,
    onTextValueChange: (TextFieldValue) -> Unit,
) {
    val appColors = LocalAppColors.current
    val baseFontSize = when (block.style) {
        DocxParagraphStyle.HEADING_1 -> 22f
        DocxParagraphStyle.HEADING_2 -> 18.5f
        DocxParagraphStyle.HEADING_3 -> 16f
        else -> 14.5f
    }
    val baseBold = block.style in setOf(
        DocxParagraphStyle.HEADING_1,
        DocxParagraphStyle.HEADING_2,
        DocxParagraphStyle.HEADING_3,
    )
    val textAlign = when (block.alignment) {
        DocxAlignment.CENTER -> TextAlign.Center
        DocxAlignment.RIGHT -> TextAlign.End
        DocxAlignment.JUSTIFY -> TextAlign.Justify
        DocxAlignment.LEFT -> TextAlign.Start
    }
    val textDirection = when (block.isRtl) {
        true -> TextDirection.Rtl
        false -> TextDirection.Ltr
        null -> TextDirection.Content
    }

    if (isEditMode) {
        val plain = block.plainText
        val firstRun = block.runs.firstOrNull()
        val runColor = firstRun?.colorHex?.let { Color(android.graphics.Color.parseColor("#$it")) } ?: appColors.textPrimary
        val tfValue = remember(plain, activeSelection) {
            val sel = activeSelection?.let {
                TextRange(it.start.coerceIn(0, plain.length), it.end.coerceIn(0, plain.length))
            } ?: TextRange(plain.length)
            TextFieldValue(text = plain, selection = sel)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .border(
                    width = if (isSelected) 1.2.dp else 0.6.dp,
                    color = if (isSelected) appColors.activeAccent else appColors.divider,
                    shape = RoundedCornerShape(8.dp),
                )
                .clickable { onFocus() }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (prefix.isNotEmpty()) {
                Text(
                    text = prefix,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = baseFontSize.sp,
                    fontWeight = FontWeight.Bold,
                    color = appColors.activeAccent,
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                if (plain.isEmpty()) {
                    Text(stringResource(R.string.ui_paragraph_hint), fontFamily = NotoSansArabicFontFamily, fontSize = baseFontSize.sp, color = appColors.textSecondary)
                }
                BasicTextField(
                    value = tfValue,
                    onValueChange = onTextValueChange,
                    textStyle = TextStyle(
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = (firstRun?.fontSizeSp ?: baseFontSize).sp,
                        fontWeight = if (baseBold || firstRun?.bold == true) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (firstRun?.italic == true) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (firstRun?.underline == true) TextDecoration.Underline else TextDecoration.None,
                        color = runColor,
                        textAlign = textAlign,
                        textDirection = textDirection,
                    ),
                    cursorBrush = SolidColor(appColors.activeAccent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else {
        val annotated = remember(block, prefix, appColors.textPrimary) {
            buildAnnotatedString {
                if (prefix.isNotEmpty()) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = appColors.activeAccent))
                    append(prefix)
                    pop()
                }
                for (run in block.runs) {
                    val runColor = run.colorHex?.let { runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull() }
                        ?: appColors.textPrimary
                    pushStyle(
                        SpanStyle(
                            fontWeight = if (baseBold || run.bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (run.italic) FontStyle.Italic else FontStyle.Normal,
                            textDecoration = if (run.underline) TextDecoration.Underline else TextDecoration.None,
                            fontSize = (run.fontSizeSp ?: baseFontSize).sp,
                            color = runColor,
                        )
                    )
                    append(run.text)
                    pop()
                }
            }
        }
        Text(
            text = if (annotated.isEmpty()) AnnotatedString(" ") else annotated,
            fontFamily = NotoSansArabicFontFamily,
            fontSize = baseFontSize.sp,
            lineHeight = (baseFontSize * 1.48f).sp,
            style = TextStyle(textAlign = textAlign, textDirection = textDirection),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DocxTableView(
    table: DocxBlock.Table,
    isEditMode: Boolean,
    onCellChange: (Int, Int, String) -> Unit,
) {
    val appColors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .border(0.8.dp, appColors.divider, RoundedCornerShape(6.dp)),
    ) {
        if (!table.isEditable) {
            Text(
                text = stringResource(R.string.ui_complex_table),
                fontFamily = NotoSansArabicFontFamily,
                fontSize = 11.sp,
                color = appColors.textSecondary,
                modifier = Modifier.padding(6.dp),
            )
        }
        table.rows.forEachIndexed { rIdx, row ->
            Row {
                row.forEachIndexed { cIdx, cell ->
                    Box(
                        modifier = Modifier
                            .widthIn(min = 96.dp, max = 220.dp)
                            .border(0.5.dp, appColors.divider)
                            .background(if (rIdx == 0) appColors.selectionBg.copy(alpha = 0.45f) else Color.Transparent)
                            .padding(8.dp),
                    ) {
                        if (isEditMode) {
                            BasicTextField(
                                value = cell.text,
                                onValueChange = { onCellChange(rIdx, cIdx, it) },
                                textStyle = TextStyle(
                                    fontFamily = NotoSansArabicFontFamily,
                                    fontSize = 13.sp,
                                    color = appColors.textPrimary,
                                    textDirection = TextDirection.Content,
                                ),
                                cursorBrush = SolidColor(appColors.activeAccent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = cell.text.ifEmpty { " " },
                                fontFamily = NotoSansArabicFontFamily,
                                fontWeight = if (rIdx == 0) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 13.sp,
                                color = appColors.textPrimary,
                                style = TextStyle(textDirection = TextDirection.Content),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocxImageView(block: DocxBlock.EmbeddedImage) {
    val appColors = LocalAppColors.current
    val bitmap: Bitmap? = remember(block.imageBytes) {
        val bytes = block.imageBytes ?: return@remember null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || longestSide > 32_768) return@remember null
        var sample = 1
        while (longestSide > 1024 * sample) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = block.altText,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Text(
            text = stringResource(R.string.ui_embedded_image, block.altText),
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 12.sp,
            color = appColors.textSecondary,
        )
    }
}
@Composable
private fun paragraphStyleLabel(style: DocxParagraphStyle): String = when (style) {
    DocxParagraphStyle.NORMAL -> stringResource(R.string.ui_document_normal)
    DocxParagraphStyle.HEADING_1 -> stringResource(R.string.ui_document_heading, 1)
    DocxParagraphStyle.HEADING_2 -> stringResource(R.string.ui_document_heading, 2)
    DocxParagraphStyle.HEADING_3 -> stringResource(R.string.ui_document_heading, 3)
    DocxParagraphStyle.BULLET_LIST -> stringResource(R.string.ui_bulleted_list)
    DocxParagraphStyle.NUMBERED_LIST -> stringResource(R.string.ui_numbered_list)
}
