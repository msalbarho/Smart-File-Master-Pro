package com.example.ui.viewers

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.NotoSansArabicFontFamily
import com.example.ui.theme.RobotoFontFamily
import com.example.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun TextViewerScreen(
    filePath: String,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val clipboardManager = LocalClipboardManager.current
    val file = remember(filePath) { File(filePath) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var encodingChoice by remember(filePath) { mutableStateOf(TextEncodingChoice.AUTO) }
    var maxLoadBytes by remember(filePath) { mutableIntStateOf(TextViewerUtils.DEFAULT_MAX_BYTES) }
    var document by remember(filePath) { mutableStateOf<LoadedTextDocument?>(null) }
    var isLoading by remember(filePath) { mutableStateOf(true) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentMatchCursor by remember { mutableIntStateOf(0) }

    var fontSizeSp by remember { mutableFloatStateOf(13.5f) }
    var showLineNumbers by remember { mutableStateOf(true) }
    var wordWrap by remember { mutableStateOf(true) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showEncodingMenu by remember { mutableStateOf(false) }

    LaunchedEffect(filePath, encodingChoice, maxLoadBytes) {
        isLoading = true
        document = withContext(Dispatchers.IO) {
            TextViewerUtils.loadTextBounded(file, encodingChoice, maxLoadBytes)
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
        if (firstLine != null) {
            listState.animateScrollToItem(firstLine)
        }
    }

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
                        IconButton(onClick = onBack, modifier = Modifier.testTag("text_back_button")) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                fontFamily = RobotoFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val doc = document
                            if (doc != null) {
                                val bomBadge = if (doc.hadBom) " BOM" else ""
                                Text(
                                    text = "${doc.detectedCharset}$bomBadge • ${FileFormatters.formatSize(doc.totalBytes)} • ${doc.lines.size} سطر",
                                    fontFamily = RobotoFontFamily,
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.74f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                                val joined = lines.joinToString("\n")
                                clipboardManager.setText(AnnotatedString(joined))
                                scope.launch { snackbarHostState.showSnackbar("تم نسخ النص المعروض") }
                            },
                            enabled = lines.isNotEmpty(),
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
                                            Text("تصغير الخط (${fontSizeSp.toInt()})", fontFamily = NotoSansArabicFontFamily)
                                        }
                                    },
                                    onClick = {
                                        fontSizeSp = (fontSizeSp - 1.5f).coerceAtLeast(10f)
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Rounded.TextIncrease, null, modifier = Modifier.size(18.dp))
                                            Text("تكبير الخط (${fontSizeSp.toInt()})", fontFamily = NotoSansArabicFontFamily)
                                        }
                                    },
                                    onClick = {
                                        fontSizeSp = (fontSizeSp + 1.5f).coerceAtMost(24f)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_line_numbers), fontFamily = NotoSansArabicFontFamily) },
                                    trailingIcon = { if (showLineNumbers) Icon(Icons.Rounded.Check, null) },
                                    onClick = {
                                        showLineNumbers = !showLineNumbers
                                        showMoreMenu = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_word_wrap), fontFamily = NotoSansArabicFontFamily) },
                                    trailingIcon = { if (wordWrap) Icon(Icons.Rounded.Check, null) },
                                    onClick = {
                                        wordWrap = !wordWrap
                                        showMoreMenu = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("${stringResource(R.string.text_encoding_label)}: ${encodingChoice.label}", fontFamily = NotoSansArabicFontFamily) },
                                    onClick = {
                                        showMoreMenu = false
                                        showEncodingMenu = true
                                    },
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                    onClick = {
                                        showMoreMenu = false
                                        FileFormatters.shareFiles(context, listOf(file))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                    leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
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
                                        text = { Text(choice.label, fontFamily = NotoSansArabicFontFamily) },
                                        trailingIcon = { if (choice == encodingChoice) Icon(Icons.Rounded.Check, null) },
                                        onClick = {
                                            showEncodingMenu = false
                                            encodingChoice = choice
                                        },
                                    )
                                }
                            }
                        }
                    }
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
                                        text = "بحث داخل النص…",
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
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "النتيجة السابقة")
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
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "النتيجة التالية")
                            }
                            IconButton(
                                onClick = {
                                    showSearchBar = false
                                    searchQuery = ""
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_close_selection))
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
                        text = "يبدو أن هذا الملف يحتوي على بيانات ثنائية غير نصية.",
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
                        text = "معاينة محدودة (${FileFormatters.formatSize(doc.loadedBytes.toLong())} من ${FileFormatters.formatSize(doc.totalBytes)}) حفاظاً على الذاكرة",
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 11.5.sp,
                        color = appColors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (maxLoadBytes < TextViewerUtils.EXTENDED_MAX_BYTES) {
                        TextButton(onClick = { maxLoadBytes = TextViewerUtils.EXTENDED_MAX_BYTES }) {
                            Text("تحميل حتى 1 MB", fontFamily = NotoSansArabicFontFamily, fontSize = 11.5.sp)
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

                doc?.errorMessage != null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = doc.errorMessage,
                            fontFamily = NotoSansArabicFontFamily,
                            color = appColors.textSecondary,
                        )
                    }
                }

                lines.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "(ملف فارغ)",
                            fontFamily = NotoSansArabicFontFamily,
                            color = appColors.textSecondary,
                        )
                    }
                }

                else -> {
                    val horizontalScrollState = rememberScrollState()
                    val codeModifier = if (wordWrap) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxSize()
                            .horizontalScroll(horizontalScrollState)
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
                                            modifier = Modifier
                                                .widthIn(min = 32.dp)
                                                .padding(end = 10.dp),
                                        )
                                    }
                                    Text(
                                        text = highlighted.ifEmpty { AnnotatedString(" ") },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.48f).sp,
                                        color = appColors.textPrimary,
                                        softWrap = wordWrap,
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
}
