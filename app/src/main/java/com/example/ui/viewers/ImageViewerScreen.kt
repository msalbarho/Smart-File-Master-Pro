package com.example.ui.viewers

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.NotoSansArabicFontFamily
import com.example.ui.theme.RobotoFontFamily
import com.example.util.FileFormatters
import java.io.File

@Composable
fun ImageViewerScreen(
    imagePaths: List<String>,
    initialPath: String,
    onDeleteFile: (String) -> Unit,
    onBack: () -> Unit,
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

    val currentFile = remember(pagerState.currentPage, paths) {
        File(paths.getOrElse(pagerState.currentPage) { initialPath })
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
            val pageFile = File(paths[page])
            var scale by remember(page) { mutableFloatStateOf(1f) }
            var offset by remember(page) { mutableStateOf(Offset.Zero) }
            val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                scale = nextScale
                offset = if (nextScale > 1f) offset + panChange else Offset.Zero
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(page) {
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
                    .then(
                        if (scale > 1.01f) Modifier.transformable(transformState) else Modifier
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(pageFile)
                        .crossfade(true)
                        .build(),
                    contentDescription = pageFile.name,
                    contentScale = ContentScale.Fit,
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
                        .height(54.dp)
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
                        )
                        Text(
                            text = "${pagerState.currentPage + 1} / ${paths.size}",
                            fontFamily = RobotoFontFamily,
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("فتح في تطبيق خارجي", fontFamily = NotoSansArabicFontFamily) },
                                onClick = {
                                    showMenu = false
                                    FileFormatters.openFileExternally(context, currentFile)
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
                        Icon(Icons.Rounded.Info, contentDescription = "معلومات")
                    }
                    IconButton(onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f }) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = stringResource(R.string.cd_rotate))
                    }
                    IconButton(onClick = { FileFormatters.openFileExternally(context, currentFile) }) {
                        Icon(Icons.Rounded.Crop, contentDescription = "تحرير")
                    }
                    IconButton(onClick = { FileFormatters.shareFiles(context, listOf(currentFile)) }) {
                        Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share))
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        val bounds = remember(currentFile.absolutePath) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(currentFile.absolutePath, opts)
            "${opts.outWidth} × ${opts.outHeight}"
        }
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = appColors.listSurface,
            title = {
                Text("معلومات الصورة", fontFamily = NotoSansArabicFontFamily, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الاسم: ${currentFile.name}", fontFamily = RobotoFontFamily, fontSize = 13.sp)
                    Text("الأبعاد: $bounds", fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    Text("الحجم: ${FileFormatters.formatSize(currentFile.length())}", fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    Text("التاريخ: ${FileFormatters.formatDate(currentFile.lastModified())}", fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp)
                    Text("المسار: ${currentFile.absolutePath}", fontFamily = RobotoFontFamily, fontSize = 12.sp, color = appColors.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text("إغلاق", fontFamily = NotoSansArabicFontFamily)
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
