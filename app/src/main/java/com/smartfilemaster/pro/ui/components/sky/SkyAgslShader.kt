package com.smartfilemaster.pro.ui.components.sky

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush

/**
 * Hardware-accelerated AGSL fragment shader for Android 13+ (API 33+).
 * Uses horizontally periodic 2D fBm + domain warping so cloud geometry and motion
 * remain 100% continuous across daylight/nighttime theme transitions with zero loops or seams.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object SkyAgslShader {

    private const val AGSL_SOURCE = """
        uniform float2 uResolution;
        uniform float uTime;
        uniform float uNight;
        uniform float uIntensity;
        uniform float uSeed;

        uniform float4 uSkyZenith;
        uniform float4 uSkyMid;
        uniform float4 uSkyHorizon;
        uniform float4 uGlowColor;
        uniform float uGlowAlpha;

        uniform float4 uFarHighlight;
        uniform float4 uFarShadow;
        uniform float uFarAlpha;

        uniform float4 uNearHighlight;
        uniform float4 uNearShadow;
        uniform float uNearAlpha;

        uniform float uStarVis;
        uniform float uMoonVis;
        uniform float4 uScrimColor;
        uniform float uScrimAlpha;

        float hash21(float2 p, float seed) {
            float2 q = fract(p * float2(0.1031, 0.1030) + float2(seed * 0.00017, seed * 0.00031));
            q += dot(q, q.yx + 33.33);
            return fract((q.x + q.y) * q.x);
        }

        float periodicNoise(float2 p, float periodX, float seed) {
            float2 i = floor(p);
            float2 f = fract(p);
            float2 u = f * f * (3.0 - 2.0 * f);

            float x0 = mod(i.x, periodX);
            float x1 = mod(i.x + 1.0, periodX);

            float a = hash21(float2(x0, i.y), seed);
            float b = hash21(float2(x1, i.y), seed);
            float c = hash21(float2(x0, i.y + 1.0), seed);
            float d = hash21(float2(x1, i.y + 1.0), seed);

            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float fbm4(float2 p, float periodX, float seed) {
            float value = 0.0;
            float amp = 0.52;
            float norm = 0.0;
            float px = periodX;
            for (int i = 0; i < 4; i++) {
                value += amp * periodicNoise(p * float(1 << i), px, seed + float(i) * 19.0);
                norm += amp;
                amp *= 0.5;
                px *= 2.0;
            }
            return value / norm;
        }

        half4 main(float2 fragCoord) {
            float2 res = max(uResolution, float2(1.0, 1.0));
            float2 uv = fragCoord / res;
            float aspect = res.x / res.y;

            // 1. Multi-stop vertical atmospheric sky gradient
            float3 sky = mix(uSkyZenith.rgb, uSkyMid.rgb, smoothstep(0.0, 0.54, uv.y));
            sky = mix(sky, uSkyHorizon.rgb, smoothstep(0.42, 1.0, uv.y));

            // 2. Soft indirect atmospheric scatter (upper-left illumination without sharp sun disc)
            float2 glowCenter = float2(0.18, 0.22);
            float2 glowDelta = float2((uv.x - glowCenter.x) * aspect, uv.y - glowCenter.y);
            float glowDist = length(glowDelta);
            float indirectGlow = exp(-glowDist * 2.15) * uGlowAlpha;
            sky += uGlowColor.rgb * indirectGlow;

            // Prepare aspect-corrected periodic UVs so cloud shapes keep natural proportions on phones & tablets
            float2 pFar = float2((uv.x * aspect * 0.55 + uTime * 0.0026) * 4.0, uv.y * 2.6 + 0.35);
            float2 pCirrus = float2((uv.x * aspect * 0.65 + uTime * 0.0038) * 5.0, uv.y * 5.5 + 1.7);
            float2 pNear = float2((uv.x * aspect * 0.50 + uTime * 0.0054) * 4.0, uv.y * 2.8 + 0.15);

            // High wispy cirrus streaks
            float cirrusWarp = fbm4(pCirrus + float2(2.3, 0.7), 5.0, uSeed + 31.0);
            float cirrusField = fbm4(float2(pCirrus.x + cirrusWarp * 1.1, pCirrus.y * 1.6), 5.0, uSeed + 67.0);
            float cirrusDensity = smoothstep(0.56, 0.84, cirrusField) * smoothstep(0.75, 0.08, uv.y) * 0.28 * uFarAlpha;

            // Distant volumetric cloud layer
            float farWarp = fbm4(pFar + float2(1.4, 2.1), 4.0, uSeed + 11.0) - 0.5;
            float2 pFarW = pFar + float2(farWarp * 0.65, farWarp * 0.40);
            float farBase = fbm4(pFarW, 4.0, uSeed + 101.0);
            float farLightSample = fbm4(pFarW + float2(-0.14, -0.18), 4.0, uSeed + 101.0);
            float farLit = clamp(0.52 + (farBase - farLightSample) * 4.0 + (1.0 - uv.y) * 0.18, 0.06, 0.98);
            float farEnv = smoothstep(0.02, 0.22, uv.y) * smoothstep(0.98, 0.36, uv.y);
            float farDensity = smoothstep(0.45, 0.77, farBase) * (0.42 + 0.58 * farEnv) * uFarAlpha;

            // Near volumetric cumulus layer
            float nearWarpX = fbm4(pNear + float2(0.7, 3.1), 4.0, uSeed + 203.0) - 0.5;
            float nearWarpY = fbm4(pNear + float2(2.9, 1.3), 4.0, uSeed + 239.0) - 0.5;
            float2 pNearW = pNear + float2(nearWarpX * 0.82, nearWarpY * 0.52);
            float nearBase = fbm4(pNearW, 4.0, uSeed + 307.0);
            float nearLightSample = fbm4(pNearW + float2(-0.16, -0.22), 4.0, uSeed + 307.0);
            float nearLit = clamp(0.50 + (nearBase - nearLightSample) * 4.6 + (1.0 - uv.y) * 0.22, 0.05, 0.99);
            float nearEnv = smoothstep(0.06, 0.30, uv.y) * smoothstep(1.02, 0.25, uv.y);
            float nearDensity = smoothstep(0.46, 0.76, nearBase) * (0.38 + 0.62 * nearEnv) * uNearAlpha;

            float totalCloudOcc = clamp(farDensity * 0.85 + nearDensity + cirrusDensity * 0.5, 0.0, 1.0);

            // 3. Night stars & subtle small crescent moon BEHIND clouds (occluded naturally)
            if (uStarVis > 0.01 && uv.y < 0.62) {
                float2 starGrid = floor(float2(uv.x * aspect * 46.0, uv.y * 46.0));
                float2 starLocal = fract(float2(uv.x * aspect * 46.0, uv.y * 46.0)) - 0.5;
                float starRnd = hash21(starGrid, uSeed + 901.0);
                if (starRnd > 0.945) {
                    float2 starJitter = float2(
                        hash21(starGrid + 13.0, uSeed + 911.0) - 0.5,
                        hash21(starGrid + 29.0, uSeed + 919.0) - 0.5
                    ) * 0.55;
                    float dStar = length(starLocal - starJitter);
                    float twinkle = 0.74 + 0.26 * sin(uTime * (0.9 + starRnd * 1.4) + starRnd * 24.0);
                    float yFade = smoothstep(0.62, 0.08, uv.y);
                    float starAlpha = smoothstep(0.16, 0.02, dStar) * uStarVis * yFade * twinkle * (1.0 - totalCloudOcc * 0.92);
                    sky += float3(0.86, 0.92, 1.0) * starAlpha * 0.68;
                }
            }

            if (uMoonVis > 0.01) {
                float2 moonCenter = float2(0.82, 0.15);
                float2 mDelta = float2((uv.x - moonCenter.x) * aspect, uv.y - moonCenter.y);
                float moonRadius = 0.023;
                float dMoon = length(mDelta);
                float dShadow = length(mDelta - float2(-moonRadius * 0.52, -moonRadius * 0.24));
                float moonDisc = smoothstep(moonRadius, moonRadius - 0.0025, dMoon);
                float moonCut = smoothstep(moonRadius * 0.88, moonRadius * 0.88 - 0.0025, dShadow);
                float crescent = max(moonDisc - moonCut, 0.0);
                float moonHalo = exp(-dMoon * 16.0) * 0.16;
                float cloudMask = (1.0 - totalCloudOcc * 0.88);
                sky += float3(0.84, 0.90, 0.98) * (crescent * 0.52 + moonHalo) * uMoonVis * cloudMask;
            }

            // 4. Composite cirrus, distant clouds, and near volumetric clouds with aerial perspective
            float3 cirrusColor = mix(uFarHighlight.rgb, sky, 0.30);
            sky = mix(sky, cirrusColor, cirrusDensity);

            float3 farColor = mix(uFarShadow.rgb, uFarHighlight.rgb, farLit);
            farColor = mix(farColor, sky, 0.16);
            sky = mix(sky, farColor, farDensity);

            float3 nearColor = mix(uNearShadow.rgb, uNearHighlight.rgb, nearLit);
            nearColor = mix(nearColor, sky, 0.08);
            sky = mix(sky, nearColor, nearDensity);

            // 5. Controlled readability veil
            sky = mix(sky, uScrimColor.rgb, uScrimAlpha);

            return half4(half3(sky), 1.0h);
        }
    """

    @Volatile
    internal var shaderFactoryOverrideForTest: (() -> RuntimeShader?)? = null

    @Volatile
    internal var brushFactoryOverrideForTest: (() -> ShaderBrush)? = null

    fun tryCreateShader(): RuntimeShader? {
        shaderFactoryOverrideForTest?.let { factory ->
            return runCatching { factory() }.getOrNull()
        }
        return runCatching { RuntimeShader(AGSL_SOURCE) }.getOrNull()
    }

    fun updateAndCreateBrush(
        shader: RuntimeShader,
        widthPx: Float,
        heightPx: Float,
        worldTimeSeconds: Float,
        atmosphere: SkyAtmosphereState,
        seed: Int,
    ): ShaderBrush {
        brushFactoryOverrideForTest?.let { return it() }
        shader.setFloatUniform("uResolution", widthPx.coerceAtLeast(1f), heightPx.coerceAtLeast(1f))
        shader.setFloatUniform("uTime", worldTimeSeconds)
        shader.setFloatUniform("uNight", atmosphere.nightProgress)
        shader.setFloatUniform("uIntensity", atmosphere.intensity)
        shader.setFloatUniform("uSeed", seed.toFloat())

        setColorUniform(shader, "uSkyZenith", atmosphere.skyZenith)
        setColorUniform(shader, "uSkyMid", atmosphere.skyMid)
        setColorUniform(shader, "uSkyHorizon", atmosphere.skyHorizon)
        setColorUniform(shader, "uGlowColor", atmosphere.indirectGlowColor)
        shader.setFloatUniform("uGlowAlpha", atmosphere.indirectGlowAlpha)

        setColorUniform(shader, "uFarHighlight", atmosphere.farCloudHighlight)
        setColorUniform(shader, "uFarShadow", atmosphere.farCloudShadow)
        shader.setFloatUniform("uFarAlpha", atmosphere.farCloudAlpha)

        setColorUniform(shader, "uNearHighlight", atmosphere.nearCloudHighlight)
        setColorUniform(shader, "uNearShadow", atmosphere.nearCloudShadow)
        shader.setFloatUniform("uNearAlpha", atmosphere.nearCloudAlpha)

        shader.setFloatUniform("uStarVis", atmosphere.starVisibility)
        shader.setFloatUniform("uMoonVis", atmosphere.moonVisibility)
        setColorUniform(shader, "uScrimColor", atmosphere.readabilityScrimColor)
        shader.setFloatUniform("uScrimAlpha", atmosphere.readabilityScrimAlpha)

        return ShaderBrush(shader)
    }

    private fun setColorUniform(shader: RuntimeShader, name: String, color: Color) {
        shader.setFloatUniform(name, color.red, color.green, color.blue, color.alpha)
    }
}
