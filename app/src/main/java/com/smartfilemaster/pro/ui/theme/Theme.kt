package com.smartfilemaster.pro.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.ThemeMode

@Immutable
data class AppColors(
    val background: Color,
    val topBar: Color,
    val onTopBar: Color,
    val activeAccent: Color,
    val selectionBg: Color,
    val folderGold: Color,
    val folderGoldDark: Color,
    val listSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val bottomBarBg: Color,
    val contextualBarBg: Color,
    val isDark: Boolean,
)

private val LightAppColors = AppColors(
    background = LightBackground,
    topBar = LightTopBar,
    onTopBar = Color.White,
    activeAccent = LightActive,
    selectionBg = LightSelection,
    folderGold = LightFolderGold,
    folderGoldDark = LightFolderGoldDark,
    listSurface = LightListSurface,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    divider = LightDivider,
    bottomBarBg = Color(0xFFFFFFFF),
    contextualBarBg = LightTopBar,
    isDark = false,
)

private val DarkAppColors = AppColors(
    background = DarkBackground,
    topBar = DarkTopBar,
    onTopBar = Color(0xFFF4F7FB),
    activeAccent = DarkActive,
    selectionBg = DarkSelection,
    folderGold = DarkFolderGold,
    folderGoldDark = DarkFolderGoldDark,
    listSurface = DarkListSurface,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    divider = DarkDivider,
    bottomBarBg = Color(0xFF0E1B2E),
    contextualBarBg = DarkTopBar,
    isDark = true,
)

@Immutable
data class SkySurfaceStyle(
    val isDynamicSkyActive: Boolean,
    val screenBackdrop: Color,
    val listSurface: Color,
    val inactivePaneSurface: Color,
    val headerStripSurface: Color,
    val topBarSurface: Color,
    val bottomBarSurface: Color,
    val selectionSurface: Color,
)

fun resolveSkySurfaceStyle(
    appColors: AppColors,
    dynamicSkyEnabled: Boolean,
    skyIntensity: Float,
): SkySurfaceStyle {
    if (!dynamicSkyEnabled) {
        return SkySurfaceStyle(
            isDynamicSkyActive = false,
            screenBackdrop = appColors.background,
            listSurface = appColors.listSurface,
            inactivePaneSurface = appColors.background,
            headerStripSurface = appColors.background,
            topBarSurface = appColors.topBar,
            bottomBarSurface = appColors.bottomBarBg,
            selectionSurface = appColors.selectionBg,
        )
    }

    val clampedIntensity = AppSettings.clampSkyIntensity(skyIntensity)
    val t = ((clampedIntensity - AppSettings.MIN_SKY_INTENSITY) /
        (AppSettings.MAX_SKY_INTENSITY - AppSettings.MIN_SKY_INTENSITY)).coerceIn(0f, 1f)

    // Keep text readability strong (WCAG AA+) across the entire intensity range:
    // At subtle default (0.38): list alpha ~0.81 (light) / ~0.79 (dark)
    // At maximum (1.0): list alpha ~0.68 (light) / ~0.66 (dark)
    val listAlpha = if (appColors.isDark) {
        0.86f - (t * 0.20f)
    } else {
        0.88f - (t * 0.20f)
    }
    val inactiveAlpha = (listAlpha - 0.05f).coerceAtLeast(0.62f)
    val headerStripAlpha = (listAlpha - 0.04f).coerceAtLeast(0.64f)

    return SkySurfaceStyle(
        isDynamicSkyActive = true,
        screenBackdrop = Color.Transparent,
        listSurface = appColors.listSurface.copy(alpha = listAlpha),
        inactivePaneSurface = appColors.background.copy(alpha = inactiveAlpha),
        headerStripSurface = appColors.background.copy(alpha = headerStripAlpha),
        topBarSurface = appColors.topBar.copy(alpha = 0.92f),
        bottomBarSurface = appColors.bottomBarBg.copy(alpha = 0.91f),
        selectionSurface = appColors.selectionBg.copy(alpha = 0.88f),
    )
}

val LocalAppColors = staticCompositionLocalOf { LightAppColors }
val LocalSkySurfaceStyle = staticCompositionLocalOf {
    resolveSkySurfaceStyle(LightAppColors, dynamicSkyEnabled = false, skyIntensity = AppSettings.DEFAULT_SKY_INTENSITY)
}

private val AppLightColorScheme = lightColorScheme(
    primary = LightActive,
    onPrimary = Color.White,
    primaryContainer = LightSelection,
    onPrimaryContainer = LightTopBar,
    secondary = LightFolderGold,
    onSecondary = Color(0xFF111827),
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightListSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = Color(0xFFEEF2F7),
    onSurfaceVariant = LightTextSecondary,
    outline = LightDivider,
    outlineVariant = LightDivider,
    error = DangerRed,
)

private val AppDarkColorScheme = darkColorScheme(
    primary = DarkActive,
    onPrimary = Color.White,
    primaryContainer = DarkSelection,
    onPrimaryContainer = DarkTextPrimary,
    secondary = DarkFolderGold,
    onSecondary = Color(0xFF0B1728),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkListSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = Color(0xFF1A2D47),
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkDivider,
    outlineVariant = DarkDivider,
    error = Color(0xFFEF4444),
)

@Composable
fun SmartFileMasterTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicSkyEnabled: Boolean = false,
    skyIntensity: Float = AppSettings.DEFAULT_SKY_INTENSITY,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val appColors = if (darkTheme) DarkAppColors else LightAppColors
    val skySurfaceStyle = resolveSkySurfaceStyle(
        appColors = appColors,
        dynamicSkyEnabled = dynamicSkyEnabled,
        skyIntensity = skyIntensity,
    )
    val colorScheme = if (darkTheme) AppDarkColorScheme else AppLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = appColors.topBar.toArgb()
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalAppColors provides appColors,
        LocalSkySurfaceStyle provides skySurfaceStyle,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
