package com.smartfilemaster.pro.ui.components.sky

import android.graphics.Bitmap
import android.graphics.ColorMatrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class CachedSkyTextures(
    val seed: Int,
    val width: Int,
    val height: Int,
    val farLayer: ImageBitmap,
    val nearLayer: ImageBitmap,
)

object ProceduralCloudTextureCache {

    private const val DEFAULT_TEX_WIDTH = 384
    private const val DEFAULT_TEX_HEIGHT = 192
    private const val LIGHTWEIGHT_TEX_WIDTH = 224
    private const val LIGHTWEIGHT_TEX_HEIGHT = 112

    private val cache = ConcurrentHashMap<String, CachedSkyTextures>()
    private val buildMutex = Mutex()

    suspend fun getOrCreate(
        seed: Int = SkySceneConfig.STABLE_SCENE_SEED,
        lightweight: Boolean = false,
    ): CachedSkyTextures {
        val width = if (lightweight) LIGHTWEIGHT_TEX_WIDTH else DEFAULT_TEX_WIDTH
        val height = if (lightweight) LIGHTWEIGHT_TEX_HEIGHT else DEFAULT_TEX_HEIGHT
        val key = "${seed}_${width}x${height}"
        cache[key]?.let { return it }

        return buildMutex.withLock {
            cache[key]?.let { return it }
            val generated = withContext(Dispatchers.Default) {
                CachedSkyTextures(
                    seed = seed,
                    width = width,
                    height = height,
                    farLayer = generateCloudBitmap(width, height, seed + 101, isNearLayer = false).asImageBitmap(),
                    nearLayer = generateCloudBitmap(width, height, seed + 307, isNearLayer = true).asImageBitmap(),
                )
            }
            cache[key] = generated
            generated
        }
    }

    internal fun generateCloudBitmap(
        width: Int,
        height: Int,
        seed: Int,
        isNearLayer: Boolean,
    ): Bitmap {
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val v = y.toFloat() / height.toFloat()
            val rowOffset = y * width
            for (x in 0 until width) {
                val u = x.toFloat() / width.toFloat()
                val sample = ProceduralSkyNoise.sampleVolumetricCloud(
                    u = u,
                    v = v,
                    seed = seed,
                    isNearLayer = isNearLayer,
                )
                val alphaByte = (sample.density * 255f).roundToInt().coerceIn(0, 255)
                val lumPremul = (sample.litFactor * alphaByte).roundToInt().coerceIn(0, alphaByte)
                pixels[rowOffset + x] = (alphaByte shl 24) or (lumPremul shl 16) or (lumPremul shl 8) or lumPremul
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    fun buildCloudLightingMatrix(
        highlightColor: Color,
        shadowColor: Color,
        layerAlpha: Float,
    ): androidx.compose.ui.graphics.ColorMatrix {
        val dr = (highlightColor.red - shadowColor.red)
        val dg = (highlightColor.green - shadowColor.green)
        val db = (highlightColor.blue - shadowColor.blue)
        val sr = shadowColor.red * 255f
        val sg = shadowColor.green * 255f
        val sb = shadowColor.blue * 255f
        val a = layerAlpha.coerceIn(0f, 1f)

        val androidMatrix = ColorMatrix(
            floatArrayOf(
                dr, 0f, 0f, 0f, sr,
                0f, dg, 0f, 0f, sg,
                0f, 0f, db, 0f, sb,
                0f, 0f, 0f, a, 0f,
            )
        )
        return androidx.compose.ui.graphics.ColorMatrix(androidMatrix.array)
    }
}
