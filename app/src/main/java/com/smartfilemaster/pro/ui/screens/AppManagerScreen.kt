package com.smartfilemaster.pro.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.ApkExportProgress
import com.smartfilemaster.pro.model.ApkExportResult
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.SavedApkItem
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.components.SheetActionRow
import com.smartfilemaster.pro.ui.theme.BadgeApkGreen
import com.smartfilemaster.pro.ui.theme.DangerRed
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.ui.theme.SuccessGreen
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.SAVED_APKS_TAB
import com.smartfilemaster.pro.viewmodel.AppManagerViewModel
import com.smartfilemaster.pro.viewmodel.AppSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private object AppIconMemoryCache {
    private val cache = object : LruCache<String, Bitmap>(96) {}
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerScreen(
    userApps: List<InstalledAppInfo>,
    savedApks: List<SavedApkItem>,
    isLoading: Boolean,
    selectedTab: Int,
    searchQuery: String,
    sortOption: AppSortOption,
    selectedPackages: Set<String>,
    exportDirectoryPath: String = "",
    exportProgress: ApkExportProgress? = null,
    lastExportResult: ApkExportResult? = null,
    storageRoots: List<StorageRoot> = emptyList(),
    paneAPath: String = "",
    paneBPath: String = "",
    onListSubfolders: suspend (String) -> List<FileItem> = { emptyList() },
    onTabChange: (Int) -> Unit,
    onSearchChange: (String) -> Unit,
    onSortChange: (AppSortOption) -> Unit,
    onTogglePackageSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onSelectExportDirectory: (String) -> Unit = {},
    onResetDefaultExportDirectory: () -> Unit = {},
    onExportApk: (InstalledAppInfo) -> Unit,
    onExportSelectedApks: () -> Unit,
    onCancelExport: () -> Unit = {},
    onDismissExportResult: () -> Unit = {},
    onDeleteSavedApk: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current

    var isSearchOpen by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showDirectoryPicker by remember { mutableStateOf(false) }
    var sheetApp by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val filteredAndSortedApps = remember(userApps, searchQuery, sortOption) {
        AppManagerViewModel.filterAndSortApps(
            userApps = userApps,
            searchQuery = searchQuery,
            sortOption = sortOption,
        )
    }

    val filteredApks = remember(savedApks, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) savedApks else {
            savedApks.filter {
                it.appName.lowercase(Locale.ROOT).contains(q) ||
                    it.fileItem.name.lowercase(Locale.ROOT).contains(q) ||
                    it.packageName.lowercase(Locale.ROOT).contains(q)
            }
        }
    }

    val showSavedApks = selectedTab == SAVED_APKS_TAB

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        Surface(color = skySurfaceStyle.topBarSurface, contentColor = appColors.onTopBar) {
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
                            text = stringResource(R.string.ui_selection_count, selectedPackages.size),
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = onExportSelectedApks,
                            colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                            modifier = Modifier
                                .height(36.dp)
                                .testTag("btn_export_selected_apks"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.ui_export_packages), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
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
                                    text = stringResource(R.string.ui_search_packages),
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_search_input"),
                            )
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(if (showSavedApks) R.string.apps_apk_tab else R.string.device_installed_apps),
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 19.sp,
                            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        )
                        IconButton(
                            onClick = { isSearchOpen = true },
                            modifier = Modifier.testTag("btn_app_search"),
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search))
                        }
                        Box {
                            IconButton(
                                onClick = { showSortMenu = true },
                                modifier = Modifier.testTag("btn_app_sort"),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = stringResource(R.string.ui_sort))
                            }
                            DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                AppSortOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                stringResource(when (opt) {
                                                    AppSortOption.NAME -> R.string.ui_name
                                                    AppSortOption.SIZE -> R.string.ui_size
                                                    AppSortOption.INSTALLED -> R.string.ui_app_installed
                                                    AppSortOption.UPDATED -> R.string.ui_app_updated
                                                }),
                                                fontFamily = NotoSansArabicFontFamily,
                                                fontWeight = if (opt == sortOption) FontWeight.Bold else FontWeight.Normal,
                                            )
                                        },
                                        onClick = {
                                            showSortMenu = false
                                            onSortChange(opt)
                                        },
                                        modifier = Modifier.testTag("app_sort_${opt.name.lowercase(Locale.ROOT)}"),
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onTabChange(if (showSavedApks) 0 else SAVED_APKS_TAB) },
                            modifier = Modifier.testTag("app_tab_saved"),
                        ) {
                            Icon(
                                if (showSavedApks) Icons.Rounded.Android else Icons.Rounded.FolderOpen,
                                contentDescription = stringResource(
                                    if (showSavedApks) R.string.device_installed_apps else R.string.apps_apk_tab,
                                ),
                            )
                        }
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("btn_app_refresh"),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.ui_refresh))
                        }
                    }
                }
            }
        }

        // Export Destination Strip
        if (exportDirectoryPath.isNotBlank()) {
            val exportFolderName = remember(exportDirectoryPath) {
                File(exportDirectoryPath).name.ifBlank { exportDirectoryPath }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(skySurfaceStyle.headerStripSurface)
                    .clickable { showDirectoryPicker = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("export_dir_strip"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.smartfilemaster.pro.ui.components.GoldenFolderIcon(
                    folderName = exportFolderName,
                    goldColor = appColors.folderGold,
                    goldDarkColor = appColors.folderGoldDark,
                    isOpen = true,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${stringResource(R.string.app_export_folder_label)} $exportFolderName",
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 11.5.sp,
                    color = appColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.app_choose_export_folder),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.5.sp,
                    color = appColors.activeAccent,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(skySurfaceStyle.listSurface),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = appColors.activeAccent,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (showSavedApks) {
                if (filteredApks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ui_no_saved_packages),
                        fontFamily = NotoSansArabicFontFamily,
                        color = appColors.textSecondary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(filteredApks, key = { it.fileItem.path }) { apk ->
                            SavedApkRow(
                                apk = apk,
                                onShare = {
                                    val shared = FileFormatters.shareFiles(context, listOf(File(apk.fileItem.path)))
                                    if (!shared) {
                                        Toast.makeText(context, context.getString(R.string.ui_share_missing), Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onOpen = {
                                    val opened = FileFormatters.openFileExternally(context, File(apk.fileItem.path))
                                    if (!opened) {
                                        Toast.makeText(context, context.getString(R.string.ui_no_installer), Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDelete = { onDeleteSavedApk(apk.fileItem.path) },
                            )
                        }
                    }
                }
            } else {
                if (filteredAndSortedApps.isEmpty()) {
                    Text(
                        text = stringResource(R.string.ui_no_matching_apps),
                        fontFamily = NotoSansArabicFontFamily,
                        color = appColors.textSecondary,
                        modifier = Modifier.align(Alignment.Center),
                    )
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
                                    } else if (!launchInstalledApplication(context, app.packageName)) {
                                        Toast.makeText(context, R.string.app_not_launchable, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onLongClick = { sheetApp = app },
                                onMoreClick = { sheetApp = app },
                            )
                        }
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
                    AppPackageIcon(packageName = app.packageName, cacheKeySuffix = app.lastUpdateTime.toString(), sizeDp = 44)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.appName,
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = appColors.textPrimary,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                        Text(
                            text = "${app.packageName} • v${app.versionName} (${app.versionCode})",
                            fontFamily = RobotoFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                        )
                        val splitText = if (app.isSplitApp) {
                            stringResource(R.string.ui_export_split_detail, app.apkComponentCount)
                        } else {
                            stringResource(R.string.ui_export_single_detail, FileFormatters.formatSize(app.sizeBytes))
                        }
                        Text(
                            text = splitText,
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 11.5.sp,
                            color = if (app.isSplitApp) appColors.activeAccent else appColors.textSecondary,
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

                SheetActionRow(
                    icon = Icons.Rounded.Download,
                    label = if (app.isSplitApp) stringResource(R.string.app_export_split_bundle) else stringResource(R.string.app_export_apk),
                    highlighted = true,
                ) {
                    sheetApp = null
                    onExportApk(app)
                }
                SheetActionRow(Icons.Rounded.CheckCircle, stringResource(R.string.device_app_multi)) {
                    sheetApp = null
                    onTogglePackageSelection(app.packageName)
                }
                SheetActionRow(Icons.Rounded.Info, stringResource(R.string.app_info)) {
                    sheetApp = null
                    runCatching {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", app.packageName, null)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                }
                if (app.isLaunchable) {
                    SheetActionRow(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.app_open)) {
                        sheetApp = null
                        if (!launchInstalledApplication(context, app.packageName)) {
                            Toast.makeText(context, R.string.app_not_launchable, Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    SheetActionRow(
                        icon = Icons.AutoMirrored.Rounded.OpenInNew,
                        label = stringResource(R.string.app_not_launchable),
                        iconTint = appColors.textSecondary.copy(alpha = 0.5f),
                        labelColor = appColors.textSecondary.copy(alpha = 0.6f),
                    ) {
                        sheetApp = null
                        Toast.makeText(context, context.getString(R.string.app_not_launchable), Toast.LENGTH_SHORT).show()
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
                        runCatching {
                            val uninstallIntent = Intent(Intent.ACTION_DELETE).apply {
                                data = Uri.parse("package:${app.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(uninstallIntent)
                        }
                    }
                }
                SheetActionRow(Icons.Rounded.Share, stringResource(R.string.app_share_details)) {
                    sheetApp = null
                    val localized = com.smartfilemaster.pro.util.AppLanguage.localizedContext(context)
                    val shareText = buildString {
                        appendLine(app.appName)
                        appendLine(localized.getString(R.string.app_share_package, app.packageName))
                        appendLine(localized.getString(R.string.app_share_version, app.versionName, app.versionCode))
                        appendLine(localized.getString(R.string.app_share_size, FileFormatters.formatSize(app.sizeBytes)))
                        if (app.firstInstallTime > 0L) {
                            appendLine(localized.getString(R.string.app_share_installed, FileFormatters.formatDate(app.firstInstallTime)))
                        }
                        append(localized.getString(R.string.app_share_updated, FileFormatters.formatDate(app.lastUpdateTime)))
                    }
                    runCatching {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, localized.getString(R.string.ui_share_app_details)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    }
                }
            }
        }
    }

    if (showDirectoryPicker) {
        ExportDirectoryPickerDialog(
            currentPath = exportDirectoryPath,
            storageRoots = storageRoots,
            paneAPath = paneAPath,
            paneBPath = paneBPath,
            onListSubfolders = onListSubfolders,
            onSelectDirectory = { chosen ->
                showDirectoryPicker = false
                onSelectExportDirectory(chosen)
            },
            onResetDefault = {
                showDirectoryPicker = false
                onResetDefaultExportDirectory()
            },
            onDismiss = { showDirectoryPicker = false },
        )
    }

    exportProgress?.let { progress ->
        AlertDialog(
            onDismissRequest = {},
            containerColor = appColors.listSurface,
            title = {
                Text(
                    text = if (progress.isSplitArchive) stringResource(R.string.ui_export_split_progress) else stringResource(R.string.ui_export_apk_progress),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = appColors.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${progress.currentAppName} (${progress.currentIndex}/${progress.totalApps})",
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = appColors.textPrimary,
                    )
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        color = appColors.activeAccent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${FileFormatters.formatSize(progress.bytesCopied)} / ${FileFormatters.formatSize(progress.totalBytes)}",
                        fontFamily = RobotoFontFamily,
                        fontSize = 12.sp,
                        color = appColors.textSecondary,
                    )
                    Text(
                        text = progress.destinationDir,
                        fontFamily = RobotoFontFamily,
                        fontSize = 11.sp,
                        color = appColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onCancelExport,
                    modifier = Modifier.testTag("btn_cancel_apk_export"),
                ) {
                    Text(stringResource(R.string.action_cancel), color = DangerRed, fontFamily = NotoSansArabicFontFamily)
                }
            },
        )
    }

    lastExportResult?.let { result ->
        AlertDialog(
            onDismissRequest = onDismissExportResult,
            containerColor = appColors.listSurface,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = SuccessGreen,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.app_export_complete_title),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = appColors.textPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.ui_export_result, result.exportedFiles.size),
                        fontFamily = NotoSansArabicFontFamily,
                        color = appColors.textPrimary,
                    )
                    Text(
                        text = result.destinationDir,
                        fontFamily = RobotoFontFamily,
                        fontSize = 12.sp,
                        color = appColors.activeAccent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                    )
                    result.exportedFiles.take(3).forEach { fileItem ->
                        Text(
                            text = "• ${fileItem.name} (${FileFormatters.formatSize(fileItem.sizeBytes)})",
                            fontFamily = RobotoFontFamily,
                            fontSize = 11.5.sp,
                            color = appColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                    }
                    if (result.hasSplitArchives) {
                        Text(
                            text = stringResource(R.string.ui_export_split_note),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 11.5.sp,
                            color = appColors.textSecondary,
                        )
                    }
                    if (result.failedApps.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.ui_export_failed, result.failedApps.joinToString(", ")),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 11.5.sp,
                            color = DangerRed,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val files = result.exportedFiles.map { File(it.path) }
                        FileFormatters.shareFiles(context, files)
                        onDismissExportResult()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.testTag("btn_share_exported_apk"),
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.app_export_share_now), fontFamily = NotoSansArabicFontFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissExportResult) {
                    Text(stringResource(R.string.ui_ok), fontFamily = NotoSansArabicFontFamily, color = appColors.textSecondary)
                }
            },
        )
    }
}

@Composable
internal fun ExportDirectoryPickerDialog(
    currentPath: String,
    storageRoots: List<StorageRoot>,
    paneAPath: String,
    paneBPath: String,
    onListSubfolders: suspend (String) -> List<FileItem>,
    onSelectDirectory: (String) -> Unit,
    onResetDefault: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val appColors = LocalAppColors.current
    var browsingPath by remember(currentPath, storageRoots) {
        mutableStateOf(
            currentPath.takeIf { it.isNotBlank() }
                ?: storageRoots.firstOrNull()?.path
                ?: ""
        )
    }
    var subfolders by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var writable by remember(browsingPath) { mutableStateOf(false) }
    LaunchedEffect(browsingPath) {
        subfolders = emptyList()
        if (browsingPath.isNotBlank()) {
            writable = withContext(Dispatchers.IO) {
                File(browsingPath).let { it.isDirectory && it.canWrite() }
            }
            subfolders = onListSubfolders(browsingPath)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.ui_choose_package_folder),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.Bold,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (onResetDefault != null) OutlinedButton(
                        onClick = onResetDefault,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ui_default), fontFamily = NotoSansArabicFontFamily, fontSize = 11.sp, maxLines = 1)
                    }
                    if (paneAPath.isNotBlank()) {
                        OutlinedButton(
                            onClick = { browsingPath = paneAPath },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_path_a), fontFamily = NotoSansArabicFontFamily, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                    if (paneBPath.isNotBlank()) {
                        OutlinedButton(
                            onClick = { browsingPath = paneBPath },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.ui_path_b), fontFamily = NotoSansArabicFontFamily, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }

                if (storageRoots.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(storageRoots.filter { it.isAccessible }, key = { it.path }) { root ->
                            val isActiveRoot = browsingPath.startsWith(root.path)
                            Text(
                                text = root.title,
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 11.sp,
                                color = if (isActiveRoot) Color.White else appColors.textPrimary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isActiveRoot) appColors.activeAccent else appColors.background)
                                    .clickable { browsingPath = root.path }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                val currentDirFile = File(browsingPath)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(appColors.background)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val parent = currentDirFile.parentFile
                    if (parent != null && (onResetDefault != null ||
                            storageRoots.any { parent.absolutePath == it.path ||
                                parent.absolutePath.startsWith(it.path.trimEnd(File.separatorChar) + File.separator) })
                    ) {
                        IconButton(
                            onClick = { browsingPath = parent.absolutePath },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.cd_back), modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = browsingPath,
                        fontFamily = RobotoFontFamily,
                        fontSize = 11.sp,
                        color = appColors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        modifier = Modifier.weight(1f),
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 210.dp)
                        .border(0.5.dp, appColors.divider, RoundedCornerShape(8.dp)),
                ) {
                    items(subfolders, key = { it.path }) { folder ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { browsingPath = folder.path }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            com.smartfilemaster.pro.ui.components.GoldenFolderIcon(
                                folderName = folder.name,
                                goldColor = appColors.folderGold,
                                goldDarkColor = appColors.folderGoldDark,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = folder.name,
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 13.sp,
                                color = appColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(textDirection = TextDirection.Content),
                            )
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelectDirectory(browsingPath) },
                enabled = browsingPath.isNotBlank() && (onResetDefault != null || writable),
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
            ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.ui_save_here), fontFamily = NotoSansArabicFontFamily)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily, color = appColors.textSecondary)
            }
        },
    )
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
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .background(if (isSelected) skySurfaceStyle.selectionSurface else skySurfaceStyle.listSurface)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                .testTag("app_row_${app.packageName}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(checkedColor = appColors.activeAccent),
                )
            }
            AppPackageIcon(packageName = app.packageName, cacheKeySuffix = app.lastUpdateTime.toString(), sizeDp = 42)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = app.appName,
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.5.sp,
                        color = appColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Content),
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (app.isSplitApp) {
                        Text(
                            text = "${stringResource(R.string.app_split_badge)} (${app.apkComponentCount})",
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            color = appColors.activeAccent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(appColors.activeAccent.copy(alpha = 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text = "v${app.versionName} (${app.versionCode})  •  ${FileFormatters.formatSize(app.sizeBytes)}",
                    fontFamily = RobotoFontFamily,
                    fontSize = 11.5.sp,
                    color = appColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                )
                val dateSummary = if (app.firstInstallTime > 0L) {
                    stringResource(R.string.ui_installed_date, FileFormatters.formatDate(app.firstInstallTime))
                } else {
                    stringResource(R.string.ui_updated_date, FileFormatters.formatDate(app.lastUpdateTime))
                }
                Text(
                    text = "${app.packageName}  •  $dateSummary",
                    fontFamily = RobotoFontFamily,
                    fontSize = 10.5.sp,
                    color = appColors.textSecondary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Content),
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
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    var showMenu by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .background(skySurfaceStyle.listSurface)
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
                    fontSize = 14.5.sp,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Content),
                )
                Text(
                    text = "${apk.versionName}  •  ${FileFormatters.formatSize(apk.fileItem.sizeBytes)}",
                    fontFamily = RobotoFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                )
                Text(
                    text = apk.fileItem.name,
                    fontFamily = RobotoFontFamily,
                    fontSize = 11.sp,
                    color = appColors.textSecondary.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Content),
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
fun AppPackageIcon(
    packageName: String,
    cacheKeySuffix: String = "",
    sizeDp: Int,
) {
    val context = LocalContext.current
    val cacheKey = "$packageName:$cacheKeySuffix"
    val cached = remember(cacheKey) { AppIconMemoryCache.get(cacheKey) }
    val bitmap by produceState<Bitmap?>(initialValue = cached, key1 = cacheKey) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    drawableToBitmap(drawable).also { AppIconMemoryCache.put(cacheKey, it) }
                }.getOrNull()
            }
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
                .background(BadgeApkGreen.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Android,
                contentDescription = packageName,
                tint = BadgeApkGreen,
                modifier = Modifier.size((sizeDp * 0.58f).dp),
            )
        }
    }
}

private fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val width = drawable.intrinsicWidth.coerceIn(64, 128)
    val height = drawable.intrinsicHeight.coerceIn(64, 128)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}
