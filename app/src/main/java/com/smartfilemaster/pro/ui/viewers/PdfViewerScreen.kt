package com.smartfilemaster.pro.ui.viewers

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.util.PlaybackResumeStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private const val PDF_CACHE_MAX_BYTES = 12 * 1024 * 1024 // Bounded 12 MB page bitmap cache
private const val PDF_MAX_RENDER_WIDTH = 1280

private class PdfSessionHolder(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
) {
    val mutex = Mutex()
    val pageCache = object : LruCache<Int, Bitmap>(PDF_CACHE_MAX_BYTES) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount
    }

    fun close() {
        pageCache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
fun PdfViewerScreen(
    filePath: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val scope = rememberCoroutineScope()
    val resumeStore = remember(context) { PlaybackResumeStore(context) }
    val file = remember(filePath) { File(filePath) }

    var pageCount by remember(filePath) { mutableIntStateOf(0) }
    var errorMessage by remember(filePath) { mutableStateOf<String?>(null) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val listState = rememberLazyListState()
    val pageAspectRatios = remember(filePath) { mutableStateMapOf<Int, Float>() }
    var sessionHolder by remember(filePath) { mutableStateOf<PdfSessionHolder?>(null) }

    val visiblePageIndex by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        }
    }

    fun saveAndBack() {
        if (pageCount > 0) {
            resumeStore.savePdfPage(file, visiblePageIndex)
        }
        onBack()
    }

    BackHandler { saveAndBack() }

    DisposableEffect(filePath) {
        var opened: PdfSessionHolder? = null
        try {
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                errorMessage = context.getString(R.string.ui_missing_pdf)
            } else if (!hasPdfSignature(file)) {
                errorMessage = context.getString(R.string.ui_invalid_pdf)
            } else {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                if (renderer.pageCount <= 0) {
                    runCatching { renderer.close() }
                    runCatching { pfd.close() }
                    errorMessage = context.getString(R.string.ui_no_pdf_pages)
                } else {
                    opened = PdfSessionHolder(pfd, renderer)
                    pageCount = renderer.pageCount
                    sessionHolder = opened
                    errorMessage = null
                }
            }
        } catch (_: SecurityException) {
            errorMessage = context.getString(R.string.pdf_encrypted_error)
        } catch (e: Exception) {
            errorMessage = context.getString(R.string.ui_invalid_pdf)
        } catch (le: LinkageError) {
            errorMessage = context.getString(R.string.ui_pdf_not_supported)
        }

        onDispose {
            if (pageCount > 0) {
                resumeStore.savePdfPage(file, visiblePageIndex)
            }
            opened?.close()
            sessionHolder = null
        }
    }

    LaunchedEffect(sessionHolder, pageCount) {
        if (sessionHolder != null && pageCount > 0) {
            val savedPage = resumeStore.getPdfPage(file).coerceIn(0, pageCount - 1)
            if (savedPage > 0) {
                listState.scrollToItem(savedPage)
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121821))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { isFullscreen = !isFullscreen },
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.0f
                        }
                    },
                )
            },
    ) {
        val maxPanX = constraints.maxWidth * (scale - 1f) * 0.6f
        val maxPanY = constraints.maxHeight * (scale - 1f) * 0.4f

        when {
            errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .testTag("pdf_error_state"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(56.dp),
                    )
                    Text(
                        text = errorMessage!!,
                        fontFamily = NotoSansArabicFontFamily,
                        color = Color.White,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = {
                            if (!FileFormatters.openFileExternally(context, file)) {
                                Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                        modifier = Modifier.testTag("pdf_open_with_fallback"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                    }
                }
            }

            sessionHolder != null && pageCount > 0 -> {
                val holder = sessionHolder!!
                LazyColumn(
                    state = listState,
                    userScrollEnabled = scale <= 1.02f,
                    contentPadding = PaddingValues(
                        top = if (isFullscreen) 12.dp else 72.dp,
                        bottom = if (isFullscreen) 12.dp else 72.dp,
                        start = 10.dp,
                        end = 10.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(holder) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2 || scale > 1.02f) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        if (pressedCount >= 2 || (scale > 1.02f && event.calculateCentroidSize(useCurrent = false) == 0f) || abs(zoomChange - 1f) > 0.01f) {
                                            val nextScale = (scale * zoomChange).coerceIn(1f, 3.5f)
                                            scale = nextScale
                                            offset = if (nextScale > 1.02f) {
                                                Offset(
                                                    x = (offset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                                    y = (offset.y + panChange.y).coerceIn(-maxPanY, maxPanY),
                                                )
                                            } else {
                                                Offset.Zero
                                            }
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                ) {
                    items(pageCount, key = { it }) { pageIndex ->
                        val aspect = pageAspectRatios[pageIndex] ?: (3f / 4f)
                        val renderedBitmap by produceState<Bitmap?>(
                            initialValue = holder.pageCache.get(pageIndex),
                            key1 = holder,
                            key2 = pageIndex,
                        ) {
                            if (value == null) {
                                val bmp = withContext(Dispatchers.IO) {
                                    renderPdfPageSafely(holder, pageIndex) { w, h ->
                                        if (w > 0 && h > 0) {
                                            pageAspectRatios[pageIndex] = (w.toFloat() / h.toFloat()).coerceIn(0.35f, 2.5f)
                                        }
                                    }
                                }
                                value = bmp
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspect)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (renderedBitmap != null) {
                                Image(
                                    bitmap = renderedBitmap!!.asImageBitmap(),
                                    contentDescription = stringResource(R.string.pdf_page_cd, pageIndex + 1),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                CircularProgressIndicator(color = appColors.activeAccent)
                            }
                            Text(
                                text = "${pageIndex + 1}",
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.sp,
                                color = Color.Black.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp),
                            )
                        }
                    }
                }
            }

            else -> {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        AnimatedVisibility(
            visible = !isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = Color(0xFF0E1622).copy(alpha = 0.94f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(54.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = ::saveAndBack, modifier = Modifier.testTag("pdf_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Text(
                        text = file.name,
                        fontFamily = RobotoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            if (pageCount > 1) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.pdf_jump_to_page), fontFamily = NotoSansArabicFontFamily) },
                                    onClick = {
                                        showMenu = false
                                        showJumpDialog = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    showMenu = false
                                    FileFormatters.shareFiles(context, listOf(file))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                onClick = {
                                    showMenu = false
                                    if (!FileFormatters.openFileExternally(context, file)) {
                                        Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !isFullscreen && pageCount > 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color(0xFF0E1622).copy(alpha = 0.94f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(52.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val target = (visiblePageIndex - 1).coerceAtLeast(0)
                                scope.launch { listState.animateScrollToItem(target) }
                            },
                            enabled = visiblePageIndex > 0,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = stringResource(R.string.cd_previous_track))
                        }
                        Text(
                            text = "${visiblePageIndex + 1} / $pageCount",
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp,
                            style = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = pageCount > 1) { showJumpDialog = true }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("pdf_page_indicator"),
                        )
                        IconButton(
                            onClick = {
                                val target = (visiblePageIndex + 1).coerceAtMost(pageCount - 1)
                                scope.launch { listState.animateScrollToItem(target) }
                            },
                            enabled = visiblePageIndex < pageCount - 1,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = stringResource(R.string.cd_next_track))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2f
                            }
                        }) {
                            Icon(
                                imageVector = if (scale > 1.2f) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                                contentDescription = stringResource(R.string.ui_zoom_in),
                            )
                        }
                        IconButton(onClick = { isFullscreen = !isFullscreen }) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = stringResource(R.string.cd_fullscreen),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog && pageCount > 0) {
        var pageInput by remember(visiblePageIndex) { mutableStateOf((visiblePageIndex + 1).toString()) }
        val parsed = pageInput.toIntOrNull()
        val isValid = parsed != null && parsed in 1..pageCount

        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            containerColor = appColors.listSurface,
            title = {
                Text(stringResource(R.string.pdf_jump_to_page), fontFamily = NotoSansArabicFontFamily, fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { if (it.length <= 6) pageInput = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.ui_page_number, pageCount), fontFamily = NotoSansArabicFontFamily) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = pageInput.isNotEmpty() && !isValid,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = (parsed!! - 1).coerceIn(0, pageCount - 1)
                        showJumpDialog = false
                        scope.launch { listState.scrollToItem(target) }
                    },
                    enabled = isValid,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                ) {
                    Text(stringResource(R.string.action_confirm), fontFamily = NotoSansArabicFontFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
                }
            },
        )
    }
}

private suspend fun renderPdfPageSafely(
    holder: PdfSessionHolder,
    pageIndex: Int,
    onDimensions: (Int, Int) -> Unit,
): Bitmap? {
    holder.pageCache.get(pageIndex)?.let { return it }
    return try {
        holder.mutex.withLock {
            kotlin.coroutines.coroutineContext.ensureActive()
            holder.pageCache.get(pageIndex)?.let { return it }
            holder.renderer.openPage(pageIndex).use { page ->
                val rawW = page.width.coerceAtLeast(1)
                val rawH = page.height.coerceAtLeast(1)
                onDimensions(rawW, rawH)
                val targetWidth = PDF_MAX_RENDER_WIDTH.coerceAtLeast(360)
                val targetHeight = (targetWidth * (rawH.toFloat() / rawW.toFloat())).toInt()
                    .coerceIn(1, PDF_MAX_RENDER_WIDTH * 3)
                val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                holder.pageCache.put(pageIndex, bitmap)
                bitmap
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: OutOfMemoryError) {
        holder.pageCache.evictAll()
        null
    } catch (_: Exception) {
        null
    }
}

private fun hasPdfSignature(file: File): Boolean {
    return runCatching {
        val headerBuf = ByteArray(1024)
        val readCount = file.inputStream().use { it.read(headerBuf) }
        if (readCount < 5) return@runCatching false
        val header = String(headerBuf, 0, readCount, Charsets.US_ASCII)
        header.contains("%PDF-")
    }.getOrDefault(false)
}
