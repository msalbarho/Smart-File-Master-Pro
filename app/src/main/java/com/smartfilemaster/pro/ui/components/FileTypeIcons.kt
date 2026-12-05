package com.smartfilemaster.pro.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.coroutines.coroutineContext

private val NON_BITMAP_IMAGE_EXTENSIONS = setOf(
    "svg", "raw", "dng", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2",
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
    allowMediaThumbnail: Boolean = true,
    isFavoriteFolder: Boolean = false,
) {
    val appColors = LocalAppColors.current
    if (item.isDirectory || item.category == FileCategory.FOLDER) {
        GoldenFolderIcon(
            folderName = item.name,
            goldColor = appColors.folderGold,
            goldDarkColor = appColors.folderGoldDark,
            modifier = modifier.size(size),
            isEmpty = item.childCount == 0,
            isHidden = item.isHidden,
            isLocked = !item.isReadable || !item.isWritable,
            isParent = item.name == "..",
            isFavorite = isFavoriteFolder,
        )
        return
    }

    val spec = remember(item.name, item.extension, item.category) {
        FileIconCatalog.resolveFileIconSpec(item)
    }

    when {
        item.category == FileCategory.IMAGE && allowMediaThumbnail -> {
            ImageThumbnailIcon(
                filePath = item.path,
                extension = item.extension,
                lastModifiedMillis = item.lastModifiedMillis,
                sizeBytes = item.sizeBytes,
                fallbackSpec = spec,
                size = size,
                modifier = modifier,
            )
        }
        item.category == FileCategory.VIDEO && allowMediaThumbnail -> {
            VideoThumbnailIcon(
                filePath = item.path,
                lastModifiedMillis = item.lastModifiedMillis,
                sizeBytes = item.sizeBytes,
                fallbackSpec = spec,
                size = size,
                modifier = modifier,
            )
        }
        else -> {
            VectorFileIcon(
                spec = spec,
                size = size,
                modifier = modifier,
            )
        }
    }
}

@Composable
fun FileExtensionIcon(
    fileName: String,
    isDirectory: Boolean = false,
    mimeType: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    isOpenFolder: Boolean = false,
    isEmptyFolder: Boolean = false,
) {
    val appColors = LocalAppColors.current
    if (isDirectory) {
        GoldenFolderIcon(
            folderName = fileName,
            goldColor = appColors.folderGold,
            goldDarkColor = appColors.folderGoldDark,
            modifier = modifier.size(size),
            isOpen = isOpenFolder,
            isEmpty = isEmptyFolder,
            isHidden = fileName.startsWith(".") && fileName != "..",
            isParent = fileName == "..",
        )
        return
    }
    val spec = remember(fileName, mimeType) {
        FileIconCatalog.resolveFileIconSpec(fileName, mimeType)
    }
    VectorFileIcon(spec = spec, size = size, modifier = modifier)
}

@Composable
fun GoldenFolderIcon(
    folderName: String,
    goldColor: Color,
    goldDarkColor: Color,
    modifier: Modifier = Modifier,
    isOpen: Boolean = false,
    isEmpty: Boolean = false,
    isParent: Boolean = false,
    isHidden: Boolean = false,
    isLocked: Boolean = false,
    isFavorite: Boolean = false,
) {
    val folderKind = remember(folderName, isOpen, isEmpty, isParent, isHidden, isLocked, isFavorite) {
        FileIconCatalog.resolveFolderKind(
            folderName = folderName,
            isOpen = isOpen,
            isEmpty = isEmpty,
            isParent = isParent,
            isHidden = isHidden,
            isLocked = isLocked,
            isFavorite = isFavorite,
        )
    }
    VectorFolderIcon(
        kind = folderKind,
        goldColor = goldColor,
        goldDarkColor = goldDarkColor,
        modifier = modifier,
    )
}

@Composable
fun StorageRootBadgeIcon(
    root: StorageRoot,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
) {
    val kind = remember(root.id, root.title, root.path, root.isRemovable, root.isAppPrivate) {
        FileIconCatalog.resolveStorageRootKind(root)
    }
    StorageRootIcon(rootKind = kind, modifier = modifier, size = size)
}

@Composable
private fun ImageThumbnailIcon(
    filePath: String,
    extension: String,
    lastModifiedMillis: Long,
    sizeBytes: Long,
    fallbackSpec: FileIconSpec,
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
            .clip(RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (loadFailed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("thumb_image_fallback"),
                contentAlignment = Alignment.Center,
            ) {
                VectorFileIcon(spec = fallbackSpec, size = size)
            }
        } else {
            VectorFileIcon(spec = fallbackSpec, size = size)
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
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.5.dp, appColors.divider, RoundedCornerShape(7.dp)),
            )
        }
    }
}

@Composable
private fun VideoThumbnailIcon(
    filePath: String,
    lastModifiedMillis: Long,
    sizeBytes: Long,
    fallbackSpec: FileIconSpec,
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
            .clip(RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .border(0.5.dp, appColors.divider, RoundedCornerShape(7.dp))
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("thumb_video_fallback"),
                contentAlignment = Alignment.Center,
            ) {
                VectorFileIcon(spec = fallbackSpec, size = size)
            }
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
