package com.example.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Shortcut
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.model.FileCategory
import com.example.model.FileItem
import com.example.ui.theme.BadgeAiOrange
import com.example.ui.theme.BadgeApkGreen
import com.example.ui.theme.BadgeAudioOrange
import com.example.ui.theme.BadgeCodeSlate
import com.example.ui.theme.BadgeDatabaseBlue
import com.example.ui.theme.BadgeDocBlue
import com.example.ui.theme.BadgeImageBlue
import com.example.ui.theme.BadgePdfRed
import com.example.ui.theme.BadgePptOrange
import com.example.ui.theme.BadgePsdNavy
import com.example.ui.theme.BadgeTextGray
import com.example.ui.theme.BadgeUnknownGray
import com.example.ui.theme.BadgeVideoPurple
import com.example.ui.theme.BadgeXlsGreen
import com.example.ui.theme.BadgeZipGold
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.RobotoFontFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.coroutineContext

private val BadgeEbookTeal = Color(0xFF0D9488)
private val BadgeFontIndigo = Color(0xFF4F46E5)
private val BadgeDiskCyan = Color(0xFF0891B2)
private val BadgeExeSlate = Color(0xFF334155)
private val BadgeShortcutSky = Color(0xFF0EA5E9)
private val BadgeSplitApkTeal = Color(0xFF059669)

private val NON_BITMAP_IMAGE_EXTENSIONS = setOf(
    "svg", "raw", "dng", "cr2", "nef", "arw", "raf", "orf", "rw2",
)

internal object VideoThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(64) {}
    private val failedKeys = object : LruCache<String, Boolean>(128) {}

    fun get(cacheKey: String): Bitmap? = cache.get(cacheKey)
    fun isFailed(cacheKey: String): Boolean = failedKeys.get(cacheKey) == true

    fun put(cacheKey: String, bmp: Bitmap) {
        failedKeys.remove(cacheKey)
        cache.put(cacheKey, bmp)
    }

    fun markFailed(cacheKey: String) {
        failedKeys.put(cacheKey, true)
    }

    @VisibleForTesting
    fun clearForTest() {
        cache.evictAll()
        failedKeys.evictAll()
    }
}

@Volatile
internal var videoFrameExtractorOverrideForTest: ((String) -> Bitmap?)? = null

@Composable
fun FileTypeIcon(
    item: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val appColors = LocalAppColors.current
    if (item.isDirectory || item.category == FileCategory.FOLDER) {
        GoldenFolderIcon(
            folderName = item.name,
            goldColor = appColors.folderGold,
            goldDarkColor = appColors.folderGoldDark,
            modifier = modifier.size(size),
        )
        return
    }

    when (item.category) {
        FileCategory.IMAGE -> {
            ImageThumbnailIcon(
                filePath = item.path,
                extension = item.extension,
                lastModifiedMillis = item.lastModifiedMillis,
                sizeBytes = item.sizeBytes,
                size = size,
                modifier = modifier,
            )
        }
        FileCategory.VIDEO -> {
            VideoThumbnailIcon(
                filePath = item.path,
                lastModifiedMillis = item.lastModifiedMillis,
                sizeBytes = item.sizeBytes,
                size = size,
                modifier = modifier,
            )
        }
        FileCategory.PDF -> DocumentBadgeIcon("PDF", BadgePdfRed, size, modifier)
        FileCategory.PSD -> SquareBadgeIcon("Ps", BadgePsdNavy, size, modifier)
        FileCategory.AI -> SquareBadgeIcon("Ai", BadgeAiOrange, size, modifier)
        FileCategory.DOC -> SquareBadgeIcon("W", BadgeDocBlue, size, modifier)
        FileCategory.XLS -> SquareBadgeIcon("X", BadgeXlsGreen, size, modifier)
        FileCategory.PPT -> SquareBadgeIcon("P", BadgePptOrange, size, modifier)
        FileCategory.EBOOK -> IconBadge(Icons.Rounded.MenuBook, BadgeEbookTeal, size, modifier)
        FileCategory.ZIP -> ZipBadgeIcon(item.extension, size, modifier)
        FileCategory.APK -> ApkBadgeIcon(item.extension, size, modifier)
        FileCategory.AUDIO -> IconBadge(Icons.Rounded.MusicNote, BadgeAudioOrange, size, modifier)
        FileCategory.TEXT -> IconBadge(Icons.Rounded.Description, BadgeTextGray, size, modifier)
        FileCategory.CODE -> IconBadge(Icons.Rounded.Code, BadgeCodeSlate, size, modifier)
        FileCategory.FONT -> IconBadge(Icons.Rounded.FontDownload, BadgeFontIndigo, size, modifier)
        FileCategory.DISK_IMAGE -> IconBadge(Icons.Rounded.Album, BadgeDiskCyan, size, modifier)
        FileCategory.DATABASE -> IconBadge(Icons.Rounded.Storage, BadgeDatabaseBlue, size, modifier)
        FileCategory.EXECUTABLE -> IconBadge(Icons.Rounded.Terminal, BadgeExeSlate, size, modifier)
        FileCategory.SHORTCUT -> IconBadge(Icons.AutoMirrored.Rounded.Shortcut, BadgeShortcutSky, size, modifier)
        FileCategory.FOLDER -> GoldenFolderIcon(item.name, appColors.folderGold, appColors.folderGoldDark, modifier.size(size))
        FileCategory.UNKNOWN -> IconBadge(Icons.Rounded.QuestionMark, BadgeUnknownGray, size, modifier)
    }
}

@Composable
fun GoldenFolderIcon(
    folderName: String,
    goldColor: Color,
    goldDarkColor: Color,
    modifier: Modifier = Modifier,
) {
    val lower = folderName.lowercase(Locale.ROOT)
    val microBadge = when {
        lower == "download" || lower == "downloads" -> BadgeApkGreen to Icons.Rounded.Download
        lower == "images" || lower == "pictures" || lower == "dcim" -> BadgeImageBlue to Icons.Rounded.Image
        lower == "music" || lower == "audio" -> BadgeAudioOrange to Icons.Rounded.MusicNote
        lower == "videos" || lower == "movies" -> BadgeVideoPurple to Icons.Rounded.Movie
        else -> null
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height

            val backPath = Path().apply {
                moveTo(w * 0.08f, h * 0.24f)
                lineTo(w * 0.08f, h * 0.19f)
                quadraticTo(w * 0.08f, h * 0.13f, w * 0.16f, h * 0.13f)
                lineTo(w * 0.38f, h * 0.13f)
                quadraticTo(w * 0.44f, h * 0.13f, w * 0.48f, h * 0.21f)
                lineTo(w * 0.84f, h * 0.21f)
                quadraticTo(w * 0.92f, h * 0.21f, w * 0.92f, h * 0.29f)
                lineTo(w * 0.92f, h * 0.82f)
                quadraticTo(w * 0.92f, h * 0.88f, w * 0.84f, h * 0.88f)
                lineTo(w * 0.16f, h * 0.88f)
                quadraticTo(w * 0.08f, h * 0.88f, w * 0.08f, h * 0.82f)
                close()
            }
            drawPath(path = backPath, color = goldDarkColor)

            drawRoundRect(
                color = Color(0xFFF8FAFC),
                topLeft = Offset(w * 0.14f, h * 0.26f),
                size = Size(w * 0.72f, h * 0.18f),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
            )

            drawRoundRect(
                color = goldColor,
                topLeft = Offset(w * 0.08f, h * 0.32f),
                size = Size(w * 0.84f, h * 0.56f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            )

            drawRoundRect(
                color = Color.White.copy(alpha = 0.26f),
                topLeft = Offset(w * 0.10f, h * 0.33f),
                size = Size(w * 0.80f, h * 0.05f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f),
            )
        }

        if (microBadge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .size(15.dp)
                    .clip(CircleShape)
                    .background(microBadge.first)
                    .border(1.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = microBadge.second,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(9.dp),
                )
            }
        }
    }
}

@Composable
private fun DocumentBadgeIcon(
    label: String,
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.29f).coerceAtLeast(8f).sp,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun SquareBadgeIcon(
    label: String,
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (if (label.length == 1) size.value * 0.44f else size.value * 0.34f).coerceAtLeast(8f).sp,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

@Composable
private fun ZipBadgeIcon(
    extension: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val label = remember(extension) {
        when (extension.lowercase(Locale.ROOT)) {
            "tar.gz", "tgz" -> "TGZ"
            "tar.bz2", "tbz2", "tbz" -> "TBZ"
            "tar.xz", "txz" -> "TXZ"
            "tar.zst", "tzst" -> "ZST"
            "tar.lz4" -> "LZ4"
            "tar.lz" -> "TLZ"
            "tar.z" -> "TAZ"
            "rar" -> "RAR"
            "7z" -> "7Z"
            "tar" -> "TAR"
            "gz" -> "GZ"
            "bz2" -> "BZ2"
            "xz" -> "XZ"
            "zst" -> "ZST"
            else -> "ZIP"
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(BadgeZipGold),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val midX = this.size.width / 2f
            val toothW = this.size.width * 0.14f
            val toothH = this.size.height * 0.08f
            for (i in 0..3) {
                val y = this.size.height * (0.14f + i * 0.13f)
                val x = if (i % 2 == 0) midX - toothW else midX
                drawRect(
                    color = Color(0xFF78350F),
                    topLeft = Offset(x, y),
                    size = Size(toothW, toothH),
                )
            }
        }
        Text(
            text = label,
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * 0.24f).coerceAtLeast(7.5f).sp,
            color = Color(0xFF451A03),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
        )
    }
}

@Composable
private fun ApkBadgeIcon(
    extension: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val extLower = extension.lowercase(Locale.ROOT)
    val label = when (extLower) {
        "apks" -> "APKS"
        "xapk" -> "XAPK"
        "apkm" -> "APKM"
        "aab" -> "AAB"
        else -> "APK"
    }
    val bgColor = if (extLower == "apk") BadgeApkGreen else BadgeSplitApkTeal
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Android,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .size(size * 0.54f)
                .align(Alignment.TopCenter)
                .padding(top = 2.dp),
        )
        Text(
            text = label,
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * (if (label.length >= 4) 0.19f else 0.22f)).coerceAtLeast(6.5f).sp,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
        )
    }
}

@Composable
private fun IconBadge(
    icon: ImageVector,
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f),
        )
    }
}

@Composable
private fun ImageThumbnailIcon(
    filePath: String,
    extension: String,
    lastModifiedMillis: Long,
    sizeBytes: Long,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val extLower = extension.lowercase(Locale.ROOT)
    val isNonBitmapFormat = extLower in NON_BITMAP_IMAGE_EXTENSIONS
    var loadFailed by remember(filePath, lastModifiedMillis, sizeBytes) {
        mutableStateOf(isNonBitmapFormat || sizeBytes <= 0L)
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(BadgeImageBlue.copy(alpha = 0.16f))
            .border(0.5.dp, appColors.divider, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (loadFailed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("thumb_image_fallback"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = BadgeImageBlue,
                    modifier = Modifier.size(size * 0.55f),
                )
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = BadgeImageBlue,
                modifier = Modifier.size(size * 0.55f),
            )
            val cacheKey = "$filePath:$lastModifiedMillis:$sizeBytes"
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(filePath))
                    .memoryCacheKey(cacheKey)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .size(128)
                    .crossfade(false)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { loadFailed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun VideoThumbnailIcon(
    filePath: String,
    lastModifiedMillis: Long,
    sizeBytes: Long,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val cacheKey = "$filePath:$lastModifiedMillis:$sizeBytes"
    val cachedBitmap = remember(cacheKey) { VideoThumbnailCache.get(cacheKey) }
    val thumb by produceState<Bitmap?>(initialValue = cachedBitmap, key1 = cacheKey) {
        if (value == null && !VideoThumbnailCache.isFailed(cacheKey) && sizeBytes > 0L) {
            val extracted = withContext(Dispatchers.IO) {
                extractVideoThumbnail(filePath, cacheKey)
            }
            value = extracted
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(BadgeVideoPurple)
            .border(0.5.dp, appColors.divider, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("thumb_video_loaded"),
            )
            Box(
                modifier = Modifier
                    .size(size * 0.46f)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(size * 0.34f),
                )
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .size(size * 0.58f)
                    .testTag("thumb_video_fallback"),
            )
        }
    }
}

private suspend fun extractVideoThumbnail(filePath: String, cacheKey: String): Bitmap? {
    coroutineContext.ensureActive()
    val override = videoFrameExtractorOverrideForTest
    if (override != null) {
        val result = runCatching { override(filePath) }.getOrNull()
        coroutineContext.ensureActive()
        if (result != null) {
            VideoThumbnailCache.put(cacheKey, result)
        } else {
            VideoThumbnailCache.markFailed(cacheKey)
        }
        return result
    }

    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(filePath)
        coroutineContext.ensureActive()
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                1_000_000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                128,
                128,
            )
        } else {
            retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
        coroutineContext.ensureActive()
        if (frame != null) {
            val scaled = if (frame.width > 128 || frame.height > 128) {
                Bitmap.createScaledBitmap(frame, 128, 128, true).also {
                    if (it != frame) frame.recycle()
                }
            } else {
                frame
            }
            VideoThumbnailCache.put(cacheKey, scaled)
            scaled
        } else {
            VideoThumbnailCache.markFailed(cacheKey)
            null
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        VideoThumbnailCache.markFailed(cacheKey)
        null
    } finally {
        runCatching { retriever.release() }
    }
}
