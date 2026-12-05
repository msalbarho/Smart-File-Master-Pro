package com.smartfilemaster.pro.ui.components.sky

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun DynamicSkyBackground(
    isDarkTheme: Boolean,
    enabled: Boolean,
    animateClouds: Boolean,
    intensity: Float,
    modifier: Modifier = Modifier,
    sceneConfig: SkySceneConfig = SkySceneConfig(),
    content: @Composable BoxScope.() -> Unit,
) {
    val appColors = LocalAppColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    if (!enabled) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(appColors.background)
                .testTag("solid_default_background"),
        ) {
            content()
        }
        return
    }

    val nightProgress by animateFloatAsState(
        targetValue = if (isDarkTheme) 1f else 0f,
        animationSpec = tween(
            durationMillis = sceneConfig.transitionDurationMs,
            easing = FastOutSlowInEasing,
        ),
        label = "sky_day_night_transition",
    )

    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val systemAnimatorScale = remember(context, isResumed) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrElse { 1f }
    }

    val isLowRamDevice = remember(context) {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrElse { false }
    }

    val shouldAnimate = resolveShouldAnimateSky(
        dynamicSkyEnabled = true,
        skyAnimationEnabled = animateClouds,
        isAppForegroundResumed = isResumed,
        systemAnimatorScale = systemAnimatorScale,
    )

    val clockController = remember { SkyClockController() }
    var worldTimeState by remember { mutableFloatStateOf(clockController.worldTimeSeconds) }
    var frameTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(shouldAnimate) {
        clockController.setPaused(!shouldAnimate)
        if (!shouldAnimate) return@LaunchedEffect
        while (true) {
            withFrameNanos { frameNanos ->
                if (clockController.onFrame(frameNanos, sceneConfig.targetFrameIntervalNanos)) {
                    worldTimeState = clockController.worldTimeSeconds
                    frameTick++
                }
            }
        }
    }

    var shaderFailed by remember { mutableStateOf(false) }

    val agslShader = remember(isLowRamDevice) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isLowRamDevice) {
            SkyAgslShader.tryCreateShader()
        } else {
            null
        }
    }

    val backend = remember(agslShader, isLowRamDevice, shaderFailed) {
        SkyBackendSelector.selectBackend(
            sdkInt = Build.VERSION.SDK_INT,
            runtimeShaderAvailable = agslShader != null && !shaderFailed,
            forceLightweightFallback = isLowRamDevice,
        )
    }

    val cachedTextures by produceState<CachedSkyTextures?>(
        initialValue = null,
        key1 = sceneConfig.sceneSeed,
        key2 = backend,
        key3 = isLowRamDevice,
    ) {
        if (backend == SkyRenderingBackend.PROCEDURAL_CANVAS) {
            value = ProceduralCloudTextureCache.getOrCreate(
                seed = sceneConfig.sceneSeed,
                lightweight = isLowRamDevice,
            )
        }
    }

    val stars = remember(sceneConfig.sceneSeed) {
        ProceduralSkyNoise.generateStars(seed = sceneConfig.sceneSeed)
    }

    val atmosphere = resolveSkyAtmosphere(
        nightProgress = nightProgress,
        intensity = intensity,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("dynamic_sky_background"),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag(
                    if (backend == SkyRenderingBackend.AGSL_SHADER) "sky_backend_agsl"
                    else "sky_backend_canvas"
                ),
        ) {
            val currentWorldTime = worldTimeState
            val unusedTick = frameTick
            if (unusedTick < 0) return@Canvas

            if (!shaderFailed &&
                backend == SkyRenderingBackend.AGSL_SHADER &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                agslShader != null
            ) {
                val drawnWithShader = runCatching {
                    val brush = SkyAgslShader.updateAndCreateBrush(
                        shader = agslShader,
                        widthPx = size.width,
                        heightPx = size.height,
                        worldTimeSeconds = currentWorldTime,
                        atmosphere = atmosphere,
                        seed = sceneConfig.sceneSeed,
                    )
                    drawRect(brush = brush)
                    true
                }.getOrElse {
                    shaderFailed = true
                    false
                }

                if (drawnWithShader) return@Canvas
            }

            drawProceduralCanvasSky(
                atmosphere = atmosphere,
                worldTimeSeconds = currentWorldTime,
                sceneConfig = sceneConfig,
                textures = cachedTextures,
                stars = stars,
            )
        }

        content()
    }
}

/**
 * Lightweight preview renderer for SettingsScreen so it does not spin up a second
 * RuntimeShader, lifecycle observer, or independent animation loop while the root
 * DynamicSkyBackground is already running.
 */
@Composable
fun DynamicSkyPreview(
    isDarkTheme: Boolean,
    enabled: Boolean,
    intensity: Float,
    modifier: Modifier = Modifier,
    sceneConfig: SkySceneConfig = SkySceneConfig(),
    content: @Composable BoxScope.() -> Unit,
) {
    val appColors = LocalAppColors.current
    if (!enabled) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(appColors.background)
                .testTag("solid_default_background_preview"),
        ) {
            content()
        }
        return
    }

    val nightProgress by animateFloatAsState(
        targetValue = if (isDarkTheme) 1f else 0f,
        animationSpec = tween(
            durationMillis = 450,
            easing = FastOutSlowInEasing,
        ),
        label = "sky_preview_day_night",
    )

    val cachedTextures by produceState<CachedSkyTextures?>(
        initialValue = null,
        key1 = sceneConfig.sceneSeed,
    ) {
        value = ProceduralCloudTextureCache.getOrCreate(
            seed = sceneConfig.sceneSeed,
            lightweight = true,
        )
    }

    val stars = remember(sceneConfig.sceneSeed) {
        ProceduralSkyNoise.generateStars(seed = sceneConfig.sceneSeed)
    }

    val atmosphere = resolveSkyAtmosphere(
        nightProgress = nightProgress,
        intensity = intensity,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("dynamic_sky_preview"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawProceduralCanvasSky(
                atmosphere = atmosphere,
                worldTimeSeconds = 18f,
                sceneConfig = sceneConfig,
                textures = cachedTextures,
                stars = stars,
            )
        }
        content()
    }
}

private fun DrawScope.drawProceduralCanvasSky(
    atmosphere: SkyAtmosphereState,
    worldTimeSeconds: Float,
    sceneConfig: SkySceneConfig,
    textures: CachedSkyTextures?,
    stars: List<SkyStarSpec>,
) {
    drawRect(
        brush = Brush.verticalGradient(
            0.0f to atmosphere.skyZenith,
            0.52f to atmosphere.skyMid,
            1.0f to atmosphere.skyHorizon,
        ),
    )

    val glowCenter = Offset(size.width * 0.18f, size.height * 0.20f)
    val glowRadius = (size.maxDimension * 0.78f).coerceAtLeast(1f)
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                atmosphere.indirectGlowColor.copy(alpha = atmosphere.indirectGlowAlpha),
                atmosphere.indirectGlowColor.copy(alpha = atmosphere.indirectGlowAlpha * 0.35f),
                Color.Transparent,
            ),
            center = glowCenter,
            radius = glowRadius,
        ),
    )

    if (atmosphere.starVisibility > 0.01f) {
        stars.forEach { star ->
            val twinkle = 0.74f + 0.26f * sin(worldTimeSeconds * star.twinkleSpeed + star.twinklePhase)
            val alpha = (star.baseAlpha * atmosphere.starVisibility * twinkle * 0.75f).coerceIn(0f, 1f)
            if (alpha > 0.01f) {
                drawCircle(
                    color = Color(0xFFDCE8FA).copy(alpha = alpha),
                    radius = star.radiusDp.dp.toPx(),
                    center = Offset(size.width * star.xFraction, size.height * star.yFraction),
                )
            }
        }
    }

    if (atmosphere.moonVisibility > 0.01f) {
        val moonCenter = Offset(size.width * 0.82f, size.height * 0.15f)
        val moonRadius = (size.minDimension * 0.024f).coerceIn(7.dp.toPx(), 13.dp.toPx())
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFCDE0FA).copy(alpha = 0.18f * atmosphere.moonVisibility),
                    Color.Transparent,
                ),
                center = moonCenter,
                radius = moonRadius * 4.2f,
            ),
            center = moonCenter,
            radius = moonRadius * 4.2f,
        )
        drawCircle(
            color = Color(0xFFDDE9F8).copy(alpha = 0.56f * atmosphere.moonVisibility),
            radius = moonRadius,
            center = moonCenter,
        )
        drawCircle(
            color = atmosphere.skyZenith.copy(alpha = 0.96f),
            radius = moonRadius * 0.88f,
            center = Offset(
                moonCenter.x - moonRadius * 0.52f,
                moonCenter.y - moonRadius * 0.22f,
            ),
        )
    }

    if (textures != null) {
        val farFilter = ColorFilter.colorMatrix(
            ProceduralCloudTextureCache.buildCloudLightingMatrix(
                highlightColor = atmosphere.farCloudHighlight,
                shadowColor = atmosphere.farCloudShadow,
                layerAlpha = atmosphere.farCloudAlpha,
            )
        )
        drawTiledCloudLayer(
            image = textures.farLayer,
            driftOffset = (worldTimeSeconds * sceneConfig.farLayerSpeedNormalized) % 1f,
            verticalStartFraction = 0.04f,
            layerHeightFraction = 0.72f,
            colorFilter = farFilter,
        )

        val nearFilter = ColorFilter.colorMatrix(
            ProceduralCloudTextureCache.buildCloudLightingMatrix(
                highlightColor = atmosphere.nearCloudHighlight,
                shadowColor = atmosphere.nearCloudShadow,
                layerAlpha = atmosphere.nearCloudAlpha,
            )
        )
        drawTiledCloudLayer(
            image = textures.nearLayer,
            driftOffset = (worldTimeSeconds * sceneConfig.nearLayerSpeedNormalized) % 1f,
            verticalStartFraction = 0.14f,
            layerHeightFraction = 0.82f,
            colorFilter = nearFilter,
        )
    }

    if (atmosphere.readabilityScrimAlpha > 0.005f) {
        drawRect(
            color = atmosphere.readabilityScrimColor.copy(alpha = atmosphere.readabilityScrimAlpha),
            blendMode = BlendMode.SrcOver,
        )
    }
}

private fun DrawScope.drawTiledCloudLayer(
    image: androidx.compose.ui.graphics.ImageBitmap,
    driftOffset: Float,
    verticalStartFraction: Float,
    layerHeightFraction: Float,
    colorFilter: ColorFilter,
) {
    val destHeight = (size.height * layerHeightFraction).roundToInt().coerceAtLeast(1)
    val tileAspect = image.width.toFloat() / image.height.toFloat().coerceAtLeast(1f)
    val tileWidth = (destHeight * tileAspect).roundToInt().coerceAtLeast(1)
    val topY = (size.height * verticalStartFraction).roundToInt()

    val normalizedShift = ((driftOffset % 1f) + 1f) % 1f
    var startX = -(normalizedShift * tileWidth).roundToInt()
    val totalWidth = size.width.roundToInt()

    while (startX < totalWidth) {
        drawImage(
            image = image,
            dstOffset = IntOffset(startX, topY),
            dstSize = IntSize(tileWidth, destHeight),
            colorFilter = colorFilter,
        )
        startX += tileWidth
    }
}
