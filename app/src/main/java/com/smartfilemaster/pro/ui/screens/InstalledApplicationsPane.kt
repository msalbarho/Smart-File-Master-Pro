package com.smartfilemaster.pro.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.InstalledAppInfo
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.ui.components.SpecialSectionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionKind
import com.smartfilemaster.pro.ui.components.StorageRootBadgeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.AppManagerViewModel
import com.smartfilemaster.pro.viewmodel.AppSortOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal class InstalledAppsNavigation(
    val visiblePanes: Set<PaneId>,
    val open: (PaneId) -> Unit,
    val content: @Composable (PaneId) -> Unit,
)

internal val LocalInstalledAppsNavigation = staticCompositionLocalOf<InstalledAppsNavigation?> { null }

@Composable
internal fun DeviceStorageMenuContent(
    roots: List<StorageRoot>,
    onRoot: (StorageRoot) -> Unit,
    onApps: (() -> Unit)?,
) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.device_this_phone)) },
        leadingIcon = { Icon(Icons.Rounded.Smartphone, null) },
        enabled = false,
        onClick = {},
    )
    roots.filterNot { it.isAppPrivate }.forEach { root ->
        DeviceStorageMenuItem(root, onRoot)
    }
    if (onApps != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.device_installed_apps)) },
            leadingIcon = { SpecialSectionIcon(kind = SpecialSectionKind.INSTALLED_APPS, size = 24.dp) },
            onClick = onApps,
            modifier = Modifier.testTag("device_installed_apps"),
        )
    }
    roots.filter { it.isAppPrivate }.forEach { root -> DeviceStorageMenuItem(root, onRoot) }
}

@Composable
private fun DeviceStorageMenuItem(root: StorageRoot, onRoot: (StorageRoot) -> Unit) {
    val colors = LocalAppColors.current
    DropdownMenuItem(
        leadingIcon = {
            StorageRootBadgeIcon(root = root, size = 24.dp)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = root.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    fontFamily = NotoSansArabicFontFamily,
                    color = if (root.isAccessible) colors.textPrimary else colors.textSecondary,
                )
                StorageCapacity(root)
                if (!root.isAppPrivate && root.isAccessible && root.totalBytes > 0L) {
                    val usedFraction = ((root.totalBytes - root.availableBytes).coerceAtLeast(0L).toFloat() /
                        root.totalBytes.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { usedFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = colors.activeAccent,
                        trackColor = colors.divider,
                    )
                }
            }
        },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        enabled = root.isAccessible,
        onClick = { onRoot(root) },
    )
}

@Composable
internal fun StorageCapacity(root: StorageRoot) {
    val text = when {
        !root.isAccessible -> stringResource(R.string.device_storage_unavailable)
        root.isAppPrivate -> stringResource(R.string.device_app_private_shared_volume)
        root.totalBytes > 0 -> {
            val availStr = "\u2066${FileFormatters.formatSize(root.availableBytes)}\u2069"
            val totalStr = "\u2066${FileFormatters.formatSize(root.totalBytes)}\u2069"
            stringResource(R.string.device_storage_available_of_total, availStr, totalStr)
        }
        else -> ""
    }
    val readOnly = stringResource(R.string.device_storage_read_only).takeIf { root.isAccessible && root.isReadOnly }
    val label = listOfNotNull(text.takeIf { it.isNotEmpty() }, readOnly).joinToString(" · ")
    if (label.isNotEmpty()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = NotoSansArabicFontFamily,
            color = LocalAppColors.current.textSecondary,
        )
    }
}

internal fun launchInstalledApplication(context: Context, packageName: String): Boolean =
    runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InstalledApplicationsPane(
    paneId: PaneId,
    userApps: List<InstalledAppInfo>,
    loading: Boolean,
    oppositePath: String?,
    roots: List<StorageRoot>,
    onActivate: () -> Unit,
    onListFolders: suspend (String) -> List<com.smartfilemaster.pro.model.FileItem>,
    onExport: (List<InstalledAppInfo>, String) -> Unit,
) {
    val context = LocalContext.current
    val colors = LocalAppColors.current
    val skySurface = LocalSkySurfaceStyle.current
    var sortName by key("installed-app-sort") {
        rememberSaveable(paneId) { mutableStateOf(AppSortOption.NAME.name) }
    }
    var showSort by remember { mutableStateOf(false) }
    var query by rememberSaveable(paneId) { mutableStateOf("") }
    var selected by rememberSaveable(paneId) { mutableStateOf(arrayListOf<String>()) }
    var menu by remember(paneId) { mutableStateOf<InstalledAppInfo?>(null) }
    var picker by remember(paneId) { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    val apps = remember(userApps, sortName, query) {
        val sort = AppSortOption.entries.firstOrNull { it.name == sortName } ?: AppSortOption.NAME
        AppManagerViewModel.filterAndSortApps(userApps, query, sort)
    }
    val selectedApps = remember(userApps, selected) {
        userApps.filter { !it.isSystemApp && it.packageName in selected }
    }
    val canExportOpposite by produceState(false, oppositePath, menu?.packageName, selected.size) {
        value = false
        value = withContext(Dispatchers.IO) {
            oppositePath?.let { File(it).isDirectory && File(it).canWrite() } == true
        }
    }

    fun toggle(app: InstalledAppInfo) {
        selected = ArrayList(if (app.packageName in selected) selected - app.packageName else selected + app.packageName)
    }

    fun open(app: InstalledAppInfo) {
        if (!launchInstalledApplication(context, app.packageName)) {
            Toast.makeText(context, R.string.device_app_no_launch, Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().background(skySurface.listSurface).testTag("installed_apps_${paneId.name}")) {
        OutlinedTextField(
            value = query,
            onValueChange = { onActivate(); query = it },
            placeholder = { Text(stringResource(R.string.device_search_apps), maxLines = 1) },
            trailingIcon = {
                Box {
                    IconButton(onClick = { onActivate(); showSort = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, stringResource(R.string.device_sort_apps))
                    }
                    DropdownMenu(expanded = showSort, onDismissRequest = { showSort = false }) {
                        AppSortOption.entries.zip(listOf(
                            R.string.device_sort_name, R.string.device_sort_size,
                            R.string.device_sort_installed, R.string.device_sort_updated,
                        )).forEach { (option, label) ->
                            DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                sortName = option.name
                                showSort = false
                            })
                        }
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        )
        if (selectedApps.isNotEmpty()) {
            TextButton(onClick = { menu = selectedApps.first() }) {
                Text(stringResource(R.string.device_app_multi_count, selectedApps.size))
            }
            TextButton(onClick = { selected = arrayListOf() }) {
                Text(stringResource(R.string.device_app_clear_selection, selectedApps.size))
            }
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            apps.isEmpty() -> Text(
                stringResource(R.string.device_no_apps), color = colors.textSecondary,
                modifier = Modifier.padding(12.dp),
            )
            else -> LazyColumn(Modifier.weight(1f)) {
                items(apps, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .background(if (checked) skySurface.selectionSurface else androidx.compose.ui.graphics.Color.Transparent)
                            .combinedClickable(
                                onClick = { onActivate(); if (selectedApps.isEmpty()) open(app) else toggle(app) },
                                onLongClick = { onActivate(); menu = app },
                            ).padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        AppPackageIcon(app.packageName, app.lastUpdateTime.toString(), sizeDp = 28)
                        Column(Modifier.weight(1f)) {
                            Text(
                                app.appName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.Content,
                                ),
                            )
                            Text(
                                app.packageName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = colors.textSecondary,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                                ),
                            )
                        }
                        if (checked) Text("✓", color = colors.activeAccent)
                    }
                    HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                }
            }
        }
    }

    menu?.let { app ->
        val targets = selectedApps.takeIf { app.packageName in selected && it.isNotEmpty() } ?: listOf(app)
        AlertDialog(
            onDismissRequest = { menu = null },
            containerColor = colors.listSurface,
            title = { Text(app.appName) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    TextButton(onClick = { menu = null; open(app) }) {
                        Text(stringResource(R.string.device_open_application))
                    }
                    TextButton(onClick = { menu = null; picker = targets }) {
                        Text(stringResource(R.string.device_app_copy))
                    }
                    TextButton(enabled = canExportOpposite, onClick = {
                        menu = null
                        oppositePath?.let { onExport(targets, it) }
                    }) { Text(stringResource(R.string.device_app_opposite)) }
                    TextButton(onClick = { menu = null; picker = targets }) {
                        Text(stringResource(R.string.device_app_extract))
                    }
                    TextButton(onClick = { menu = null; toggle(app) }) {
                        Text(stringResource(R.string.device_app_multi))
                    }
                    TextButton(onClick = {
                        menu = null
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", app.packageName, null)))
                        }
                    }) { Text(stringResource(R.string.device_application_info)) }
                }
            },
            confirmButton = { TextButton(onClick = { menu = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (picker.isNotEmpty()) {
        ExportDirectoryPickerDialog(
            currentPath = oppositePath.orEmpty(),
            storageRoots = roots.filter { it.isAccessible },
            paneAPath = if (paneId == PaneId.B) oppositePath.orEmpty() else "",
            paneBPath = if (paneId == PaneId.A) oppositePath.orEmpty() else "",
            onListSubfolders = onListFolders,
            onSelectDirectory = { path ->
                onExport(picker, path)
                picker = emptyList()
            },
            onResetDefault = null,
            onDismiss = { picker = emptyList() },
        )
    }
}
