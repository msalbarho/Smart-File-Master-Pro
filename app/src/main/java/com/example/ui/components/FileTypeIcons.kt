package com.example.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private object VideoThumbnailCache {
    private val cache = object : LruCache<String, Bitmap>(64) {}

    fun get(path: String): Bitmap? = cache.get(path)
    fun put(path: String, bmp: Bitmap) {
        cache.put(path, bmp)
    }
}

@Composable
fun FileTypeIcon(
    item: FileItem,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val appColors = LocalAppColors.current
    if (item.isDirectory) {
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
            ImageThumbnailIcon(filePath = item.path, size = size, modifier = modifier)
        }
        FileCategory.VIDEO -> {
            VideoThumbnailIcon(filePath = item.path, size = size, modifier = modifier)
        }
        FileCategory.PDF -> DocumentBadgeIcon("PDF", BadgePdfRed, size, modifier)
        FileCategory.PSD -> SquareBadgeIcon("Ps", BadgePsdNavy, size, modifier)
        FileCategory.AI -> SquareBadgeIcon("Ai", BadgeAiOrange, size, modifier)
        FileCategory.DOC -> SquareBadgeIcon("W", BadgeDocBlue, size, modifier)
        FileCategory.XLS -> SquareBadgeIcon("X", BadgeXlsGreen, size, modifier)
        FileCategory.PPT -> SquareBadgeIcon("P", BadgePptOrange, size, modifier)
        FileCategory.ZIP -> ZipBadgeIcon(size, modifier)
        FileCategory.APK -> ApkBadgeIcon(size, modifier)
        FileCategory.AUDIO -> IconBadge(Icons.Rounded.MusicNote, BadgeAudioOrange, size, modifier)
        FileCategory.TEXT -> IconBadge(Icons.Rounded.Description, BadgeTextGray, size, modifier)
        FileCategory.CODE -> IconBadge(Icons.Rounded.Code, BadgeCodeSlate, size, modifier)
        FileCategory.DATABASE -> IconBadge(Icons.Rounded.Storage, BadgeDatabaseBlue, size, modifier)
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

            // Back folder silhouette with tab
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

            // Crisp paper layer inside
            drawRoundRect(
                color = Color(0xFFF8FAFC),
                topLeft = Offset(w * 0.14f, h * 0.26f),
                size = Size(w * 0.72f, h * 0.18f),
                cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
            )

            // Front golden flap
            drawRoundRect(
                color = goldColor,
                topLeft = Offset(w * 0.08f, h * 0.32f),
                size = Size(w * 0.84f, h * 0.56f),
                cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            )

            // Top highlight edge on front flap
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
            fontSize = (size.value * 0.30f).sp,
            color = Color.White,
            maxLines = 1,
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
            fontSize = if (label.length == 1) (size.value * 0.44f).sp else (size.value * 0.36f).sp,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@Composable
private fun ZipBadgeIcon(size: Dp, modifier: Modifier = Modifier) {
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
            text = "ZIP",
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (size.value * 0.24f).sp,
            color = Color(0xFF451A03),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
        )
    }
}

@Composable
private fun ApkBadgeIcon(size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(BadgeApkGreen),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Android,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .size(size * 0.56f)
                .align(Alignment.TopCenter)
                .padding(top = 2.dp),
        )
        Text(
            text = "APK",
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.22f).sp,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
        )
    }
}

@Composable
private fun IconBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(BadgeImageBlue.copy(alpha = 0.16f))
            .border(0.5.dp, appColors.divider, RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Image,
            contentDescription = null,
            tint = BadgeImageBlue,
            modifier = Modifier.size(size * 0.55f),
        )
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(File(filePath))
                .size(128)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun VideoThumbnailIcon(
    filePath: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val thumb by produceState<Bitmap?>(initialValue = VideoThumbnailCache.get(filePath), key1 = filePath) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(filePath)
                    val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) {
                        val scaled = Bitmap.createScaledBitmap(frame, 128, 128, true)
                        if (scaled != frame) frame.recycle()
                        VideoThumbnailCache.put(filePath, scaled)
                        scaled
                    } else null
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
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
                modifier = Modifier.fillMaxSize(),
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
                modifier = Modifier.size(size * 0.58f),
            )
        }
    }
}
