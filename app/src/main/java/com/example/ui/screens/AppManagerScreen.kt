package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.InstalledAppInfo
import com.example.model.SavedApkItem
import com.example.ui.components.FileTypeIcon
import com.example.ui.components.SheetActionRow
import com.example.ui.theme.DangerRed
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.NotoSansArabicFontFamily
import com.example.ui.theme.RobotoFontFamily
import com.example.util.FileFormatters
import com.example.viewmodel.AppSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerScreen(
    userApps: List<InstalledAppInfo>,
    systemApps: List<InstalledAppInfo>,
    savedApks: List<SavedApkItem>,
    isLoading: Boolean,
    selectedTab: Int,
    searchQuery: String,
    sortOption: AppSortOption,
    selectedPackages: Set<String>,
    onTabChange: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (AppSortOption) -> Unit,
    onTogglePackageSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onExportApk: (InstalledAppInfo) -> Unit,
    onExportSelectedApks: () -> Unit,
    onDeleteSavedApk: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    var isSearchOpen by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var sheetApp by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val filteredAndSortedApps = remember(userApps, systemApps, selectedTab, searchQuery, sortOption) {
        val base = if (selectedTab == 0) userApps else systemApps
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        val filtered = if (q.isEmpty()) base else {
            base.filter {
                it.appName.lowercase(Locale.ROOT).contains(q) ||
                    it.packageName.lowercase(Locale.ROOT).contains(q)
            }
        }
        when (sortOption) {
            AppSortOption.NAME -> filtered.sortedBy { it.appName.lowercase(Locale.ROOT) }
            AppSortOption.SIZE -> filtered.sortedByDescending { it.sizeBytes }
            AppSortOption.UPDATED -> filtered.sortedByDescending { it.lastUpdateTime }
        }
    }

    val filteredApks = remember(savedApks, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) savedApks else {
            savedApks.filter {
                it.appName.lowercase(Locale.ROOT).contains(q) ||
                    it.fileItem.name.lowercase(Locale.ROOT).contains(q)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.background),
    ) {
        Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    selectedPackages.isNotEmpty() -> {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_close_selection))
                        }
                        Text(
                            text = "تم تحديد ${selectedPackages.size}",
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = onExportSelectedApks,
                            colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("تصدير APK", fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                        }
                    }

                    isSearchOpen -> {
                        IconButton(onClick = {
                            isSearchOpen = false
                            onSearchChange("")
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_back))
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = "بحث في التطبيقات…",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontFamily = NotoSansArabicFontFamily,
                                    fontSize = 14.sp,
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = onSearchChange,
                                singleLine = true,
                                textStyle = TextStyle(color = Color.White, fontFamily = NotoSansArabicFontFamily, fontSize = 14.sp),
                                cursorBrush = SolidColor(Color.White),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    else -> {
                        Text(
                            text = "إدارة التطبيقات",
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 19.sp,
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        IconButton(onClick = { isSearchOpen = true }) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "ترتيب")
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                AppSortOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                opt.labelAr,
                                                fontFamily = NotoSansArabicFontFamily,
                                                fontWeight = if (opt == sortOption) FontWeight.Bold else FontWeight.Normal,
                                            )
                                        },
                                        onClick = {
                                            showSortMenu = false
                                            onSortChange(opt)
                                        },
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "تحديث")
                        }
                    }
                }
            }
        }

        // 3 Pill Tabs: User Apps / System Apps / Saved APKs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(appColors.listSurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppTabChip(
                label = "${stringResource(R.string.apps_user_tab)} (${userApps.size})",
                selected = selectedTab == 0,
                onClick = { onTabChange(0) },
                modifier = Modifier.weight(1f),
            )
            AppTabChip(
                label = "${stringResource(R.string.apps_system_tab)} (${systemApps.size})",
                selected = selectedTab == 1,
                onClick = { onTabChange(1) },
                modifier = Modifier.weight(1f),
            )
            AppTabChip(
                label = "${stringResource(R.string.apps_apk_tab)} (${savedApks.size})",
                selected = selectedTab == 2,
                onClick = { onTabChange(2) },
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(appColors.listSurface),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = appColors.activeAccent,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (selectedTab == 2) {
                if (filteredApks.isEmpty()) {
                    Text(
                        text = "لا توجد ملفات APK محفوظة",
                        fontFamily = NotoSansArabicFontFamily,
                        color = appColors.textSecondary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filteredApks, key = { it.fileItem.path }) { apk ->
                            SavedApkRow(
                                apk = apk,
                                onShare = { FileFormatters.shareFiles(context, listOf(File(apk.fileItem.path))) },
                                onOpen = { FileFormatters.openFileExternally(context, File(apk.fileItem.path)) },
                                onDelete = { onDeleteSavedApk(apk.fileItem.path) },
                            )
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(filteredAndSortedApps, key = { it.packageName }) { app ->
                        val isSelected = selectedPackages.contains(app.packageName)
                        InstalledAppRow(
                            app = app,
                            isSelected = isSelected,
                            isSelectionMode = selectedPackages.isNotEmpty(),
                            onClick = {
                                if (selectedPackages.isNotEmpty()) {
                                    onTogglePackageSelection(app.packageName)
                                } else {
                                    sheetApp = app
                                }
                            },
                            onLongClick = { onTogglePackageSelection(app.packageName) },
                            onMoreClick = { sheetApp = app },
                        )
                    }
                }
            }
        }
    }

    sheetApp?.let { app ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetApp = null },
            sheetState = sheetState,
            containerColor = appColors.listSurface,
            contentColor = appColors.textPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppPackageIcon(packageName = app.packageName, sizeDp = 44)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.appName,
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = appColors.textPrimary,
                        )
                        Text(
                            text = "${app.packageName} • v${app.versionName}",
                            fontFamily = RobotoFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

                SheetActionRow(
                    icon = Icons.Rounded.Download,
                    label = stringResource(R.string.app_export_apk),
                    highlighted = true,
                ) {
                    sheetApp = null
                    onExportApk(app)
                }
                SheetActionRow(Icons.Rounded.Info, stringResource(R.string.app_info)) {
                    sheetApp = null
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", app.packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                SheetActionRow(Icons.Rounded.OpenInNew, stringResource(R.string.app_open)) {
                    sheetApp = null
                    val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                    }
                }
                if (!app.isSystemApp) {
                    SheetActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        label = stringResource(R.string.app_uninstall),
                        iconTint = DangerRed,
                        labelColor = DangerRed,
                    ) {
                        sheetApp = null
                        val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                            data = Uri.parse("package:${app.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(uninstallIntent)
                    }
                }
                SheetActionRow(Icons.Rounded.Share, stringResource(R.string.app_share_details)) {
                    sheetApp = null
                    val shareText = "${app.appName}\nPackage: ${app.packageName}\nVersion: ${app.versionName}\nSize: ${FileFormatters.formatSize(app.sizeBytes)}"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    context.startActivity(Intent.createChooser(sendIntent, "مشاركة تفاصيل التطبيق").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
        }
    }
}

@Composable
private fun AppTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) appColors.activeAccent else appColors.background)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = NotoSansArabicFontFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 11.5.sp,
            color = if (selected) Color.White else appColors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InstalledAppRow(
    app: InstalledAppInfo,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
) {
    val appColors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 66.dp)
                .background(if (isSelected) appColors.selectionBg else appColors.listSurface)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(checkedColor = appColors.activeAccent),
                )
            }
            AppPackageIcon(packageName = app.packageName, sizeDp = 42)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${app.versionName}  |  ${FileFormatters.formatSize(app.sizeBytes)}",
                    fontFamily = RobotoFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                )
                Text(
                    text = app.packageName,
                    fontFamily = RobotoFontFamily,
                    fontSize = 11.sp,
                    color = appColors.textSecondary.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isSelectionMode) {
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_options),
                        tint = appColors.textSecondary,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}

@Composable
private fun SavedApkRow(
    apk: SavedApkItem,
    onShare: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val appColors = LocalAppColors.current
    var showMenu by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClick = onOpen)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeIcon(item = apk.fileItem, size = 40.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = apk.appName,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${apk.versionName}  |  ${FileFormatters.formatSize(apk.fileItem.sizeBytes)}",
                    fontFamily = RobotoFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                )
                Text(
                    text = apk.fileItem.name,
                    fontFamily = RobotoFontFamily,
                    fontSize = 11.sp,
                    color = appColors.textSecondary.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.cd_more_options), tint = appColors.textSecondary)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_open), fontFamily = NotoSansArabicFontFamily) },
                        onClick = { showMenu = false; onOpen() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_share), fontFamily = NotoSansArabicFontFamily) },
                        onClick = { showMenu = false; onShare() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), fontFamily = NotoSansArabicFontFamily, color = DangerRed) },
                        onClick = { showMenu = false; onDelete() },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}

@Composable
fun AppPackageIcon(packageName: String, sizeDp: Int) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = packageName) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawableToBitmap(drawable)
            }.getOrNull()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = packageName,
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(LocalAppColors.current.selectionBg),
        )
    }
}

private fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val width = drawable.intrinsicWidth.coerceAtLeast(96)
    val height = drawable.intrinsicHeight.coerceAtLeast(96)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}
