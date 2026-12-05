package com.smartfilemaster.pro.ui.viewers

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.os.Build
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.ui.components.ConfirmDeleteDialog
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

private data class ImageMetadataInfo(
    val width: Int = 0,
    val height: Int = 0,
    val orientationLabel: String = "",
    val sizeBytes: Long = 0L,
    val lastModified: Long = 0L,
    val isSupportedLocally: Boolean = true,
) {
    val dimensionsText: String
        get() = if (width > 0 && height > 0) "$width × $height" else "—"
}

private val UNSUPPORTED_INTERNAL_IMAGE_EXTS = setOf(
    "svg", "raw", "dng", "cr2", "nef", "arw", "raf", "orf", "rw2", "tif", "tiff",
)

@Composable
fun ImageViewerScreen(
    imagePaths: List<String>,
    initialPath: String,
    onDeleteFile: (String) -> Unit,
    onBack: () -> Unit,
    allowDelete: Boolean = true,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    val paths = remember(imagePaths, initialPath) {
        imagePaths.ifEmpty { listOf(initialPath) }
    }
    val initialIndex = remember(paths, initialPath) {
        paths.indexOf(initialPath).coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex) { paths.size }

    var showChrome by remember { mutableStateOf(true) }
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val currentPath = remember(pagerState.currentPage, paths) {
        paths.getOrElse(pagerState.currentPage) { initialPath }
    }
    val currentFile = remember(currentPath) { File(currentPath) }

    val currentMetadata by produceState(
        initialValue = ImageMetadataInfo(
            sizeBytes = currentFile.length(),
            lastModified = currentFile.lastModified(),
        ),
        key1 = currentPath,
    ) {
        value = withContext(Dispatchers.IO) { readImageMetadata(currentFile) }
    }

    LaunchedEffect(pagerState.currentPage) {
        rotationDegrees = 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val pagePath = paths[page]
            val pageFile = remember(pagePath) { File(pagePath) }
            val extLower = remember(pagePath) { pageFile.extension.lowercase(Locale.ROOT) }
            var scale by remember(pagePath) { mutableFloatStateOf(1f) }
            var offset by remember(pagePath) { mutableStateOf(Offset.Zero) }
            var loadError by remember(pagePath) {
                mutableStateOf(!pageFile.exists() || pageFile.length() <= 0L || extLower in UNSUPPORTED_INTERNAL_IMAGE_EXTS)
            }
            var isLoadingPage by remember(pagePath) { mutableStateOf(!loadError) }

            val animatedDrawable by produceState<Drawable?>(initialValue = null, key1 = pagePath) {
                value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    extLower in setOf("gif", "webp") &&
                    pageFile.exists() &&
                    pageFile.length() > 0L
                ) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val src = ImageDecoder.createSource(pageFile)
                            ImageDecoder.decodeDrawable(src) { decoder, _, _ ->
                                decoder.setTargetSampleSize(1)
                            }
                        }.getOrNull()?.takeIf { it is AnimatedImageDrawable }
                    }
                } else {
                    null
                }
            }

            val anim = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                animatedDrawable as? AnimatedImageDrawable
            } else {
                null
            }
            if (anim != null) {
                DisposableEffect(anim) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        anim.start()
                    }
                    isLoadingPage = false
                    onDispose {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            runCatching { anim.stop() }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(pagePath) {
                        detectTapGestures(
                            onTap = { showChrome = !showChrome },
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    }
                    .pointerInput(pagePath) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var zoomGestureActive = false
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount >= 2 || scale > 1.02f) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (!zoomGestureActive && (pressedCount >= 2 || abs(zoomChange - 1f) > 0.01f)) {
                                        zoomGestureActive = true
                                    }
                                    if (pressedCount >= 2 || (scale > 1.02f && event.calculateCentroidSize(useCurrent = false) == 0f)) {
                                        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                                        val maxPanX = size.width * (nextScale - 1f) * 0.65f
                                        val maxPanY = size.height * (nextScale - 1f) * 0.65f
                                        scale = nextScale
                                        offset = if (nextScale > 1.02f) {
                                            Offset(
                                                x = (offset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                                y = (offset.y + panChange.y).coerceIn(-maxPanY, maxPanY),
                                            )
                                        } else {
                                            Offset.Zero
                                        }
                                        if (pressedCount >= 2 || scale > 1.02f) {
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loadError -> {
                        Column(
                            modifier = Modifier
                                .padding(24.dp)
                                .testTag("image_error_state"),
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
                                text = stringResource(R.string.ui_image_view_error, pageFile.extension.uppercase(Locale.ROOT).ifBlank { "FILE" }),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 14.sp,
                                color = Color.White,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = {
                                    if (!FileFormatters.openFileExternally(context, pageFile)) {
                                        Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                                modifier = Modifier.testTag("image_open_with_fallback"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily)
                            }
                        }
                    }

                    animatedDrawable != null -> {
                        AndroidView(
                            factory = { ctx ->
                                ImageView(ctx).apply {
                                    scaleType = ImageView.ScaleType.FIT_CENTER
                                    setImageDrawable(animatedDrawable)
                                }
                            },
                            update = { view ->
                                if (view.drawable !== animatedDrawable) {
                                    view.setImageDrawable(animatedDrawable)
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                    rotationZ = if (page == pagerState.currentPage) rotationDegrees else 0f,
                                ),
                        )
                    }

                    else -> {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(pageFile)
                                .size(2048, 2048)
                                .precision(Precision.INEXACT)
                                .diskCachePolicy(CachePolicy.DISABLED)
                                .crossfade(false)
                                .build(),
                            contentDescription = pageFile.name,
                            contentScale = ContentScale.Fit,
                            onSuccess = { isLoadingPage = false },
                            onError = {
                                isLoadingPage = false
                                loadError = true
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                    rotationZ = if (page == pagerState.currentPage) rotationDegrees else 0f,
                                ),
                        )
                        if (isLoadingPage) {
                            CircularProgressIndicator(color = Color.White)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(58.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("image_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentFile.name,
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                        Text(
                            text = "${pagerState.currentPage + 1}/${paths.size} • ${currentMetadata.dimensionsText} • ${FileFormatters.formatSize(currentMetadata.sizeBytes)}",
                            fontFamily = RobotoFontFamily,
                            fontSize = 11.5.sp,
                            color = Color.White.copy(alpha = 0.76f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_open_with), fontFamily = NotoSansArabicFontFamily) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                onClick = {
                                    showMenu = false
                                    if (!FileFormatters.openFileExternally(context, currentFile)) {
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
            visible = showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.76f),
                contentColor = Color.White,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(54.dp)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(Icons.Rounded.Info, contentDescription = stringResource(R.string.ui_information))
                    }
                    IconButton(
                        onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f },
                        modifier = Modifier.testTag("image_rotate_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = stringResource(R.string.cd_rotate))
                    }
                    IconButton(onClick = {
                        if (!FileFormatters.openFileExternally(context, currentFile)) {
                            Toast.makeText(context, context.getString(R.string.err_no_external_app), Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = stringResource(R.string.action_open_with))
                    }
                    IconButton(onClick = { FileFormatters.shareFiles(context, listOf(currentFile)) }) {
                        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share))
                    }
                    if (allowDelete) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = appColors.listSurface,
            title = {
                Text(stringResource(R.string.ui_image_information), fontFamily = NotoSansArabicFontFamily, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.ui_detail_value, stringResource(R.string.ui_name), currentFile.name), fontFamily = RobotoFontFamily, fontSize = 13.sp)
                    Text(stringResource(R.string.ui_image_dimensions, currentMetadata.dimensionsText), fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    if (currentMetadata.orientationLabel.isNotBlank()) {
                        Text(stringResource(R.string.ui_exif_orientation, currentMetadata.orientationLabel), fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    }
                    Text(stringResource(R.string.ui_detail_value, stringResource(R.string.ui_size), FileFormatters.formatSize(currentMetadata.sizeBytes)), fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    Text(stringResource(R.string.ui_detail_value, stringResource(R.string.ui_last_modified), FileFormatters.formatDate(currentMetadata.lastModified)), fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    Text(stringResource(R.string.ui_detail_value, stringResource(R.string.ui_path), currentFile.absolutePath), fontFamily = RobotoFontFamily, fontSize = 12.sp, color = appColors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text(stringResource(R.string.ui_close), fontFamily = NotoSansArabicFontFamily)
                }
            },
        )
    }

    if (showDeleteConfirm) {
        ConfirmDeleteDialog(
            count = 1,
            singleName = currentFile.name,
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                onDeleteFile(currentFile.absolutePath)
                onBack()
            },
        )
    }
}

private fun readImageMetadata(file: File): ImageMetadataInfo {
    if (!file.exists()) return ImageMetadataInfo()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }
    var w = opts.outWidth.coerceAtLeast(0)
    var h = opts.outHeight.coerceAtLeast(0)
    var orientationText = ""

    runCatching {
        val exif = ExifInterface(file.absolutePath)
        val ori = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        when (ori) {
            ExifInterface.ORIENTATION_ROTATE_90 -> {
                val tmp = w; w = h; h = tmp
                orientationText = "90°"
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> {
                val tmp = w; w = h; h = tmp
                orientationText = "270°"
            }
            ExifInterface.ORIENTATION_ROTATE_180 -> orientationText = "180°"
        }
    }

    return ImageMetadataInfo(
        width = w,
        height = h,
        orientationLabel = orientationText,
        sizeBytes = file.length(),
        lastModified = file.lastModified(),
        isSupportedLocally = file.extension.lowercase(Locale.ROOT) !in UNSUPPORTED_INTERNAL_IMAGE_EXTS,
    )
}
