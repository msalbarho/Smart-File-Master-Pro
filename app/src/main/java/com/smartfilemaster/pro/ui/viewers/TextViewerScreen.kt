package com.smartfilemaster.pro.ui.viewers

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.docs.CsvTableParser
import com.smartfilemaster.pro.docs.DocumentFileBaseline
import com.smartfilemaster.pro.docs.DocumentSaveResult
import com.smartfilemaster.pro.docs.DocumentTransactionSaver
import com.smartfilemaster.pro.docs.LineSeparatorStyle
import com.smartfilemaster.pro.docs.TextDocumentCodec
import com.smartfilemaster.pro.docs.TextEncodeResult
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private enum class PendingLeaveAction {
    CLOSE_SCREEN,
    EXIT_EDIT_MODE,
}

@Composable
fun TextViewerScreen(
    filePath: String,
    initialEditMode: Boolean = false,
    onFileSaved: (String) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val clipboardManager = LocalClipboardManager.current
    val saver = remember(context) {
        DocumentTransactionSaver(draftDir = File(context.filesDir, "sfm_doc_drafts"), messageContext = context)
    }
    var currentFilePath by remember(filePath) { mutableStateOf(filePath) }
    val file = remember(currentFilePath) { File(currentFilePath) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var encodingChoice by remember(currentFilePath) { mutableStateOf(TextEncodingChoice.AUTO) }
    var maxLoadBytes by remember(currentFilePath) { mutableIntStateOf(TextViewerUtils.DEFAULT_MAX_BYTES) }
    var document by remember(currentFilePath) { mutableStateOf<LoadedTextDocument?>(null) }
    var baseline by remember(currentFilePath) { mutableStateOf<DocumentFileBaseline?>(null) }
    var lineSeparator by remember(currentFilePath) { mutableStateOf(LineSeparatorStyle.LF) }
    var isLoading by remember(currentFilePath) { mutableStateOf(true) }
    var reloadNonce by remember(currentFilePath) { mutableIntStateOf(0) }

    // Unified Reading -> Edit Mode state
    var isEditMode by remember(filePath) { mutableStateOf(false) }
    var originalNormalizedText by remember(currentFilePath) { mutableStateOf("") }
    var editorValue by remember(currentFilePath) { mutableStateOf(TextFieldValue("")) }
    val history = remember(currentFilePath) { EditHistoryStack<TextFieldValue>() }
    var lastHistoryPushMs by remember(currentFilePath) { mutableStateOf(0L) }
    var isSaving by remember { mutableStateOf(false) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var currentMatchCursor by remember { mutableIntStateOf(0) }

    var fontSizeSp by remember { mutableFloatStateOf(13.5f) }
    var showLineNumbers by remember { mutableStateOf(true) }
    var wordWrap by remember { mutableStateOf(true) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showEncodingMenu by remember { mutableStateOf(false) }
    val isCsvOrTsv = remember(currentFilePath) {
        val ext = file.extension.lowercase(Locale.ROOT)
        ext == "csv" || ext == "tsv"
    }
    var showCsvTable by remember(currentFilePath) { mutableStateOf(false) }

    // Safe Dialog states
    var pendingLeaveAction by remember { mutableStateOf<PendingLeaveAction?>(null) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var overwriteCandidate by remember { mutableStateOf<File?>(null) }
    var externalConflictState by remember { mutableStateOf<DocumentSaveResult.ExternalConflict?>(null) }
    var unmappablePrompt by remember { mutableStateOf<TextEncodeResult.UnmappableCharacters?>(null) }

    val isDirty = isEditMode && editorValue.text != originalNormalizedText
    var editorPayloadAvailable by remember(currentFilePath) { mutableStateOf(false) }
    val canEditDocument = remember(document, currentFilePath, editorPayloadAvailable) {
        val doc = document
        editorPayloadAvailable && doc != null &&
            doc.errorMessageRes == null &&
            !doc.looksBinary &&
            !doc.isTruncated &&
            doc.totalBytes <= TextDocumentCodec.MAX_EDITABLE_BYTES &&
            TextDocumentCodec.isSafeEditableTextExtension(file.name) &&
            file.canWrite()
    }

    LaunchedEffect(currentFilePath, encodingChoice, maxLoadBytes, reloadNonce) {
        isLoading = true
        editorPayloadAvailable = false
        val loadedRead = withContext(Dispatchers.IO) {
            TextViewerUtils.loadTextBounded(file, encodingChoice, maxLoadBytes)
        }
        document = loadedRead
        if (!loadedRead.isTruncated && !loadedRead.looksBinary && loadedRead.errorMessageRes == null) {
            val editablePayload = withContext(Dispatchers.IO) {
                TextDocumentCodec.loadForEditing(file, encodingChoice, saver)
            }
            baseline = editablePayload.baseline
            editorPayloadAvailable = editablePayload.isEditable
            lineSeparator = editablePayload.lineSeparator
            originalNormalizedText = editablePayload.normalizedText
            if (!isEditMode || reloadNonce > 0) {
                editorValue = TextFieldValue(editablePayload.normalizedText)
                history.clear()
            }
            if (initialEditMode && editablePayload.isEditable && reloadNonce == 0) {
                isEditMode = true
            }
        } else {
            baseline = withContext(Dispatchers.IO) { saver.captureBaseline(file) }
        }
        isLoading = false
    }

    val lines = document?.lines.orEmpty()
    val matchLineIndices = remember(lines, searchQuery) {
        TextViewerUtils.findMatchLines(lines, searchQuery)
    }
    LaunchedEffect(matchLineIndices) {
        currentMatchCursor = 0
        val firstLine = matchLineIndices.firstOrNull()
        if (firstLine != null && !isEditMode) {
            listState.animateScrollToItem(firstLine)
        }
    }

    fun requestLeave(action: PendingLeaveAction) {
        if (isDirty) {
            pendingLeaveAction = action
        } else {
            when (action) {
                PendingLeaveAction.CLOSE_SCREEN -> onBack()
                PendingLeaveAction.EXIT_EDIT_MODE -> isEditMode = false
            }
        }
    }

    fun applyTextChange(next: TextFieldValue, forceSnapshot: Boolean = false) {
        if (next.text != editorValue.text) {
            val now = System.currentTimeMillis()
            if (forceSnapshot || (now - lastHistoryPushMs) > 600L || kotlin.math.abs(next.text.length - editorValue.text.length) > 1) {
                history.pushSnapshot(editorValue)
                lastHistoryPushMs = now
            }
        }
        editorValue = next
    }

    fun performSave(
        forceUtf8: Boolean = false,
        allowConflictOverride: Boolean = false,
        afterSuccess: (() -> Unit)? = null,
    ) {
        val doc = document ?: return
        val openedBaseline = baseline ?: return
        val targetCharset = if (forceUtf8) "UTF-8" else doc.detectedCharset
        val includeBom = if (forceUtf8) false else doc.hadBom
        scope.launch {
            isSaving = true
            val encoded = withContext(Dispatchers.Default) {
                TextDocumentCodec.encodeForSave(
                    messages = saver,
                    normalizedText = editorValue.text,
                    charsetName = targetCharset,
                    includeBom = includeBom,
                    lineSeparator = lineSeparator,
                )
            }
            when (encoded) {
                is TextEncodeResult.UnmappableCharacters -> {
                    isSaving = false
                    unmappablePrompt = encoded
                }
                is TextEncodeResult.Success -> {
                    val result = saver.saveExisting(
                        targetFile = file,
                        baseline = openedBaseline,
                        allowExternalConflictOverride = allowConflictOverride,
                        estimatedPayloadBytes = encoded.bytes.size.toLong(),
                        writePayload = { out -> out.write(encoded.bytes) },
                        validator = { temp ->
                            if (temp.length() != encoded.bytes.size.toLong()) {
                                Result.failure(IllegalStateException(context.getString(R.string.err_verification_failed)))
                            } else Result.success(Unit)
                        },
                    )
                    isSaving = false
                    when (result) {
                        is DocumentSaveResult.Success -> {
                            baseline = result.newBaseline
                            originalNormalizedText = editorValue.text
                            if (forceUtf8) encodingChoice = TextEncodingChoice.UTF_8
                            reloadNonce++
                            onFileSaved(result.savedFile.absolutePath)
                            snackbarHostState.showSnackbar(context.getString(R.string.doc_saved_toast))
                            afterSuccess?.invoke()
                        }
                        is DocumentSaveResult.ExternalConflict -> externalConflictState = result
                        is DocumentSaveResult.DestinationExists -> Unit
                        is DocumentSaveResult.Failure -> {
                            snackbarHostState.showSnackbar(result.reason)
                        }
                    }
                }
            }
        }
    }

    fun performSaveAs(destination: File, overwrite: Boolean = false, forceUtf8: Boolean = false) {
        val doc = document ?: return
        val targetCharset = if (forceUtf8) "UTF-8" else doc.detectedCharset
        val includeBom = if (forceUtf8) false else doc.hadBom
        scope.launch {
            isSaving = true
            val encoded = withContext(Dispatchers.Default) {
                TextDocumentCodec.encodeForSave(
                    messages = saver,
                    normalizedText = editorValue.text,
                    charsetName = targetCharset,
                    includeBom = includeBom,
                    lineSeparator = lineSeparator,
                )
            }
            when (encoded) {
                is TextEncodeResult.UnmappableCharacters -> {
                    isSaving = false
                    unmappablePrompt = encoded
                }
                is TextEncodeResult.Success -> {
                    val result = saver.saveAs(
                        destinationFile = destination,
                        overwrite = overwrite,
                        estimatedPayloadBytes = encoded.bytes.size.toLong(),
                        writePayload = { out -> out.write(encoded.bytes) },
                    )
                    isSaving = false
                    when (result) {
                        is DocumentSaveResult.Success -> {
                            showSaveAsDialog = false
                            overwriteCandidate = null
                            currentFilePath = result.savedFile.absolutePath
                            baseline = result.newBaseline
                            originalNormalizedText = editorValue.text
                            onFileSaved(result.savedFile.absolutePath)
                            snackbarHostState.showSnackbar(context.getString(R.string.doc_saved_toast))
                        }
                        is DocumentSaveResult.DestinationExists -> overwriteCandidate = result.destinationFile
                        is DocumentSaveResult.Failure -> snackbarHostState.showSnackbar(result.reason)
                        is DocumentSaveResult.ExternalConflict -> Unit
                    }
                }
            }
        }
    }

    BackHandler { requestLeave(PendingLeaveAction.CLOSE_SCREEN) }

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
                            onClick = { requestLeave(PendingLeaveAction.CLOSE_SCREEN) },
                            modifier = Modifier.testTag("text_back_button"),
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
                            val doc = document
                            if (doc != null) {
                                val bomBadge = if (doc.hadBom) " BOM" else ""
                                val modeText = if (isEditMode) stringResource(R.string.doc_mode_editing) else stringResource(R.string.doc_mode_read_only)
                                Text(
                                    text = "$modeText • ${doc.detectedCharset}$bomBadge (${lineSeparator.label}) • ${FileFormatters.formatSize(doc.totalBytes)}",
                                    fontFamily = RobotoFontFamily,
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (canEditDocument) {
                            DocumentEditToggleButton(
                                isEditing = isEditMode,
                                enabled = !isLoading,
                                onToggle = {
                                    if (isEditMode) {
                                        requestLeave(PendingLeaveAction.EXIT_EDIT_MODE)
                                    } else {
                                        showCsvTable = false
                                        val offset = estimateLineOffset(originalNormalizedText, listState.firstVisibleItemIndex)
                                        editorValue = TextFieldValue(originalNormalizedText, TextRange(offset))
                                        isEditMode = true
                                    }
                                },
                            )
                        }
                        if (isCsvOrTsv && !isEditMode) {
                            IconButton(
                                onClick = { showCsvTable = !showCsvTable },
                                modifier = Modifier.testTag("csv_table_toggle"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TableChart,
                                    contentDescription = stringResource(if (showCsvTable) R.string.doc_csv_text_view else R.string.doc_csv_table_view),
                                    tint = if (showCsvTable) Color(0xFFFFD54F) else Color.White,
                                )
                            }
                        }
                        IconButton(
                            onClick = { showSearchBar = !showSearchBar },
                            modifier = Modifier.testTag("text_search_toggle"),
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                        IconButton(
                            onClick = {
                                val content = if (isEditMode) editorValue.text else lines.joinToString("\n")
                                clipboardManager.setText(AnnotatedString(content))
                                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_copied_text)) }
                            },
                            enabled = lines.isNotEmpty() || editorValue.text.isNotEmpty(),
                            modifier = Modifier.testTag("text_copy_all_button"),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.text_copy_all))
                        }
                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier.testTag("text_more_button"),
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Rounded.TextDecrease, null, modifier = Modifier.size(18.dp))
                                            Text(stringResource(R.string.ui_decrease_font, fontSizeSp.toInt()), fontFamily = NotoSansArabicFontFamily)
                                        }
                                    },
                                    onClick = { fontSizeSp = (fontSizeSp - 1.5f).coerceAtLeast(10f) },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Rounded.TextIncrease, null, modifier = Modifier.size(18.dp))
                                            Text(stringResource(R.string.ui_increase_font, fontSizeSp.toInt()), fontFamily = NotoSansArabicFontFamily)
                                        }
                                    },
                                    onClick = { fontSizeSp = (fontSizeSp + 1.5f).coerceAtMost(24f) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_line_numbers), fontFamily = NotoSansArabicFontFamily) },
                                    trailingIcon = { if (showLineNumbers) Icon(Icons.Rounded.Check, null) },
                                    onClick = { showLineNumbers = !showLineNumbers; showMoreMenu = false },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_word_wrap), fontFamily = NotoSansArabicFontFamily) },
                                    trailingIcon = { if (wordWrap) Icon(Icons.Rounded.Check, null) },
                                    onClick = { wordWrap = !wordWrap; showMoreMenu = false },
                                )
                                DropdownMenuItem(
                                    text = { Text("${stringResource(R.string.text_encoding_label)}: ${encodingLabel(encodingChoice)}", fontFamily = NotoSansArabicFontFamily) },
                                    enabled = !isDirty,
                                    onClick = { showMoreMenu = false; showEncodingMenu = true },
                                )
                                if (canEditDocument) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.doc_action_save_as), fontFamily = NotoSansArabicFontFamily) },
                                        onClick = { showMoreMenu = false; showSaveAsDialog = true },
                                    )
                                }
                                HorizontalDivider()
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
                            DropdownMenu(expanded = showEncodingMenu, onDismissRequest = { showEncodingMenu = false }) {
                                TextEncodingChoice.entries.forEach { choice ->
                                    DropdownMenuItem(
                                        text = { Text(encodingLabel(choice), fontFamily = NotoSansArabicFontFamily) },
                                        trailingIcon = { if (choice == encodingChoice) Icon(Icons.Rounded.Check, null) },
                                        onClick = { showEncodingMenu = false; encodingChoice = choice },
                                    )
                                }
                            }
                        }
                    }
                }

                if (isEditMode) {
                    val sel = editorValue.selection
                    TextEditorActionBar(
                        canUndo = history.canUndo,
                        canRedo = history.canRedo,
                        hasSelection = !sel.collapsed,
                        isDirty = isDirty,
                        isSaving = isSaving,
                        onUndo = { history.undo(editorValue)?.let { editorValue = it } },
                        onRedo = { history.redo(editorValue)?.let { editorValue = it } },
                        onCut = {
                            if (!sel.collapsed) {
                                val min = minOf(sel.start, sel.end)
                                val max = maxOf(sel.start, sel.end)
                                clipboardManager.setText(AnnotatedString(editorValue.text.substring(min, max)))
                                val newText = editorValue.text.removeRange(min, max)
                                applyTextChange(TextFieldValue(newText, TextRange(min)), forceSnapshot = true)
                            }
                        },
                        onCopy = {
                            if (!sel.collapsed) {
                                val min = minOf(sel.start, sel.end)
                                val max = maxOf(sel.start, sel.end)
                                clipboardManager.setText(AnnotatedString(editorValue.text.substring(min, max)))
                            }
                        },
                        onPaste = {
                            val clip = clipboardManager.getText()?.text ?: return@TextEditorActionBar
                            val min = minOf(sel.start, sel.end)
                            val max = maxOf(sel.start, sel.end)
                            val newText = editorValue.text.replaceRange(min, max, clip)
                            applyTextChange(TextFieldValue(newText, TextRange(min + clip.length)), forceSnapshot = true)
                        },
                        onSelectAll = {
                            editorValue = editorValue.copy(selection = TextRange(0, editorValue.text.length))
                        },
                        onSave = { performSave() },
                        onSaveAs = { showSaveAsDialog = true },
                        onExitEdit = { requestLeave(PendingLeaveAction.EXIT_EDIT_MODE) },
                    )
                }

                if (showSearchBar) {
                    Surface(color = appColors.listSurface, contentColor = appColors.textPrimary) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(appColors.background)
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.ui_search_text),
                                        fontFamily = NotoSansArabicFontFamily,
                                        fontSize = 13.sp,
                                        color = appColors.textSecondary,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = appColors.textPrimary, fontFamily = RobotoFontFamily, fontSize = 13.sp),
                                    cursorBrush = SolidColor(appColors.activeAccent),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("text_search_input"),
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            if (!isEditMode) {
                                Text(
                                    text = if (matchLineIndices.isEmpty()) "0/0" else "${currentMatchCursor + 1}/${matchLineIndices.size}",
                                    fontFamily = RobotoFontFamily,
                                    fontSize = 12.sp,
                                    color = appColors.textSecondary,
                                )
                                IconButton(
                                    onClick = {
                                        if (matchLineIndices.isNotEmpty()) {
                                            currentMatchCursor = (currentMatchCursor - 1 + matchLineIndices.size) % matchLineIndices.size
                                            scope.launch { listState.animateScrollToItem(matchLineIndices[currentMatchCursor]) }
                                        }
                                    },
                                    enabled = matchLineIndices.isNotEmpty(),
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.ui_previous_result))
                                }
                                IconButton(
                                    onClick = {
                                        if (matchLineIndices.isNotEmpty()) {
                                            currentMatchCursor = (currentMatchCursor + 1) % matchLineIndices.size
                                            scope.launch { listState.animateScrollToItem(matchLineIndices[currentMatchCursor]) }
                                        }
                                    },
                                    enabled = matchLineIndices.isNotEmpty(),
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.ui_next_result))
                                }
                            }
                            IconButton(
                                onClick = { showSearchBar = false; searchQuery = "" },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_close_selection))
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

                    if (isEditMode) {
                        val hasMatch = searchQuery.isNotEmpty() && editorValue.text.contains(searchQuery, ignoreCase = false)
                        TextReplaceRow(
                            replaceQuery = replaceQuery,
                            onReplaceQueryChange = { replaceQuery = it },
                            hasMatch = hasMatch,
                            onReplaceOne = {
                                val startFrom = minOf(editorValue.selection.start, editorValue.selection.end).coerceIn(0, editorValue.text.length)
                                val idx = editorValue.text.indexOf(searchQuery, startIndex = startFrom)
                                    .takeIf { it >= 0 } ?: editorValue.text.indexOf(searchQuery)
                                if (idx >= 0) {
                                    val newText = editorValue.text.replaceRange(idx, idx + searchQuery.length, replaceQuery)
                                    applyTextChange(
                                        TextFieldValue(newText, TextRange(idx, idx + replaceQuery.length)),
                                        forceSnapshot = true,
                                    )
                                }
                            },
                            onReplaceAll = {
                                if (searchQuery.isNotEmpty() && editorValue.text.contains(searchQuery)) {
                                    val newText = editorValue.text.replace(searchQuery, replaceQuery)
                                    applyTextChange(TextFieldValue(newText, TextRange(0)), forceSnapshot = true)
                                }
                            },
                        )
                    }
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
            val doc = document
            if (doc != null && doc.looksBinary) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.selectionBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.ui_binary_file),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = appColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        if (!FileFormatters.openFileExternally(context, file)) {
                            Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                    }
                }
            }

            if (doc != null && doc.isTruncated) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(appColors.background)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("text_truncated_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.ui_limited_text_preview, FileFormatters.formatSize(doc.loadedBytes.toLong()), FileFormatters.formatSize(doc.totalBytes)),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 11.5.sp,
                        color = appColors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (maxLoadBytes < TextViewerUtils.EXTENDED_MAX_BYTES) {
                        TextButton(onClick = { maxLoadBytes = TextViewerUtils.EXTENDED_MAX_BYTES }) {
                            Text(stringResource(R.string.ui_load_preview), fontFamily = NotoSansArabicFontFamily, fontSize = 11.5.sp)
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
            }

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = appColors.activeAccent)
                    }
                }
                doc?.errorMessageRes != null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(doc.errorMessageRes), fontFamily = NotoSansArabicFontFamily, color = appColors.textSecondary)
                    }
                }
                isEditMode -> {
                    val editScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    val baseModifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(editScroll)
                        .let { if (wordWrap) it else it.horizontalScroll(hScroll) }
                        .padding(12.dp)
                    Box(modifier = baseModifier) {
                        if (editorValue.text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.ui_start_typing),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = fontSizeSp.sp,
                                color = appColors.textSecondary,
                            )
                        }
                        BasicTextField(
                            value = editorValue,
                            onValueChange = { applyTextChange(it) },
                            textStyle = TextStyle(
                                color = appColors.textPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.48f).sp,
                                textDirection = TextDirection.Content,
                            ),
                            cursorBrush = SolidColor(appColors.activeAccent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("text_editor_field"),
                        )
                    }
                }
                showCsvTable && isCsvOrTsv -> {
                    val csvData = remember(originalNormalizedText, file.name) {
                        val delim = CsvTableParser.detectDelimiter(originalNormalizedText, file.name)
                        CsvTableParser.parse(originalNormalizedText, delim)
                    }
                    CsvReadOnlyTableView(table = csvData, fontSizeSp = fontSizeSp)
                }
                lines.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.ui_empty_file), fontFamily = NotoSansArabicFontFamily, color = appColors.textSecondary)
                    }
                }
                else -> {
                    val horizontalScrollState = rememberScrollState()
                    val codeModifier = if (wordWrap) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.fillMaxSize().horizontalScroll(horizontalScrollState)
                    }
                    val lineNumberChars = remember(lines.size) { lines.size.toString().length.coerceAtLeast(3) }

                    SelectionContainer {
                        LazyColumn(
                            state = listState,
                            modifier = codeModifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            itemsIndexed(lines, key = { idx, _ -> idx }) { idx, rawLine ->
                                val highlighted = remember(rawLine, file.extension, searchQuery, appColors.isDark) {
                                    TextViewerUtils.highlightCodeLine(
                                        line = rawLine,
                                        extension = file.extension,
                                        searchQuery = searchQuery,
                                        isDark = appColors.isDark,
                                    )
                                }
                                Row(
                                    modifier = if (wordWrap) Modifier.fillMaxWidth() else Modifier,
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    if (showLineNumbers) {
                                        Text(
                                            text = (idx + 1).toString().padStart(lineNumberChars, ' '),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = (fontSizeSp - 1.5f).coerceAtLeast(9f).sp,
                                            lineHeight = (fontSizeSp * 1.48f).sp,
                                            color = appColors.textSecondary.copy(alpha = 0.6f),
                                            modifier = Modifier.widthIn(min = 32.dp).padding(end = 10.dp),
                                        )
                                    }
                                    Text(
                                        text = highlighted.ifEmpty { AnnotatedString(" ") },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.48f).sp,
                                        color = appColors.textPrimary,
                                        softWrap = wordWrap,
                                        style = TextStyle(textDirection = TextDirection.Content),
                                        modifier = if (wordWrap) Modifier.weight(1f) else Modifier,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingLeaveAction?.let { action ->
        UnsavedChangesDialog(
            onSave = {
                pendingLeaveAction = null
                performSave {
                    when (action) {
                        PendingLeaveAction.CLOSE_SCREEN -> onBack()
                        PendingLeaveAction.EXIT_EDIT_MODE -> isEditMode = false
                    }
                }
            },
            onDiscard = {
                pendingLeaveAction = null
                editorValue = TextFieldValue(originalNormalizedText)
                history.clear()
                when (action) {
                    PendingLeaveAction.CLOSE_SCREEN -> onBack()
                    PendingLeaveAction.EXIT_EDIT_MODE -> isEditMode = false
                }
            },
            onContinue = { pendingLeaveAction = null },
        )
    }

    if (showSaveAsDialog) {
        val suggested = "${file.nameWithoutExtension}_copy.${file.extension.ifEmpty { "txt" }}"
        DocumentSaveAsDialog(
            directory = file.parentFile ?: context.filesDir,
            suggestedFileName = suggested,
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

    externalConflictState?.let { conflict ->
        DocumentExternalConflictDialog(
            deletedExternally = conflict.deletedExternally,
            onSaveAs = { externalConflictState = null; showSaveAsDialog = true },
            onReloadOriginal = {
                externalConflictState = null
                isEditMode = false
                reloadNonce++
            },
            onExplicitReplace = {
                externalConflictState = null
                performSave(allowConflictOverride = true)
            },
            onCancel = { externalConflictState = null },
        )
    }

    unmappablePrompt?.let { err ->
        TextEncodingFallbackDialog(
            reason = err.reason,
            onConvertToUtf8AndSave = {
                unmappablePrompt = null
                performSave(forceUtf8 = true)
            },
            onSaveAsUtf8 = {
                unmappablePrompt = null
                showSaveAsDialog = true
                encodingChoice = TextEncodingChoice.UTF_8
            },
            onCancel = { unmappablePrompt = null },
        )
    }
}

private fun estimateLineOffset(text: String, lineIndex: Int): Int {
    if (lineIndex <= 0 || text.isEmpty()) return 0
    var currentLine = 0
    for (i in text.indices) {
        if (currentLine >= lineIndex) return i
        if (text[i] == '\n') currentLine++
    }
    return 0
}
@Composable
private fun encodingLabel(choice: TextEncodingChoice): String =
    if (choice == TextEncodingChoice.AUTO) stringResource(R.string.ui_automatic) else choice.label
