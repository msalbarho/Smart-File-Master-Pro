package com.smartfilemaster.pro.ui.components.sky

import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.smartfilemaster.pro.model.AppSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

enum class SkyRenderingBackend {
    AGSL_SHADER,
    PROCEDURAL_CANVAS,
}

object SkyBackendSelector {
    fun selectBackend(
        sdkInt: Int = Build.VERSION.SDK_INT,
        runtimeShaderAvailable: Boolean = true,
        forceLightweightFallback: Boolean = false,
    ): SkyRenderingBackend {
        return if (sdkInt >= Build.VERSION_CODES.TIRAMISU && runtimeShaderAvailable && !forceLightweightFallback) {
            SkyRenderingBackend.AGSL_SHADER
        } else {
            SkyRenderingBackend.PROCEDURAL_CANVAS
        }
    }
}

@Immutable
data class SkySceneConfig(
    val sceneSeed: Int = STABLE_SCENE_SEED,
    val farLayerSpeedNormalized: Float = 0.0026f,
    val midCirrusSpeedNormalized: Float = 0.0038f,
    val nearLayerSpeedNormalized: Float = 0.0054f,
    val transitionDurationMs: Int = 2500,
    val targetFrameIntervalNanos: Long = 33_333_333L, // ~30 fps cap for battery efficiency
) {
    companion object {
        const val STABLE_SCENE_SEED = 20260417
    }
}

@Immutable
data class SkyStarSpec(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val baseAlpha: Float,
    val twinkleSpeed: Float,
    val twinklePhase: Float,
)

@Immutable
data class SkyAtmosphereState(
    val nightProgress: Float,
    val intensity: Float,
    val skyZenith: Color,
    val skyMid: Color,
    val skyHorizon: Color,
    val indirectGlowColor: Color,
    val indirectGlowAlpha: Float,
    val farCloudHighlight: Color,
    val farCloudShadow: Color,
    val farCloudAlpha: Float,
    val nearCloudHighlight: Color,
    val nearCloudShadow: Color,
    val nearCloudAlpha: Float,
    val starVisibility: Float,
    val moonVisibility: Float,
    val readabilityScrimColor: Color,
    val readabilityScrimAlpha: Float,
)

fun resolveShouldAnimateSky(
    dynamicSkyEnabled: Boolean,
    skyAnimationEnabled: Boolean,
    isAppForegroundResumed: Boolean,
    systemAnimatorScale: Float,
): Boolean {
    return dynamicSkyEnabled &&
        skyAnimationEnabled &&
        isAppForegroundResumed &&
        systemAnimatorScale > 0.01f
}

class SkyClockController(
    initialTimeSeconds: Float = 0f,
) {
    var worldTimeSeconds: Float = initialTimeSeconds
        private set

    var isPaused: Boolean = false
        private set

    private var lastFrameNanos: Long = 0L
    private var lastDispatchedFrameNanos: Long = 0L

    fun setPaused(paused: Boolean) {
        if (isPaused != paused) {
            isPaused = paused
            if (paused) {
                lastFrameNanos = 0L
            }
        }
    }

    /**
     * Advances worldTimeSeconds cleanly with a frame-rate cap and delta clamp
     * so resuming after background/pause never jumps cloud positions.
     * Returns true if visual frame should invalidate.
     */
    fun onFrame(frameNanos: Long, minFrameIntervalNanos: Long = 33_333_333L): Boolean {
        if (isPaused) {
            lastFrameNanos = 0L
            return false
        }
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameNanos
            lastDispatchedFrameNanos = frameNanos
            return false
        }
        val elapsedSinceDispatch = frameNanos - lastDispatchedFrameNanos
        if (elapsedSinceDispatch < minFrameIntervalNanos) {
            return false
        }
        val rawDeltaSec = (frameNanos - lastFrameNanos) / 1_000_000_000f
        val clampedDeltaSec = rawDeltaSec.coerceIn(0f, 0.08f)
        worldTimeSeconds += clampedDeltaSec
        lastFrameNanos = frameNanos
        lastDispatchedFrameNanos = frameNanos
        return true
    }
}

fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

fun resolveSkyAtmosphere(
    nightProgress: Float,
    intensity: Float,
): SkyAtmosphereState {
    val t = nightProgress.coerceIn(0f, 1f)
    val smoothT = t * t * (3f - 2f * t)
    val validIntensity = AppSettings.clampSkyIntensity(intensity)
    val intensityNorm = ((validIntensity - AppSettings.MIN_SKY_INTENSITY) /
        (AppSettings.MAX_SKY_INTENSITY - AppSettings.MIN_SKY_INTENSITY)).coerceIn(0f, 1f)

    // Twilight bell peaks cleanly at 0.5 during theme transition for natural dusk/dawn color evolution
    val twilightWeight = (4f * t * (1f - t)).coerceIn(0f, 1f)

    // Daylight sky palette (natural calm azure, no harsh oversaturation)
    val dayZenith = Color(0xFF2B6BB3)
    val dayMid = Color(0xFF5995D2)
    val dayHorizon = Color(0xFFA0C9EB)

    // Nighttime sky palette (deep midnight navy)
    val nightZenith = Color(0xFF040B16)
    val nightMid = Color(0xFF0B1C33)
    val nightHorizon = Color(0xFF162E4E)

    // Subtle atmospheric twilight inflection at mid-transition
    val baseZenith = lerp(dayZenith, nightZenith, smoothT)
    val baseMid = lerp(dayMid, nightMid, smoothT)
    val baseHorizon = lerp(dayHorizon, nightHorizon, smoothT)

    val skyZenith = lerp(baseZenith, Color(0xFF163259), twilightWeight * 0.25f)
    val skyMid = lerp(baseMid, Color(0xFF2F4F79), twilightWeight * 0.24f)
    val skyHorizon = lerp(baseHorizon, Color(0xFF7B6B7D), twilightWeight * 0.26f)

    // Indirect upper-sky daylight radiance -> cool subtle moonlight radiance
    val dayGlow = Color(0xFFF8F4EA)
    val nightGlow = Color(0xFF7EA6D6)
    val indirectGlowColor = lerp(dayGlow, nightGlow, smoothT)
    val indirectGlowAlpha = ((0.22f - 0.11f * smoothT) * (0.45f + 0.55f * intensityNorm)).coerceIn(0.04f, 0.26f)

    // Cloud lighting & self-shadow evolution (geometry unchanged; illumination genuinely evolves)
    val dayFarHighlight = Color(0xFFEFF5FC)
    val nightFarHighlight = Color(0xFF426085)
    val farCloudHighlight = lerp(
        lerp(dayFarHighlight, nightFarHighlight, smoothT),
        Color(0xFF8B8494),
        twilightWeight * 0.18f,
    )

    val dayFarShadow = Color(0xFF9DB5CF)
    val nightFarShadow = Color(0xFF13243C)
    val farCloudShadow = lerp(dayFarShadow, nightFarShadow, smoothT)

    val dayNearHighlight = Color(0xFFFAFBFD)
    val nightNearHighlight = Color(0xFF6A8BB3)
    val nearCloudHighlight = lerp(
        lerp(dayNearHighlight, nightNearHighlight, smoothT),
        Color(0xFFB59F9A),
        twilightWeight * 0.22f,
    )

    val dayNearShadow = Color(0xFF7E97B4)
    val nightNearShadow = Color(0xFF0E1D33)
    val nearCloudShadow = lerp(dayNearShadow, nightNearShadow, smoothT)

    val farCloudAlpha = ((0.42f + 0.36f * intensityNorm) * (1f - 0.24f * smoothT)).coerceIn(0.20f, 0.80f)
    val nearCloudAlpha = ((0.48f + 0.42f * intensityNorm) * (1f - 0.22f * smoothT)).coerceIn(0.24f, 0.90f)

    // Sparse faint stars & unobtrusive tiny crescent moon emerge only in night phase
    val starVisibility = smoothstep(0.32f, 0.86f, t) * (0.45f + 0.55f * intensityNorm)
    val moonVisibility = smoothstep(0.45f, 0.96f, t) * (0.40f + 0.60f * intensityNorm)

    // Readability veil ensures file names/dates/buttons remain sharp even outside opaque rows
    val scrimColor = lerp(Color(0xFFF5F7FA), Color(0xFF0B1728), smoothT)
    val readabilityScrimAlpha = (0.30f - (0.20f * intensityNorm)).coerceIn(0.06f, 0.34f)

    return SkyAtmosphereState(
        nightProgress = t,
        intensity = validIntensity,
        skyZenith = skyZenith,
        skyMid = skyMid,
        skyHorizon = skyHorizon,
        indirectGlowColor = indirectGlowColor,
        indirectGlowAlpha = indirectGlowAlpha,
        farCloudHighlight = farCloudHighlight,
        farCloudShadow = farCloudShadow,
        farCloudAlpha = farCloudAlpha,
        nearCloudHighlight = nearCloudHighlight,
        nearCloudShadow = nearCloudShadow,
        nearCloudAlpha = nearCloudAlpha,
        starVisibility = starVisibility,
        moonVisibility = moonVisibility,
        readabilityScrimColor = scrimColor,
        readabilityScrimAlpha = readabilityScrimAlpha,
    )
}

object ProceduralSkyNoise {

    private fun hash2(ix: Int, iy: Int, seed: Int): Float {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF) / 2147483647.0f
    }

    private fun positiveMod(value: Int, period: Int): Int {
        val m = value % period
        return if (m < 0) m + period else m
    }

    /**
     * Horizontally and vertically tileable periodic 2D value noise over [0..periodX) x [0..periodY).
     */
    fun periodicValueNoise(
        x: Float,
        y: Float,
        periodX: Int,
        periodY: Int,
        seed: Int,
    ): Float {
        val fx = floor(x.toDouble()).toInt()
        val fy = floor(y.toDouble()).toInt()
        val tx = x - fx
        val ty = y - fy

        val ux = tx * tx * (3f - 2f * tx)
        val uy = ty * ty * (3f - 2f * ty)

        val ix0 = positiveMod(fx, periodX)
        val ix1 = positiveMod(fx + 1, periodX)
        val iy0 = positiveMod(fy, periodY)
        val iy1 = positiveMod(fy + 1, periodY)

        val n00 = hash2(ix0, iy0, seed)
        val n10 = hash2(ix1, iy0, seed)
        val n01 = hash2(ix0, iy1, seed)
        val n11 = hash2(ix1, iy1, seed)

        val nx0 = n00 + (n10 - n00) * ux
        val nx1 = n01 + (n11 - n01) * ux
        return nx0 + (nx1 - nx0) * uy
    }

    /**
     * Multi-octave periodic fBm over normalized u, v in [0, 1).
     */
    fun periodicFbm(
        u: Float,
        v: Float,
        basePeriodX: Int,
        basePeriodY: Int,
        octaves: Int,
        seed: Int,
    ): Float {
        var sum = 0f
        var amp = 0.52f
        var norm = 0f
        var freqScale = 1
        for (i in 0 until octaves) {
            val px = basePeriodX * freqScale
            val py = basePeriodY * freqScale
            sum += amp * periodicValueNoise(u * px, v * py, px, py, seed + i * 101)
            norm += amp
            amp *= 0.5f
            freqScale *= 2
        }
        return if (norm > 0f) sum / norm else 0f
    }

    data class CloudSample(
        val density: Float,
        val litFactor: Float,
    )

    /**
     * Computes lighting-independent cloud density + directional self-shadow illumination factor
     * at normalized tile coordinates (u, v) in [0, 1).
     */
    fun sampleVolumetricCloud(
        u: Float,
        v: Float,
        seed: Int,
        isNearLayer: Boolean,
    ): CloudSample {
        val baseX = if (isNearLayer) 5 else 4
        val baseY = if (isNearLayer) 3 else 3
        val octaves = if (isNearLayer) 5 else 4

        val warpU = periodicFbm(u + 0.13f, v + 0.27f, baseX, baseY, 3, seed + 17) - 0.5f
        val warpV = periodicFbm(u + 0.41f, v + 0.09f, baseX, baseY, 3, seed + 53) - 0.5f

        val warpedU = u + warpU * (if (isNearLayer) 0.11f else 0.08f)
        val warpedV = v + warpV * (if (isNearLayer) 0.08f else 0.06f)

        val baseNoise = periodicFbm(warpedU, warpedV, baseX, baseY, octaves, seed)
        val detailNoise = periodicFbm(u * 1.5f + 0.2f, v * 1.5f + 0.1f, baseX * 2, baseY * 2, 3, seed + 211)
        val rawField = baseNoise * 0.80f + detailNoise * 0.20f

        // Vertical atmospheric cloud distribution: softly fades near very top & bottom edges of tile
        val heightEnvelope = sin(v.coerceIn(0f, 1f) * PI).toFloat().let { sqrt(it.coerceAtLeast(0f)) }
        val threshold = if (isNearLayer) 0.45f else 0.43f
        val ceiling = if (isNearLayer) 0.78f else 0.76f
        val density = smoothstep(threshold, ceiling, rawField) * (0.35f + 0.65f * heightEnvelope)

        // Directional self-shadow approximation toward upper-left indirect light source
        val lightStepU = -0.018f
        val lightStepV = -0.024f
        val dLight = periodicFbm(warpedU + lightStepU, warpedV + lightStepV, baseX, baseY, 3, seed)
        val selfShadowGradient = (baseNoise - dLight) * 4.2f
        val verticalLit = (1f - v) * 0.22f
        val litFactor = (0.50f + selfShadowGradient + verticalLit).coerceIn(0.05f, 0.98f)

        return CloudSample(density = density.coerceIn(0f, 1f), litFactor = litFactor)
    }

    fun generateStars(seed: Int, count: Int = 38): List<SkyStarSpec> {
        return List(count) { idx ->
            val x = (0.04f + 0.92f * hash2(idx, 11, seed + 701)).coerceIn(0.02f, 0.98f)
            // Keep stars naturally biased toward the upper sky, sparse near horizon
            val yRand = hash2(idx, 23, seed + 709)
            val y = (0.03f + 0.50f * (yRand * yRand)).coerceIn(0.02f, 0.56f)
            val radius = 0.75f + 1.05f * hash2(idx, 37, seed + 719)
            val alpha = 0.22f + 0.52f * hash2(idx, 49, seed + 727)
            val speed = 0.45f + 0.85f * hash2(idx, 61, seed + 733)
            val phase = (hash2(idx, 79, seed + 739) * 2.0 * PI).toFloat()
            SkyStarSpec(
                xFraction = x,
                yFraction = y,
                radiusDp = radius,
                baseAlpha = alpha,
                twinkleSpeed = speed,
                twinklePhase = phase,
            )
        }
    }
}
