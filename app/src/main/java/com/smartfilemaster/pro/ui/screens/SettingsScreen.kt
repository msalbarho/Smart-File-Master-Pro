package com.smartfilemaster.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.AppSettings
import com.smartfilemaster.pro.model.ThemeMode
import com.smartfilemaster.pro.ui.components.sky.DynamicSkyPreview
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.SuccessGreen
import com.smartfilemaster.pro.util.AppLanguage

@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasAllFilesAccess: Boolean,
    onThemeModeChange: (ThemeMode) -> Unit,
    onToggleDynamicSky: (Boolean) -> Unit,
    onToggleSkyAnimation: (Boolean) -> Unit,
    onSkyIntensityChange: (Float) -> Unit,
    onToggleShowHidden: (Boolean) -> Unit,
    onToggleConfirmDelete: (Boolean) -> Unit,
    onToggleStartDualPane: (Boolean) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    language: AppLanguage = AppLanguage.ARABIC,
    onLanguageChange: (AppLanguage) -> Unit = {},
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skySurfaceStyle.screenBackdrop),
    ) {
        Surface(color = skySurfaceStyle.topBarSurface, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .background(skySurfaceStyle.listSurface),
        ) {
            SectionHeader(stringResource(R.string.setting_language))
            Column(Modifier.selectableGroup()) {
                AppLanguage.entries.forEach { option ->
                    val selected = option == language
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .selectable(selected, role = Role.RadioButton) { onLanguageChange(option) }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(when (option) {
                                AppLanguage.ARABIC -> R.string.setting_language_ar
                                AppLanguage.ENGLISH -> R.string.setting_language_en
                            }),
                            color = appColors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = appColors.activeAccent),
                        )
                    }
                }
            }
            SectionHeader(stringResource(R.string.setting_appearance))
            ThemeMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clickable { onThemeModeChange(mode) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DarkMode,
                        contentDescription = null,
                        tint = appColors.activeAccent,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(when (mode) {
                            ThemeMode.SYSTEM -> R.string.setting_theme_system
                            ThemeMode.LIGHT -> R.string.setting_theme_light
                            ThemeMode.DARK -> R.string.setting_theme_dark
                        }),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 14.5.sp,
                        color = appColors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    RadioButton(
                        selected = settings.themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        colors = RadioButtonDefaults.colors(selectedColor = appColors.activeAccent),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
            }

            SectionHeader(stringResource(R.string.setting_sky_section_title))
            SettingSwitchRow(
                icon = Icons.Rounded.Cloud,
                title = stringResource(R.string.setting_dynamic_sky_title),
                subtitle = stringResource(R.string.setting_dynamic_sky_subtitle),
                checked = settings.dynamicSkyEnabled,
                onCheckedChange = onToggleDynamicSky,
                testTag = "setting_dynamic_sky_switch",
            )
            SettingSwitchRow(
                icon = Icons.Rounded.Animation,
                title = stringResource(R.string.setting_sky_animation_title),
                subtitle = stringResource(R.string.setting_sky_animation_subtitle),
                checked = settings.skyAnimationEnabled,
                onCheckedChange = onToggleSkyAnimation,
                testTag = "setting_sky_animation_switch",
            )

            // Sky Intensity Slider Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("setting_sky_intensity_section"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WbTwilight,
                        contentDescription = null,
                        tint = appColors.activeAccent,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.setting_sky_intensity_title),
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.5.sp,
                            color = appColors.textPrimary,
                        )
                        Text(
                            text = stringResource(R.string.setting_sky_intensity_subtitle),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                        )
                    }
                    androidx.compose.material3.Text(
                        text = "${(settings.skyIntensity * 100).toInt()}%",
                        fontFamily = com.smartfilemaster.pro.ui.theme.RobotoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = appColors.activeAccent,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                androidx.compose.material3.Slider(
                    value = settings.skyIntensity,
                    onValueChange = onSkyIntensityChange,
                    valueRange = AppSettings.MIN_SKY_INTENSITY..AppSettings.MAX_SKY_INTENSITY,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = appColors.activeAccent,
                        activeTrackColor = appColors.activeAccent,
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("setting_sky_intensity_slider"),
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

            // Live Sky Preview Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.setting_sky_preview_label),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                androidx.compose.material3.Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .testTag("setting_sky_preview_card"),
                    color = skySurfaceStyle.listSurface,
                    shadowElevation = 2.dp,
                ) {
                    DynamicSkyPreview(
                        isDarkTheme = appColors.isDark,
                        enabled = settings.dynamicSkyEnabled,
                        intensity = settings.skyIntensity,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            Text(
                                text = if (appColors.isDark) stringResource(R.string.setting_night_preview) else stringResource(R.string.setting_day_preview),
                                fontFamily = NotoSansArabicFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = appColors.textPrimary,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

            SectionHeader(stringResource(R.string.setting_explorer))

            SettingSwitchRow(
                icon = Icons.Rounded.Visibility,
                title = stringResource(R.string.setting_hidden),
                subtitle = stringResource(R.string.setting_hidden_description),
                checked = settings.showHiddenFiles,
                onCheckedChange = onToggleShowHidden,
            )
            SettingSwitchRow(
                icon = Icons.Rounded.DeleteSweep,
                title = stringResource(R.string.setting_confirm_delete),
                subtitle = stringResource(R.string.setting_confirm_delete_description),
                checked = settings.confirmBeforeDelete,
                onCheckedChange = onToggleConfirmDelete,
            )
            SettingSwitchRow(
                icon = Icons.Rounded.ViewColumn,
                title = stringResource(R.string.setting_dual_pane),
                subtitle = stringResource(R.string.setting_dual_pane_description),
                checked = settings.startInDualPane,
                onCheckedChange = onToggleStartDualPane,
            )

            SectionHeader(stringResource(R.string.setting_permissions))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .clickable(onClick = onRequestAllFilesAccess)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderShared,
                    contentDescription = null,
                    tint = if (hasAllFilesAccess) SuccessGreen else appColors.activeAccent,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.setting_file_access),
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 15.sp,
                        color = appColors.textPrimary,
                    )
                    Text(
                        text = if (hasAllFilesAccess) stringResource(R.string.setting_file_access_granted)
                        else stringResource(R.string.setting_file_access_required),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = if (hasAllFilesAccess) SuccessGreen else appColors.textSecondary,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

            SectionHeader(stringResource(R.string.setting_about))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = appColors.activeAccent,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = stringResource(R.string.setting_app_subtitle),
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = appColors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.setting_app_description),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = appColors.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    Text(
        text = title,
        fontFamily = NotoSansArabicFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        color = appColors.activeAccent,
        modifier = Modifier
            .fillMaxWidth()
            .background(skySurfaceStyle.headerStripSurface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null,
) {
    val appColors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .let { if (testTag != null) it.testTag(testTag) else it },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = appColors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.5.sp,
                    color = appColors.textPrimary,
                )
                Text(
                    text = subtitle,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                    checkedTrackColor = appColors.activeAccent,
                ),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}
