package com.smartfilemaster.pro.ui

import com.smartfilemaster.pro.util.AppLanguage

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.data.ArchiveEntry
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileDetails
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.components.AllFilesAccessDisclosureDialog
import com.smartfilemaster.pro.ui.components.ArchiveBrowserDialog
import com.smartfilemaster.pro.ui.components.ArchiveDestination
import com.smartfilemaster.pro.install.SplitApkInstaller
import com.smartfilemaster.pro.ui.screens.NetworkScreen
import com.smartfilemaster.pro.ui.screens.StorageSearchScreen
import com.smartfilemaster.pro.util.CloudTransfer
import com.smartfilemaster.pro.util.CrashReporter
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneViewMode
import com.smartfilemaster.pro.ui.components.BatchResultDialog
import com.smartfilemaster.pro.ui.components.ConfirmCrossPaneTransferDialog
import com.smartfilemaster.pro.ui.components.ConfirmDeleteDialog
import com.smartfilemaster.pro.ui.components.ConflictResolutionDialog
import com.smartfilemaster.pro.ui.components.ExplorerTopBar
import com.smartfilemaster.pro.ui.components.FileActionBottomSheet
import com.smartfilemaster.pro.ui.components.FilePropertiesDialog
import androidx.compose.material.icons.rounded.EditNote
import com.smartfilemaster.pro.ui.components.NewDocumentDialog
import com.smartfilemaster.pro.ui.components.OperationProgressDialog
import com.smartfilemaster.pro.ui.components.RecoveryReportDialog
import com.smartfilemaster.pro.ui.components.RenameItemDialog
import com.smartfilemaster.pro.ui.components.SortOptionsDialog
import com.smartfilemaster.pro.ui.components.TextInputDialog
import com.smartfilemaster.pro.ui.screens.AppManagerScreen
import com.smartfilemaster.pro.ui.screens.DeviceStorageMenuContent
import com.smartfilemaster.pro.ui.screens.InstalledApplicationsPane
import com.smartfilemaster.pro.ui.screens.InstalledAppsNavigation
import com.smartfilemaster.pro.ui.screens.LocalInstalledAppsNavigation
import com.smartfilemaster.pro.ui.screens.ExplorerScreen
import com.smartfilemaster.pro.ui.screens.FavoritesScreen
import com.smartfilemaster.pro.ui.screens.FolderTreeScreen
import com.smartfilemaster.pro.ui.screens.SettingsScreen
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.SmartFileMasterTheme
import com.smartfilemaster.pro.media.AudioPlaybackController
import com.smartfilemaster.pro.ui.viewers.AudioPlayerScreen
import com.smartfilemaster.pro.ui.viewers.DocxEditorScreen
import com.smartfilemaster.pro.ui.viewers.ImageViewerScreen
import com.smartfilemaster.pro.ui.viewers.MiniAudioPlayerBar
import com.smartfilemaster.pro.ui.viewers.PdfViewerScreen
import com.smartfilemaster.pro.ui.viewers.TextViewerScreen
import com.smartfilemaster.pro.ui.viewers.VideoPlayerScreen
import com.smartfilemaster.pro.ui.viewers.XlsxEditorScreen
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.util.FileOpenTarget
import com.smartfilemaster.pro.util.ViewerRouting
import com.smartfilemaster.pro.viewmodel.AppManagerViewModel
import com.smartfilemaster.pro.viewmodel.ExplorerViewModel
import com.smartfilemaster.pro.viewmodel.NewDocumentKind
import com.smartfilemaster.pro.ui.screens.StorageAnalyzerScreen
import com.smartfilemaster.pro.viewmodel.AnalyzerSubScreen
import com.smartfilemaster.pro.viewmodel.StorageAnalyzerViewModel
import com.smartfilemaster.pro.viewmodel.TreeViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private object Routes {
    const val EXPLORER = "explorer"
    const val TREE = "tree"
    const val APPS = "apps"
    const val FAVORITES = "favorites"
    const val SETTINGS = "settings"
    const val STORAGE_ANALYZER = "storage_analyzer"
    const val NETWORK = "network"
    const val SEARCH = "storage_search"
}

private sealed class ActiveViewer {
    data class Pdf(val path: String) : ActiveViewer()
    data class Images(val paths: List<String>, val initialPath: String) : ActiveViewer()
    data class Video(val paths: List<String>, val initialPath: String) : ActiveViewer()
    data object Audio : ActiveViewer()
    data class Text(val path: String, val initialEditMode: Boolean = false) : ActiveViewer()
    data class Docx(val path: String, val initialEditMode: Boolean = false) : ActiveViewer()
    data class Xlsx(val path: String, val initialEditMode: Boolean = false) : ActiveViewer()
}

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

@Composable
fun FileManagerApp(
    explorerViewModel: ExplorerViewModel = viewModel(),
    treeViewModel: TreeViewModel = viewModel(),
    appManagerViewModel: AppManagerViewModel = viewModel(),
    storageAnalyzerViewModel: StorageAnalyzerViewModel = viewModel(),
    networkViewModel: com.smartfilemaster.pro.viewmodel.NetworkViewModel = viewModel(),
    storageSearchViewModel: com.smartfilemaster.pro.viewmodel.StorageSearchViewModel = viewModel(),
    onLanguageChange: (AppLanguage) -> Unit = {},
) {
    val context = LocalContext.current
    val settings by explorerViewModel.settings.collectAsStateWithLifecycle()

    val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val direction = if (language == "en") LayoutDirection.Ltr else LayoutDirection.Rtl
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        SmartFileMasterTheme(
            themeMode = settings.themeMode,
            dynamicSkyEnabled = settings.dynamicSkyEnabled,
            skyIntensity = settings.skyIntensity,
        ) {
            val appColors = LocalAppColors.current
            val skySurfaceStyle = com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle.current
            val navController = rememberNavController()
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            val storageRoots by explorerViewModel.storageRoots.collectAsStateWithLifecycle()
            val pendingPermanentDeleteUnsupported by explorerViewModel.pendingPermanentDeleteUnsupported.collectAsStateWithLifecycle()
            val installedApplicationPanes by explorerViewModel.installedApplicationPanes.collectAsStateWithLifecycle()

            pendingPermanentDeleteUnsupported?.let { (_, unsupportedPaths) ->
                AlertDialog(
                    onDismissRequest = { explorerViewModel.dismissPendingPermanentDeleteUnsupported() },
                    title = { Text(stringResource(R.string.trash_unsupported_title), fontFamily = NotoSansArabicFontFamily) },
                    text = {
                        Text(
                            stringResource(R.string.trash_unsupported_message, unsupportedPaths.size),
                            fontFamily = NotoSansArabicFontFamily,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { explorerViewModel.confirmPermanentDeleteUnsupported() }) {
                            Text(
                                stringResource(R.string.permanent_delete_confirm_btn),
                                color = androidx.compose.ui.graphics.Color(0xFFD32F2F),
                                fontFamily = NotoSansArabicFontFamily,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { explorerViewModel.dismissPendingPermanentDeleteUnsupported() }) {
                            Text(stringResource(R.string.cancel_btn), fontFamily = NotoSansArabicFontFamily)
                        }
                    },
                )
            }
            val appExportProgress by appManagerViewModel.exportProgress.collectAsStateWithLifecycle()
            val appExportResult by appManagerViewModel.lastExportResult.collectAsStateWithLifecycle()
            val appPaneState = rememberSaveableStateHolder()
            var localExport by remember { mutableStateOf(false) }
            val hasAllFilesAccess by explorerViewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
            val displayMode by explorerViewModel.displayMode.collectAsStateWithLifecycle()
            val isDualPane = displayMode == ExplorerDisplayMode.DUAL_PANE
            val paneOrder by explorerViewModel.paneOrder.collectAsStateWithLifecycle()
            val activePaneId by explorerViewModel.activePaneId.collectAsStateWithLifecycle()
            val maximizedPane by explorerViewModel.maximizedPane.collectAsStateWithLifecycle()
            val splitFraction by explorerViewModel.splitFraction.collectAsStateWithLifecycle()
            val paneA by explorerViewModel.paneA.collectAsStateWithLifecycle()
            val paneB by explorerViewModel.paneB.collectAsStateWithLifecycle()
            val clipboardState by explorerViewModel.clipboardState.collectAsStateWithLifecycle()
            val pendingTransferConfirmation by explorerViewModel.pendingTransferConfirmation.collectAsStateWithLifecycle()
            val favorites by explorerViewModel.favorites.collectAsStateWithLifecycle()
            val operationProgress by explorerViewModel.operationProgress.collectAsStateWithLifecycle()
            val conflictPrompt by explorerViewModel.conflictPrompt.collectAsStateWithLifecycle()
            val batchResult by explorerViewModel.batchResult.collectAsStateWithLifecycle()
            val recoveryReport by explorerViewModel.recoveryReport.collectAsStateWithLifecycle()

            var activeViewer by remember { mutableStateOf<ActiveViewer?>(null) }
            val audioController = remember(context) { AudioPlaybackController.getInstance(context) }
            val audioState by audioController.state.collectAsStateWithLifecycle()

            val postNotificationsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { /* Playback runs even if notification permission is declined */ }

            // Dialogs & Menus state
            var actionSheetTarget by remember { mutableStateOf<Pair<PaneId, FileItem>?>(null) }
            var showExplorerOverflow by remember { mutableStateOf(false) }
            var showSelectionOverflow by remember { mutableStateOf(false) }
            var showNewFolderDialog by remember { mutableStateOf(false) }
            var showNewFileDialog by remember { mutableStateOf(false) }
            var showNewDocumentDialog by remember { mutableStateOf(false) }
            var renameTarget by remember { mutableStateOf<Pair<PaneId, FileItem>?>(null) }
            var compressTargets by remember { mutableStateOf<Pair<PaneId, List<String>>?>(null) }
            var archiveBrowserTarget by remember { mutableStateOf<Pair<PaneId, String>?>(null) }
            var archiveBrowserEntries by remember(archiveBrowserTarget) { mutableStateOf<List<ArchiveEntry>>(emptyList()) }
            var archiveBrowserLoading by remember(archiveBrowserTarget) { mutableStateOf(archiveBrowserTarget != null) }
            var archiveBrowserError by remember(archiveBrowserTarget) { mutableStateOf<String?>(null) }
            var archiveExtractOnOpen by remember { mutableStateOf(false) }
            var archivePreviewRequest by remember(archiveBrowserTarget) { mutableStateOf<Pair<ArchiveEntry, String?>?>(null) }
            var archivePreviewError by remember(archiveBrowserTarget) { mutableStateOf<String?>(null) }
            var archivePreviewDirectory by remember { mutableStateOf<File?>(null) }
            var deleteTargets by remember { mutableStateOf<Pair<PaneId, List<String>>?>(null) }
            var detailsTarget by remember { mutableStateOf<FileDetails?>(null) }
            var sortTargetPaneId by remember { mutableStateOf<PaneId?>(null) }
            var showStorageAccessDisclosure by remember { mutableStateOf(false) }

            val legacyPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions(),
            ) {
                explorerViewModel.refreshPermissionAndReload()
                treeViewModel.refreshTree()
                appManagerViewModel.loadAppsAndApks()
            }

            val manageStorageLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) {
                explorerViewModel.refreshPermissionAndReload()
                treeViewModel.refreshTree()
                appManagerViewModel.loadAppsAndApks()
            }

            fun showExplorer() {
                if (navController.currentDestination?.route == Routes.EXPLORER) return
                if (!navController.popBackStack(Routes.EXPLORER, inclusive = false)) {
                    navController.navigate(Routes.EXPLORER) { launchSingleTop = true }
                }
            }

            fun launchSystemStorageAccessSettings() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                    runCatching { manageStorageLauncher.launch(intent) }.onFailure {
                        manageStorageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    }
                } else {
                    legacyPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_EXTERNAL_STORAGE,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        )
                    )
                }
            }

            fun requestStorageAccess() {
                showStorageAccessDisclosure = true
            }

            // Refresh on resume in case user toggled All Files Access in Settings
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        explorerViewModel.refreshPermissionAndReload()
                        treeViewModel.refreshTree()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            DisposableEffect(context) {
                val storageEvents = IntentFilter().apply {
                    addAction(Intent.ACTION_MEDIA_MOUNTED)
                    addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                    addAction(Intent.ACTION_MEDIA_REMOVED)
                    addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                    addDataScheme("file")
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        explorerViewModel.refreshPermissionAndReload()
                        treeViewModel.refreshTree()
                    }
                }
                androidx.core.content.ContextCompat.registerReceiver(
                    context, receiver, storageEvents, androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
                )
                onDispose { context.unregisterReceiver(receiver) }
            }

            LaunchedEffect(Unit) {
                explorerViewModel.statusMessages.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }
            LaunchedEffect(Unit) {
                storageAnalyzerViewModel.statusMessages.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }
            LaunchedEffect(Unit) {
                appManagerViewModel.messages.collect { msg ->
                    snackbarHostState.showSnackbar(msg)
                }
            }
            var archiveUnlockPassword by remember(archiveBrowserTarget) { mutableStateOf<String?>(null) }
            var archiveUnlockAttempt by remember(archiveBrowserTarget) { mutableIntStateOf(0) }
            LaunchedEffect(archiveBrowserTarget, archiveUnlockAttempt) {
                val target = archiveBrowserTarget ?: return@LaunchedEffect
                archiveBrowserEntries = emptyList()
                archiveBrowserError = null
                archiveBrowserLoading = true
                explorerViewModel.listArchiveEntries(target.second, archiveUnlockPassword)
                    .onSuccess { archiveBrowserEntries = it }
                    .onFailure { archiveBrowserError = it.message ?: context.getString(R.string.ui_archive_read_error) }
                archiveBrowserLoading = false
            }

            var apkInstallPermissionPrompt by remember { mutableStateOf<File?>(null) }
            var apkAwaitingInstallPermission by remember { mutableStateOf<File?>(null) }
            val unknownSourcesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) {
                val apk = apkAwaitingInstallPermission
                apkAwaitingInstallPermission = null
                if (apk != null && FileFormatters.canInstallPackages(context) && SplitApkInstaller.isSplitArchive(apk)) {
                    SplitApkInstaller.install(context, apk)
                } else if (apk != null && FileFormatters.canInstallPackages(context)) {
                    if (!FileFormatters.installApk(context, apk)) {
                        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_no_installer)) }
                    }
                }
            }

            apkInstallPermissionPrompt?.let { apk ->
                AlertDialog(
                    onDismissRequest = { apkInstallPermissionPrompt = null },
                    title = { Text(stringResource(R.string.apk_install_permission_title), fontFamily = NotoSansArabicFontFamily) },
                    text = { Text(stringResource(R.string.apk_install_permission_message), fontFamily = NotoSansArabicFontFamily) },
                    confirmButton = {
                        TextButton(onClick = {
                            apkInstallPermissionPrompt = null
                            apkAwaitingInstallPermission = apk
                            val launched = runCatching {
                                unknownSourcesLauncher.launch(FileFormatters.unknownSourcesSettingsIntent(context))
                            }.isSuccess
                            if (!launched) {
                                apkAwaitingInstallPermission = null
                                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_no_installer)) }
                            }
                        }) {
                            Text(stringResource(R.string.apk_install_permission_open_settings), fontFamily = NotoSansArabicFontFamily)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { apkInstallPermissionPrompt = null }) {
                            Text(stringResource(R.string.action_not_now), fontFamily = NotoSansArabicFontFamily)
                        }
                    },
                )
            }

            // ---- Local crash report (opt-in, sent only by the user through their email app) ----
            var pendingCrashReport by remember { mutableStateOf(CrashReporter.pendingReport(context)) }
            pendingCrashReport?.let { report ->
                AlertDialog(
                    onDismissRequest = { CrashReporter.clear(context); pendingCrashReport = null },
                    title = { Text(stringResource(R.string.crash_report_title), fontFamily = NotoSansArabicFontFamily) },
                    text = { Text(stringResource(R.string.crash_report_message), fontFamily = NotoSansArabicFontFamily) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val opened = CrashReporter.openEmailApp(context, report, context.getString(R.string.crash_report_subject))
                                if (!opened) scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.crash_report_no_email_app)) }
                                CrashReporter.clear(context)
                                pendingCrashReport = null
                            },
                            modifier = Modifier.testTag("crash_report_send"),
                        ) { Text(stringResource(R.string.crash_report_send), fontFamily = NotoSansArabicFontFamily) }
                    },
                    dismissButton = {
                        TextButton(onClick = { CrashReporter.clear(context); pendingCrashReport = null }) {
                            Text(stringResource(R.string.crash_report_dismiss), fontFamily = NotoSansArabicFontFamily)
                        }
                    },
                )
            }

            com.smartfilemaster.pro.ui.components.SplitInstallStatusHost(onInstalled = { appManagerViewModel.loadAppsAndApks() })

            // ---- Cloud via Storage Access Framework (no extra permissions or accounts) ----
            fun activeLocalFolder(): String? {
                val pane = if (activePaneId == PaneId.A) paneA else paneB
                return explorerViewModel.filesystemPath(activePaneId)?.takeIf { it.isNotBlank() }
                    ?: pane.currentPath.takeIf { it.isNotBlank() }
            }
            var pendingOpenAfterImport by remember { mutableStateOf<File?>(null) }
            val openFromCloudLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments(),
            ) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult
                val targetDir = activeLocalFolder()?.let { File(it) }
                if (targetDir == null || !targetDir.isDirectory) {
                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.cloud_no_target_folder)) }
                    return@rememberLauncherForActivityResult
                }
                scope.launch {
                    val result = CloudTransfer.importDocuments(context, uris, targetDir)
                    explorerViewModel.refreshAffectedPanes(targetDir.absolutePath)
                    val msg = if (result.failed == 0) {
                        context.getString(R.string.cloud_import_done, result.copied.size, targetDir.name)
                    } else {
                        context.getString(R.string.cloud_import_partial, result.copied.size, result.failed)
                    }
                    snackbarHostState.showSnackbar(msg)
                    result.copied.singleOrNull()?.let { copied -> pendingOpenAfterImport = copied }
                }
            }
            var saveToCloudSource by remember { mutableStateOf<File?>(null) }
            val saveToCloudLauncher = rememberLauncherForActivityResult(
                contract = remember {
                    // Pass the real MIME type so the picker keeps the file's own extension
                    // (with "*/*" some providers append " (1)" after the extension).
                    object : ActivityResultContracts.CreateDocument("*/*") {
                        override fun createIntent(context: android.content.Context, input: String): android.content.Intent {
                            val ext = input.substringAfterLast('.', "").lowercase()
                            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                                ?: "application/octet-stream"
                            return super.createIntent(context, input).setType(mime)
                        }
                    }
                },
            ) { uri ->
                val source = saveToCloudSource
                saveToCloudSource = null
                if (uri == null || source == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val ok = CloudTransfer.exportFile(context, source, uri)
                    snackbarHostState.showSnackbar(
                        context.getString(if (ok) R.string.cloud_export_done else R.string.cloud_export_failed, source.name)
                    )
                }
            }

            fun openExternalChooser(file: File) {
                if (SplitApkInstaller.isSplitArchive(file)) {
                    if (!FileFormatters.canInstallPackages(context)) {
                        apkInstallPermissionPrompt = file
                    } else {
                        SplitApkInstaller.install(context, file)
                    }
                    return
                }
                if (FileFormatters.isInstallableApk(file)) {
                    if (!FileFormatters.canInstallPackages(context)) {
                        apkInstallPermissionPrompt = file
                    } else if (!FileFormatters.installApk(context, file)) {
                        scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_no_installer)) }
                    }
                    return
                }
                val opened = FileFormatters.openFileExternally(context, file)
                if (!opened) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.err_no_external_app))
                    }
                }
            }

            fun openFileItem(paneId: PaneId, item: FileItem, archivePreview: Boolean = false) {
                when (ViewerRouting.resolveFileOpenTarget(item)) {
                    FileOpenTarget.DIRECTORY -> {
                        explorerViewModel.openDirectory(paneId, item.path)
                    }
                    FileOpenTarget.ARCHIVE -> {
                        archiveExtractOnOpen = false
                        archiveBrowserTarget = paneId to item.path
                    }
                    FileOpenTarget.IMAGE -> {
                        val paneItems = explorerViewModel.getPane(paneId).items
                        val allImages = paneItems.filter { it.category == FileCategory.IMAGE && !it.isDirectory }.map { it.path }
                        activeViewer = ActiveViewer.Images(if (archivePreview) listOf(item.path) else allImages.ifEmpty { listOf(item.path) }, item.path)
                    }
                    FileOpenTarget.VIDEO -> {
                        val paneItems = explorerViewModel.getPane(paneId).items
                        val allVideos = paneItems.filter { it.category == FileCategory.VIDEO && !it.isDirectory }.map { it.path }
                        activeViewer = ActiveViewer.Video(if (archivePreview) listOf(item.path) else allVideos.ifEmpty { listOf(item.path) }, item.path)
                    }
                    FileOpenTarget.AUDIO -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        val paneItems = explorerViewModel.getPane(paneId).items
                        val allAudios = paneItems.filter { it.category == FileCategory.AUDIO && !it.isDirectory }.map { it.path }
                        audioController.playPlaylist(if (archivePreview) listOf(item.path) else allAudios.ifEmpty { listOf(item.path) }, item.path)
                        activeViewer = ActiveViewer.Audio
                    }
                    FileOpenTarget.PDF -> {
                        activeViewer = ActiveViewer.Pdf(item.path)
                    }
                    FileOpenTarget.TEXT -> {
                        activeViewer = ActiveViewer.Text(item.path, initialEditMode = false)
                    }
                    FileOpenTarget.DOCX -> {
                        activeViewer = ActiveViewer.Docx(item.path, initialEditMode = false)
                    }
                    FileOpenTarget.XLSX -> {
                        activeViewer = ActiveViewer.Xlsx(item.path, initialEditMode = false)
                    }
                    FileOpenTarget.EXTERNAL -> {
                        openExternalChooser(File(item.path))
                    }
                }
            }

            LaunchedEffect(pendingOpenAfterImport) {
                val imported = pendingOpenAfterImport ?: return@LaunchedEffect
                pendingOpenAfterImport = null
                val item = withContext(Dispatchers.IO) { explorerViewModel.fileRepository.buildFileItem(imported) }
                openFileItem(activePaneId, item)
            }

            LaunchedEffect(archiveBrowserTarget, archivePreviewRequest) {
                val (paneId, archivePath) = archiveBrowserTarget ?: return@LaunchedEffect
                val (entry, password) = archivePreviewRequest ?: return@LaunchedEffect
                val directory = File(context.cacheDir, "sfm_archive_preview_${UUID.randomUUID()}")
                var ownsDirectory = false
                try {
                    withContext(Dispatchers.IO) { ownsDirectory = directory.mkdir() }
                    if (!ownsDirectory) {
                        archivePreviewError = context.getString(R.string.archive_preview_failed)
                        return@LaunchedEffect
                    }
                    explorerViewModel.previewArchiveEntry(archivePath, entry, directory, password)
                        .onSuccess { item ->
                            archivePreviewDirectory = directory
                            openFileItem(paneId, item, archivePreview = true)
                        }
                        .onFailure { archivePreviewError = context.getString(R.string.archive_preview_failed) }
                } finally {
                    if (ownsDirectory && archivePreviewDirectory != directory) {
                        withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
                    }
                    if (archivePreviewRequest?.first == entry) archivePreviewRequest = null
                }
            }
            LaunchedEffect(activeViewer, archivePreviewDirectory) {
                val directory = archivePreviewDirectory ?: return@LaunchedEffect
                if (activeViewer == null) {
                    if (audioState.currentTrackPath?.startsWith(directory.absolutePath + File.separator) == true) {
                        audioController.stopAndRelease()
                    }
                    withContext(NonCancellable + Dispatchers.IO) { directory.deleteRecursively() }
                    archivePreviewDirectory = null
                }
            }

            val tabs = remember {
                listOf(
                    NavTab(Routes.EXPLORER, R.string.nav_my_files, Icons.Rounded.Folder, Icons.Outlined.Folder, "tab_explorer"),
                    NavTab(Routes.TREE, R.string.nav_tree, Icons.Rounded.AccountTree, Icons.Outlined.AccountTree, "tab_tree"),
                    NavTab(Routes.APPS, R.string.nav_apps, Icons.Rounded.Apps, Icons.Outlined.Apps, "tab_apps"),
                    NavTab(Routes.FAVORITES, R.string.nav_favorites, Icons.Rounded.Star, Icons.Outlined.StarOutline, "tab_favorites"),
                    NavTab(Routes.SETTINGS, R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "tab_settings"),
                )
            }

            val navBackStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = navBackStackEntry?.destination?.route ?: Routes.EXPLORER

            val opaqueDrawerContainerColor = if (appColors.isDark) {
                com.smartfilemaster.pro.ui.theme.DarkTopBar
            } else {
                com.smartfilemaster.pro.ui.theme.LightListSurface
            }
            val opaqueDrawerHeaderColor = appColors.topBar

            Box(modifier = Modifier.fillMaxSize()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = currentRoute == Routes.EXPLORER && activeViewer == null,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = opaqueDrawerContainerColor,
                        drawerContentColor = appColors.textPrimary,
                        drawerTonalElevation = 0.dp,
                        modifier = Modifier
                            .width(292.dp)
                            .background(opaqueDrawerContainerColor),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(opaqueDrawerContainerColor)
                                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(opaqueDrawerHeaderColor)
                                .statusBarsPadding()
                                .padding(18.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.launcher_artwork),
                                contentDescription = stringResource(R.string.app_name),
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = stringResource(R.string.app_name),
                                fontFamily = NotoSansArabicFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp,
                                color = Color.White,
                            )
                            Text(
                                text = "Smart File Master Pro",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.75f),
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        DeviceStorageMenuContent(
                            roots = storageRoots,
                            onRoot = { root ->
                                scope.launch { drawerState.close() }
                                explorerViewModel.switchStorageRoot(activePaneId, root)
                                showExplorer()
                            },
                            onApps = {
                                scope.launch { drawerState.close() }
                                explorerViewModel.openInstalledApplications(activePaneId)
                                showExplorer()
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = appColors.divider)
                        val drawerItemColors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = appColors.selectionBg,
                            selectedIconColor = appColors.activeAccent,
                            selectedTextColor = appColors.textPrimary,
                            unselectedContainerColor = Color.Transparent,
                            unselectedIconColor = appColors.textSecondary,
                            unselectedTextColor = appColors.textPrimary,
                        )
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.search_storage_title), fontFamily = NotoSansArabicFontFamily) },
                            icon = { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = null) },
                            selected = currentRoute == Routes.SEARCH,
                            colors = drawerItemColors,
                            modifier = Modifier.testTag("drawer_storage_search"),
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(Routes.SEARCH) {
                                    popUpTo(Routes.EXPLORER) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.net_title), fontFamily = NotoSansArabicFontFamily) },
                            icon = { Icon(androidx.compose.material.icons.Icons.Rounded.Lan, contentDescription = null) },
                            selected = currentRoute == Routes.NETWORK,
                            colors = drawerItemColors,
                            modifier = Modifier.testTag("drawer_network"),
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(Routes.NETWORK) {
                                    popUpTo(Routes.EXPLORER) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                        NavigationDrawerItem(
                            label = { Text(stringResource(R.string.cloud_open_from), fontFamily = NotoSansArabicFontFamily) },
                            icon = { Icon(androidx.compose.material.icons.Icons.Rounded.CloudDownload, contentDescription = null) },
                            selected = false,
                            colors = drawerItemColors,
                            modifier = Modifier.testTag("drawer_open_from_cloud"),
                            onClick = {
                                scope.launch { drawerState.close() }
                                showExplorer()
                                runCatching { openFromCloudLauncher.launch(arrayOf("*/*")) }.onFailure {
                                    scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.err_no_external_app)) }
                                }
                            },
                        )
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    if (isDualPane) stringResource(R.string.ui_toggle_single_pane) else stringResource(R.string.ui_toggle_dual_pane),
                                    fontFamily = NotoSansArabicFontFamily,
                                )
                            },
                            icon = { Icon(Icons.Rounded.ViewColumn, contentDescription = null) },
                            selected = isDualPane,
                            colors = drawerItemColors,
                            onClick = {
                                scope.launch { drawerState.close() }
                                explorerViewModel.toggleDualPane()
                                showExplorer()
                            },
                        )
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    stringResource(R.string.storage_analyzer_title),
                                    fontFamily = NotoSansArabicFontFamily,
                                )
                            },
                            icon = { Icon(androidx.compose.material.icons.Icons.Rounded.PieChart, contentDescription = null) },
                            selected = currentRoute == Routes.STORAGE_ANALYZER,
                            colors = drawerItemColors,
                            onClick = {
                                scope.launch { drawerState.close() }
                                storageAnalyzerViewModel.navigateToSubScreen(AnalyzerSubScreen.OVERVIEW)
                                navController.navigate(Routes.STORAGE_ANALYZER) {
                                    popUpTo(Routes.EXPLORER) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    stringResource(R.string.recycle_bin_title),
                                    fontFamily = NotoSansArabicFontFamily,
                                )
                            },
                            icon = { Icon(androidx.compose.material.icons.Icons.Rounded.DeleteOutline, contentDescription = null) },
                            selected = false,
                            colors = drawerItemColors,
                            onClick = {
                                scope.launch { drawerState.close() }
                                storageAnalyzerViewModel.navigateToSubScreen(AnalyzerSubScreen.RECYCLE_BIN)
                                navController.navigate(Routes.STORAGE_ANALYZER) {
                                    popUpTo(Routes.EXPLORER) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                },
            ) {
                com.smartfilemaster.pro.ui.components.sky.DynamicSkyBackground(
                    isDarkTheme = appColors.isDark,
                    enabled = settings.dynamicSkyEnabled,
                    animateClouds = settings.skyAnimationEnabled,
                    intensity = settings.skyIntensity,
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = maxWidth >= 640.dp

                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            containerColor = skySurfaceStyle.screenBackdrop,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                            bottomBar = {
                                Column {
                                    if (audioState.currentTrackPath != null && activeViewer !is ActiveViewer.Audio) {
                                        MiniAudioPlayerBar(
                                            state = audioState,
                                            onOpenFullPlayer = { activeViewer = ActiveViewer.Audio },
                                            onTogglePlayPause = { audioController.togglePlayPause() },
                                            onNext = { audioController.skipToNext() },
                                            onStop = { audioController.stopAndRelease() },
                                        )
                                    }
                                    if (!useRail) {
                                        NavigationBar(
                                            containerColor = skySurfaceStyle.bottomBarSurface,
                                            contentColor = appColors.textPrimary,
                                            tonalElevation = 0.dp,
                                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                                        ) {
                                            tabs.forEach { tab ->
                                                val selected = currentRoute == tab.route
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = {
                                                        if (currentRoute != tab.route) {
                                                            navController.navigate(tab.route) {
                                                                popUpTo(Routes.EXPLORER) { saveState = true }
                                                                launchSingleTop = true
                                                                restoreState = true
                                                            }
                                                        }
                                                    },
                                                    icon = {
                                                        Icon(
                                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                            contentDescription = stringResource(tab.labelRes),
                                                        )
                                                    },
                                                    label = {
                                                        Text(
                                                            text = stringResource(tab.labelRes),
                                                            fontFamily = NotoSansArabicFontFamily,
                                                            fontSize = 11.sp,
                                                            maxLines = 1,
                                                        )
                                                    },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = appColors.activeAccent,
                                                        selectedTextColor = appColors.activeAccent,
                                                        indicatorColor = skySurfaceStyle.selectionSurface,
                                                        unselectedIconColor = appColors.textSecondary,
                                                        unselectedTextColor = appColors.textSecondary,
                                                    ),
                                                    modifier = Modifier.testTag(tab.testTag),
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                        ) { innerPadding ->
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .statusBarsPadding(),
                            ) {
                                if (useRail) {
                                    NavigationRail(
                                        containerColor = skySurfaceStyle.bottomBarSurface,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .windowInsetsPadding(WindowInsets.navigationBars),
                                    ) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        tabs.forEach { tab ->
                                            val selected = currentRoute == tab.route
                                            NavigationRailItem(
                                                selected = selected,
                                                onClick = {
                                                    if (currentRoute != tab.route) {
                                                        navController.navigate(tab.route) {
                                                            popUpTo(Routes.EXPLORER) { saveState = true }
                                                            launchSingleTop = true
                                                            restoreState = true
                                                        }
                                                    }
                                                },
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = stringResource(tab.labelRes),
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = stringResource(tab.labelRes),
                                                        fontFamily = NotoSansArabicFontFamily,
                                                        fontSize = 10.sp,
                                                    )
                                                },
                                                colors = NavigationRailItemDefaults.colors(
                                                    selectedIconColor = appColors.activeAccent,
                                                    selectedTextColor = appColors.activeAccent,
                                                    indicatorColor = skySurfaceStyle.selectionSurface,
                                                    unselectedIconColor = appColors.textSecondary,
                                                    unselectedTextColor = appColors.textSecondary,
                                                ),
                                                modifier = Modifier.testTag(tab.testTag),
                                            )
                                        }
                                    }
                                }

                                NavHost(
                                    navController = navController,
                                    startDestination = Routes.EXPLORER,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                ) {
                                    composable(Routes.EXPLORER) {
                                        val showingApps = activePaneId in installedApplicationPanes
                                        val filePane = if (activePaneId == PaneId.A) paneA else paneB
                                        val activePane = if (showingApps) filePane.copy(
                                            isSelectionMode = false, selectedPaths = emptySet(),
                                            isSearchActive = false, searchQuery = "",
                                        ) else filePane
                                        val hasBlockingOverlay = activeViewer != null || archiveBrowserTarget != null ||
                                            drawerState.isOpen ||
                                            actionSheetTarget != null ||
                                            showExplorerOverflow ||
                                            showSelectionOverflow ||
                                            showNewFolderDialog ||
                                            showNewFileDialog ||
                                            showNewDocumentDialog ||
                                            renameTarget != null ||
                                            compressTargets != null ||
                                            deleteTargets != null ||
                                            detailsTarget != null ||
                                            sortTargetPaneId != null ||
                                            pendingTransferConfirmation != null ||
                                            operationProgress != null ||
                                            conflictPrompt != null ||
                                            batchResult != null ||
                                            recoveryReport != null ||
                                            showStorageAccessDisclosure

                                        Column(modifier = Modifier.fillMaxSize()) {
                                            Box {
                                                ExplorerTopBar(
                                                    title = stringResource(R.string.app_name),
                                                    activePaneId = activePaneId,
                                                    isSelectionMode = activePane.isSelectionMode,
                                                    selectedCount = activePane.selectedPaths.size,
                                                    selectedTotalBytes = activePane.selectedTotalBytes,
                                                    isSearchActive = activePane.isSearchActive,
                                                    searchQuery = activePane.searchQuery,
                                                    isDualPane = isDualPane,
                                                    onMenuClick = { scope.launch { drawerState.open() } },
                                                    onSearchToggle = { explorerViewModel.toggleSearch(activePaneId) },
                                                    showSearch = !showingApps,
                                                    onSearchQueryChange = { explorerViewModel.updateSearchQuery(it, activePaneId) },
                                                    onDualPaneToggle = { explorerViewModel.toggleDualPane() },
                                                    onMoreClick = { showExplorerOverflow = true },
                                                    onCloseSelection = { explorerViewModel.clearSelection(activePaneId) },
                                                    onSelectAll = { explorerViewModel.selectAll(activePaneId) },
                                                    onInvertSelection = { explorerViewModel.invertSelection(activePaneId) },
                                                    onSelectionMore = { showSelectionOverflow = true },
                                                )

                                                DropdownMenu(
                                                    expanded = showExplorerOverflow,
                                                    onDismissRequest = { showExplorerOverflow = false },
                                                ) {
                                                    if (!showingApps) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_new_folder), fontFamily = NotoSansArabicFontFamily) },
                                                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, null) },
                                                        onClick = { showExplorerOverflow = false; showNewFolderDialog = true },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.doc_new_document_action), fontFamily = NotoSansArabicFontFamily) },
                                                        leadingIcon = { Icon(Icons.Rounded.EditNote, null) },
                                                        onClick = { showExplorerOverflow = false; showNewDocumentDialog = true },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_new_file), fontFamily = NotoSansArabicFontFamily) },
                                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) },
                                                        onClick = { showExplorerOverflow = false; showNewFileDialog = true },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(R.string.ui_sort_pane, activePaneId.name),
                                                                fontFamily = NotoSansArabicFontFamily,
                                                            )
                                                        },
                                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, null) },
                                                        onClick = { showExplorerOverflow = false; sortTargetPaneId = activePaneId },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (activePane.viewMode == PaneViewMode.COMPACT) R.string.pane_view_list
                                                                    else R.string.pane_view_compact
                                                                ) + " (${activePaneId.name})",
                                                                fontFamily = NotoSansArabicFontFamily,
                                                            )
                                                        },
                                                        onClick = {
                                                            showExplorerOverflow = false
                                                            explorerViewModel.togglePaneViewMode(activePaneId)
                                                        },
                                                    )
                                                    }
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                if (settings.showHiddenFiles) stringResource(R.string.ui_hide_hidden) else stringResource(R.string.setting_hidden),
                                                                fontFamily = NotoSansArabicFontFamily,
                                                            )
                                                        },
                                                        onClick = {
                                                            showExplorerOverflow = false
                                                            explorerViewModel.toggleHiddenFiles(!settings.showHiddenFiles)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.ui_refresh), fontFamily = NotoSansArabicFontFamily) },
                                                        leadingIcon = { Icon(Icons.Rounded.Refresh, null) },
                                                        onClick = {
                                                            showExplorerOverflow = false
                                                            if (showingApps) appManagerViewModel.loadAppsAndApks()
                                                            else explorerViewModel.refreshPermissionAndReload()
                                                        },
                                                    )
                                                }

                                                DropdownMenu(
                                                    expanded = showSelectionOverflow,
                                                    onDismissRequest = { showSelectionOverflow = false },
                                                ) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (activePaneId == PaneId.A) R.string.action_copy_to_b
                                                                    else R.string.action_copy_to_a
                                                                ),
                                                                fontFamily = NotoSansArabicFontFamily,
                                                            )
                                                        },
                                                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            explorerViewModel.copyToOppositePane(activePaneId)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (activePaneId == PaneId.A) R.string.action_move_to_b
                                                                    else R.string.action_move_to_a
                                                                ),
                                                                fontFamily = NotoSansArabicFontFamily,
                                                            )
                                                        },
                                                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            explorerViewModel.requestMoveToOppositePane(activePaneId)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_compress_zip), fontFamily = NotoSansArabicFontFamily) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            val paths = activePane.selectedPaths.toList()
                                                            if (paths.isNotEmpty()) {
                                                                compressTargets = activePaneId to paths
                                                            }
                                                        },
                                                    )
                                                    if (activePane.selectedPaths.size == 1) {
                                                        DropdownMenuItem(
                                                            text = { Text(stringResource(R.string.action_rename), fontFamily = NotoSansArabicFontFamily) },
                                                            onClick = {
                                                                showSelectionOverflow = false
                                                                val path = activePane.selectedPaths.firstOrNull()
                                                                val item = activePane.items.find { it.path == path }
                                                                if (item != null) renameTarget = activePaneId to item
                                                            },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_invert_selection), fontFamily = NotoSansArabicFontFamily) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            explorerViewModel.invertSelection(activePaneId)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.action_deselect_all), fontFamily = NotoSansArabicFontFamily) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            explorerViewModel.deselectAll(activePaneId)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.ui_finish_selection), fontFamily = NotoSansArabicFontFamily) },
                                                        onClick = {
                                                            showSelectionOverflow = false
                                                            explorerViewModel.clearSelection(activePaneId)
                                                        },
                                                    )
                                                }
                                            }

                                            val appsNavigation = InstalledAppsNavigation(
                                                visiblePanes = installedApplicationPanes,
                                                open = explorerViewModel::openInstalledApplications,
                                                content = { paneId ->
                                                    val opposite = if (paneId == PaneId.A) PaneId.B else PaneId.A
                                                    val oppositePath = (if (opposite == PaneId.A) paneA else paneB)
                                                        .currentPath.takeIf { opposite !in installedApplicationPanes && it.isNotBlank() }
                                                    val installedUsers by appManagerViewModel.userApps.collectAsStateWithLifecycle()
                                                    val installedLoading by appManagerViewModel.isLoading.collectAsStateWithLifecycle()
                                                    appPaneState.SaveableStateProvider(paneId.name) {
                                                        InstalledApplicationsPane(
                                                            paneId = paneId,
                                                            userApps = installedUsers,
                                                            loading = installedLoading,
                                                            oppositePath = oppositePath,
                                                            roots = storageRoots,
                                                            onActivate = { explorerViewModel.setActivePane(paneId) },
                                                            onListFolders = { path ->
                                                                explorerViewModel.fileRepository.listDirectoryFoldersOnly(
                                                                    path, settings.showHiddenFiles,
                                                                )
                                                            },
                                                            onExport = { apps, destination ->
                                                                localExport = true
                                                                appManagerViewModel.dismissExportResult()
                                                                appManagerViewModel.exportLocally(apps, destination) { paths ->
                                                                    explorerViewModel.refreshAffectedPanes(destination, *paths.toTypedArray())
                                                                }
                                                            },
                                                        )
                                                    }
                                                },
                                            )
                                            CompositionLocalProvider(LocalInstalledAppsNavigation provides appsNavigation) {
                                                ExplorerScreen(
                                                    displayMode = displayMode,
                                                    activePaneId = activePaneId,
                                                    maximizedPane = maximizedPane,
                                                    paneOrder = paneOrder,
                                                    splitFraction = splitFraction,
                                                    paneA = paneA,
                                                    paneB = paneB,
                                                    storageRoots = storageRoots,
                                                    hasAllFilesAccess = hasAllFilesAccess,
                                                    clipboardState = clipboardState,
                                                    hasBlockingOverlay = hasBlockingOverlay,
                                                    onRequestAllFilesAccess = ::requestStorageAccess,
                                                    onActivatePane = { explorerViewModel.setActivePane(it) },
                                                    onSwitchSinglePane = { explorerViewModel.switchSinglePaneTo(it) },
                                                    onRestoreDualPane = { explorerViewModel.restoreDualPane() },
                                                    onSwapPanes = { explorerViewModel.swapPanes() },
                                                    onToggleMaximize = { explorerViewModel.toggleMaximizePane(it) },
                                                    onSplitFractionChange = { frac, persist ->
                                                        explorerViewModel.updateSplitFraction(frac, persist)
                                                    },
                                                    onSwitchRoot = { pId, root -> explorerViewModel.switchStorageRoot(pId, root) },
                                                    onNavigateBreadcrumb = { pId, path -> explorerViewModel.navigateToBreadcrumb(pId, path) },
                                                    onNavigateBack = { pId -> explorerViewModel.navigateBack(pId) },
                                                    onNavigateForward = { pId -> explorerViewModel.navigateForward(pId) },
                                                    onScrollPositionChanged = { pId, idx, off ->
                                                        explorerViewModel.updateScrollPosition(pId, idx, off)
                                                    },
                                                    onTogglePaneViewMode = { pId -> explorerViewModel.togglePaneViewMode(pId) },
                                                    onOpenPaneSort = { pId -> sortTargetPaneId = pId },
                                                    onItemClick = { pId, item ->
                                                        val pane = explorerViewModel.getPane(pId)
                                                        if (pane.isSelectionMode) {
                                                            explorerViewModel.toggleSelection(pId, item.path)
                                                        } else {
                                                            openFileItem(pId, item)
                                                        }
                                                    },
                                                    onItemLongClick = { pId, item ->
                                                        if (ViewerRouting.resolveFileOpenTarget(item) == FileOpenTarget.ARCHIVE) {
                                                            actionSheetTarget = pId to item
                                                        } else {
                                                            explorerViewModel.enterSelectionMode(pId, item.path)
                                                        }
                                                    },
                                                    onItemMoreClick = { pId, item ->
                                                        actionSheetTarget = pId to item
                                                    },
                                                    onPasteClipboard = { explorerViewModel.pasteClipboard(it) },
                                                    onClearClipboard = { explorerViewModel.clearClipboard() },
                                                    onDualCopy = { explorerViewModel.copyToOppositePane(activePaneId) },
                                                    onDualMove = { explorerViewModel.requestMoveToOppositePane(activePaneId) },
                                                    onDualDelete = {
                                                        val paths = activePane.selectedPaths.toList()
                                                        if (paths.isEmpty()) {
                                                            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_select_to_delete)) }
                                                        } else if (settings.confirmBeforeDelete) {
                                                            deleteTargets = activePaneId to paths
                                                        } else {
                                                            explorerViewModel.deletePaths(activePaneId, paths)
                                                        }
                                                    },
                                                    onDualRename = {
                                                        val path = activePane.selectedPaths.firstOrNull()
                                                        val item = activePane.items.find { it.path == path }
                                                        if (item != null) {
                                                            renameTarget = activePaneId to item
                                                        } else {
                                                            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_select_to_rename)) }
                                                        }
                                                    },
                                                    onDualToggleSelect = {
                                                        if (activePane.isSelectionMode) {
                                                            explorerViewModel.clearSelection(activePaneId)
                                                        } else {
                                                            explorerViewModel.enterSelectionMode(activePaneId)
                                                        }
                                                    },
                                                    onDualMore = { showExplorerOverflow = true },
                                                    onSingleSelectionDelete = {
                                                        val paths = activePane.selectedPaths.toList()
                                                        if (paths.isEmpty()) {
                                                            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.ui_select_to_delete)) }
                                                        } else if (settings.confirmBeforeDelete) {
                                                            deleteTargets = activePaneId to paths
                                                        } else {
                                                            explorerViewModel.deletePaths(activePaneId, paths)
                                                        }
                                                    },
                                                    onSingleSelectionCopy = {
                                                        explorerViewModel.setClipboard(
                                                            activePane.selectedPaths.toList(),
                                                            isMove = false,
                                                            paneId = activePaneId,
                                                        )
                                                    },
                                                    onSingleSelectionMove = {
                                                        explorerViewModel.setClipboard(
                                                            activePane.selectedPaths.toList(),
                                                            isMove = true,
                                                            paneId = activePaneId,
                                                        )
                                                    },
                                                    onSingleSelectionShare = {
                                                        val files = activePane.selectedPaths.map { File(it) }.filter { it.isFile }
                                                        FileFormatters.shareFiles(context, files)
                                                    },
                                                    onSingleSelectionMore = { showSelectionOverflow = true },
                                                )
                                            }
                                        }
                                    }

                                    composable(Routes.TREE) {
                                        val treeRoots by treeViewModel.storageRoots.collectAsStateWithLifecycle()
                                        val nodesByRoot by treeViewModel.nodesByRoot.collectAsStateWithLifecycle()
                                        val expandedRoots by treeViewModel.expandedRoots.collectAsStateWithLifecycle()
                                        val selectedTreePath = (if (activePaneId == PaneId.A) paneA else paneB)
                                            .currentPath.takeUnless { activePaneId in installedApplicationPanes }
                                        LaunchedEffect(selectedTreePath) {
                                            treeViewModel.revealFolder(selectedTreePath)
                                        }
                                        LaunchedEffect(settings.showHiddenFiles) {
                                            treeViewModel.refreshTree()
                                        }

                                        FolderTreeScreen(
                                            storageRoots = treeRoots,
                                            nodesByRoot = nodesByRoot,
                                            expandedRoots = expandedRoots,
                                            selectedPath = selectedTreePath,
                                            onToggleRootExpand = { treeViewModel.toggleRootExpand(it) },
                                            onToggleFolderExpand = { r, f -> treeViewModel.toggleFolderExpand(r, f) },
                                            onSelectFolder = { path ->
                                                explorerViewModel.openDirectory(activePaneId, path)
                                                showExplorer()
                                            },
                                            onOpenInExplorer = { path ->
                                                explorerViewModel.openDirectory(activePaneId, path)
                                                showExplorer()
                                            },
                                            onRefresh = { treeViewModel.refreshTree() },
                                            onInstalledApps = {
                                                explorerViewModel.openInstalledApplications(activePaneId)
                                                showExplorer()
                                            },
                                        )
                                    }

                                    composable(Routes.APPS) {
                                        val userApps by appManagerViewModel.userApps.collectAsStateWithLifecycle()
                                        val savedApks by appManagerViewModel.savedApks.collectAsStateWithLifecycle()
                                        val isLoading by appManagerViewModel.isLoading.collectAsStateWithLifecycle()
                                        val selectedTab by appManagerViewModel.selectedTab.collectAsStateWithLifecycle()
                                        val appSearchQuery by appManagerViewModel.searchQuery.collectAsStateWithLifecycle()
                                        val sortOption by appManagerViewModel.sortOption.collectAsStateWithLifecycle()
                                        val selectedPackages by appManagerViewModel.selectedPackages.collectAsStateWithLifecycle()
                                        val exportDirectoryPath by appManagerViewModel.exportDirectoryPath.collectAsStateWithLifecycle()
                                        val exportProgress by appManagerViewModel.exportProgress.collectAsStateWithLifecycle()
                                        val lastExportResult by appManagerViewModel.lastExportResult.collectAsStateWithLifecycle()

                                        AppManagerScreen(
                                            userApps = userApps,
                                            savedApks = savedApks,
                                            isLoading = isLoading,
                                            selectedTab = selectedTab,
                                            searchQuery = appSearchQuery,
                                            sortOption = sortOption,
                                            selectedPackages = selectedPackages,
                                            exportDirectoryPath = exportDirectoryPath,
                                            exportProgress = exportProgress.takeUnless { localExport },
                                            lastExportResult = lastExportResult.takeUnless { localExport },
                                            storageRoots = storageRoots,
                                            paneAPath = paneA.currentPath,
                                            paneBPath = paneB.currentPath,
                                            onListSubfolders = { path ->
                                                explorerViewModel.fileRepository.listDirectoryFoldersOnly(
                                                    path = path,
                                                    showHidden = settings.showHiddenFiles,
                                                )
                                            },
                                            onTabChange = { appManagerViewModel.setTab(it) },
                                            onSearchChange = { appManagerViewModel.setSearchQuery(it) },
                                            onSortChange = { appManagerViewModel.setSortOption(it) },
                                            onTogglePackageSelection = { appManagerViewModel.togglePackageSelection(it) },
                                            onClearSelection = { appManagerViewModel.clearSelection() },
                                            onSelectExportDirectory = { dirPath ->
                                                appManagerViewModel.setExportDirectory(dirPath)
                                            },
                                            onResetDefaultExportDirectory = {
                                                appManagerViewModel.resetDefaultExportDirectory()
                                            },
                                            onExportApk = { app ->
                                                localExport = false
                                                appManagerViewModel.exportApk(app) { exportedPath ->
                                                    explorerViewModel.refreshAffectedPanes(exportedPath)
                                                }
                                            },
                                            onExportSelectedApks = {
                                                localExport = false
                                                appManagerViewModel.exportSelectedApks { exportedPaths ->
                                                    explorerViewModel.refreshAffectedPanes(*exportedPaths.toTypedArray())
                                                }
                                            },
                                            onCancelExport = { appManagerViewModel.cancelExport() },
                                            onDismissExportResult = { appManagerViewModel.dismissExportResult() },
                                            onDeleteSavedApk = { path ->
                                                appManagerViewModel.deleteSavedApk(path) { deletedPath ->
                                                    explorerViewModel.refreshAffectedPanes(deletedPath)
                                                }
                                            },
                                            onRefresh = { appManagerViewModel.loadAppsAndApks() },
                                        )
                                    }

                                    composable(Routes.FAVORITES) {
                                        FavoritesScreen(
                                            favoritePaths = favorites,
                                            storageRoots = storageRoots,
                                            fileRepository = explorerViewModel.fileRepository,
                                            onOpenItem = { item ->
                                                if (item.isDirectory) {
                                                    explorerViewModel.openDirectory(activePaneId, item.path)
                                                    showExplorer()
                                                } else {
                                                    openFileItem(activePaneId, item)
                                                }
                                            },
                                            onOpenStorageRoot = { root ->
                                                explorerViewModel.switchStorageRoot(activePaneId, root)
                                                showExplorer()
                                            },
                                            onRemoveFavorite = { explorerViewModel.toggleFavorite(it) },
                                        )
                                    }

                                    composable(Routes.SETTINGS) {
                                        SettingsScreen(
                                            settings = settings,
                                            language = AppLanguage.current(context),
                                            onLanguageChange = onLanguageChange,
                                            hasAllFilesAccess = hasAllFilesAccess,
                                            onThemeModeChange = { mode ->
                                                scope.launch { explorerViewModel.settingsRepository.setThemeMode(mode) }
                                            },
                                            onToggleDynamicSky = { enabled ->
                                                scope.launch { explorerViewModel.settingsRepository.setDynamicSkyEnabled(enabled) }
                                            },
                                            onToggleSkyAnimation = { enabled ->
                                                scope.launch { explorerViewModel.settingsRepository.setSkyAnimationEnabled(enabled) }
                                            },
                                            onSkyIntensityChange = { intensity ->
                                                scope.launch { explorerViewModel.settingsRepository.setSkyIntensity(intensity) }
                                            },
                                            onToggleShowHidden = { explorerViewModel.toggleHiddenFiles(it) },
                                            onToggleConfirmDelete = { confirm ->
                                                scope.launch { explorerViewModel.settingsRepository.setConfirmBeforeDelete(confirm) }
                                            },
                                            onToggleStartDualPane = { dual ->
                                                scope.launch { explorerViewModel.settingsRepository.setStartInDualPane(dual) }
                                            },
                                            onRequestAllFilesAccess = ::requestStorageAccess,
                                        )
                                    }

                                    composable(Routes.NETWORK) {
                                        SimpleRouteScaffold(
                                            title = stringResource(R.string.net_title),
                                            onBack = { showExplorer() },
                                        ) {
                                            NetworkScreen(
                                                viewModel = networkViewModel,
                                                initialLocalPath = activeLocalFolder(),
                                                onLocalFolderChanged = { path -> explorerViewModel.refreshAffectedPanes(path) },
                                                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                            )
                                        }
                                    }

                                    composable(Routes.SEARCH) {
                                        val searchRoots = remember(storageRoots) {
                                            storageRoots.filter { it.isAccessible && !it.isAppPrivate }.map { File(it.path) }
                                        }
                                        SimpleRouteScaffold(
                                            title = stringResource(R.string.search_storage_title),
                                            onBack = { showExplorer() },
                                        ) {
                                            StorageSearchScreen(
                                                viewModel = storageSearchViewModel,
                                                roots = searchRoots,
                                                onOpen = { item ->
                                                    if (item.isDirectory) {
                                                        explorerViewModel.openDirectory(activePaneId, item.path)
                                                        showExplorer()
                                                    } else {
                                                        openFileItem(activePaneId, item, archivePreview = true)
                                                    }
                                                },
                                                onLocate = { item ->
                                                    val parent = File(item.path).parent
                                                    if (parent != null) {
                                                        explorerViewModel.openDirectory(activePaneId, parent)
                                                        showExplorer()
                                                    }
                                                },
                                            )
                                        }
                                    }

                                    composable(Routes.STORAGE_ANALYZER) {
                                        val activePaneState = if (activePaneId == PaneId.A) paneA else paneB
                                        StorageAnalyzerScreen(
                                            viewModel = storageAnalyzerViewModel,
                                            onNavigateToExplorerPath = { targetPath ->
                                                explorerViewModel.openDirectory(activePaneId, targetPath)
                                                showExplorer()
                                            },
                                            onOpenFilePreview = { item ->
                                                openFileItem(activePaneId, item)
                                            },
                                            onSelectAlternativeRestoreDir = { onDirPicked ->
                                                val currentPath = activePaneState.currentPath
                                                if (currentPath.isNotBlank()) {
                                                    onDirPicked(File(currentPath))
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Fullscreen Built-in Viewers overlay (keeps Explorer/NavHost mounted underneath to preserve paths, selections, and scroll positions)
            when (val viewer = activeViewer) {
                is ActiveViewer.Pdf -> {
                    PdfViewerScreen(
                        filePath = viewer.path,
                        onBack = { activeViewer = null },
                    )
                }
                is ActiveViewer.Images -> {
                    ImageViewerScreen(
                        imagePaths = viewer.paths,
                        initialPath = viewer.initialPath,
                        onDeleteFile = { path -> explorerViewModel.deletePaths(activePaneId, listOf(path)) },
                        onBack = { activeViewer = null },
                        allowDelete = archivePreviewDirectory == null,
                    )
                }
                is ActiveViewer.Video -> {
                    VideoPlayerScreen(
                        videoPaths = viewer.paths,
                        initialPath = viewer.initialPath,
                        onBack = { activeViewer = null },
                    )
                }
                is ActiveViewer.Audio -> {
                    AudioPlayerScreen(
                        state = audioState,
                        onTogglePlayPause = { audioController.togglePlayPause() },
                        onSeekTo = { audioController.seekTo(it) },
                        onPrevious = { audioController.skipToPrevious() },
                        onNext = { audioController.skipToNext() },
                        onSelectTrack = { audioController.selectTrackAt(it) },
                        onToggleShuffle = { audioController.toggleShuffle() },
                        onCycleRepeat = { audioController.cycleRepeatMode() },
                        onStop = {
                            audioController.stopAndRelease()
                            activeViewer = null
                        },
                        onMinimize = { activeViewer = null },
                    )
                }
                is ActiveViewer.Text -> {
                    TextViewerScreen(
                        filePath = viewer.path,
                        initialEditMode = viewer.initialEditMode,
                        onFileSaved = { savedPath ->
                            val dir = File(savedPath).parent ?: explorerViewModel.filesystemPath(activePaneId).orEmpty()
                            explorerViewModel.refreshAffectedPanes(dir, savedPath)
                        },
                        onBack = { activeViewer = null },
                    )
                }
                is ActiveViewer.Docx -> {
                    DocxEditorScreen(
                        filePath = viewer.path,
                        initialEditMode = viewer.initialEditMode,
                        onFileSaved = { savedPath ->
                            val dir = File(savedPath).parent ?: explorerViewModel.filesystemPath(activePaneId).orEmpty()
                            explorerViewModel.refreshAffectedPanes(dir, savedPath)
                        },
                        onBack = { activeViewer = null },
                    )
                }
                is ActiveViewer.Xlsx -> {
                    XlsxEditorScreen(
                        filePath = viewer.path,
                        initialEditMode = viewer.initialEditMode,
                        onFileSaved = { savedPath ->
                            val dir = File(savedPath).parent ?: explorerViewModel.filesystemPath(activePaneId).orEmpty()
                            explorerViewModel.refreshAffectedPanes(dir, savedPath)
                        },
                        onBack = { activeViewer = null },
                    )
                }
                null -> Unit
            }
            }

            // Bottom Sheet for Single File/Folder Actions
            actionSheetTarget?.let { (paneId, item) ->
                FileActionBottomSheet(
                    item = item,
                    isFavorite = favorites.contains(item.path),
                    isDualPane = isDualPane,
                    paneId = paneId,
                    onDismiss = { actionSheetTarget = null },
                    onOpen = { openFileItem(paneId, item) },
                    onOpenWith = { openExternalChooser(File(item.path)) },
                    onCopy = {
                        if (isDualPane) {
                            explorerViewModel.copyToOppositePane(paneId, listOf(item.path))
                        } else {
                            explorerViewModel.setClipboard(listOf(item.path), isMove = false, paneId = paneId)
                        }
                    },
                    onMove = {
                        if (isDualPane) {
                            explorerViewModel.requestMoveToOppositePane(paneId, listOf(item.path))
                        } else {
                            explorerViewModel.setClipboard(listOf(item.path), isMove = true, paneId = paneId)
                        }
                    },
                    onRename = { renameTarget = paneId to item },
                    onShare = { FileFormatters.shareFiles(context, listOf(File(item.path))) },
                    onSaveToCloud = {
                        saveToCloudSource = File(item.path)
                        runCatching { saveToCloudLauncher.launch(item.name) }.onFailure {
                            saveToCloudSource = null
                            scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.err_no_external_app)) }
                        }
                    },
                    onCompress = { compressTargets = paneId to listOf(item.path) },
                    onExtract = {
                        archiveExtractOnOpen = true
                        archiveBrowserTarget = paneId to item.path
                    },
                    onToggleFavorite = { explorerViewModel.toggleFavorite(item.path) },
                    onDetails = {
                        scope.launch {
                            detailsTarget = explorerViewModel.loadDetails(item.path)
                        }
                    },
                    onDelete = {
                        if (settings.confirmBeforeDelete) {
                            deleteTargets = paneId to listOf(item.path)
                        } else {
                            explorerViewModel.deletePaths(paneId, listOf(item.path))
                        }
                    },
                )
            }

            if (showNewFolderDialog) {
                TextInputDialog(
                    title = stringResource(R.string.action_new_folder),
                    label = stringResource(R.string.ui_folder_name),
                    validator = { explorerViewModel.validateNewEntryName(it) },
                    onDismiss = { showNewFolderDialog = false },
                    onConfirm = { name -> explorerViewModel.createFolder(activePaneId, name) },
                )
            }

            if (showNewFileDialog) {
                TextInputDialog(
                    title = stringResource(R.string.action_new_file),
                    label = stringResource(R.string.ui_file_name_hint),
                    validator = { explorerViewModel.validateNewEntryName(it) },
                    onDismiss = { showNewFileDialog = false },
                    onConfirm = { name -> explorerViewModel.createFile(activePaneId, name) },
                )
            }

            if (showNewDocumentDialog) {
                NewDocumentDialog(
                    validator = { kind, rawName ->
                        val normalized = explorerViewModel.normalizeDocumentFileName(rawName, kind)
                        explorerViewModel.validateNewEntryName(normalized)
                    },
                    onDismiss = { showNewDocumentDialog = false },
                    onConfirm = { kind, rawName ->
                        explorerViewModel.createDocument(activePaneId, kind, rawName) { created ->
                            activeViewer = when (kind) {
                                NewDocumentKind.TXT, NewDocumentKind.CSV ->
                                    ActiveViewer.Text(created.absolutePath, initialEditMode = true)
                                NewDocumentKind.DOCX ->
                                    ActiveViewer.Docx(created.absolutePath, initialEditMode = true)
                                NewDocumentKind.XLSX ->
                                    ActiveViewer.Xlsx(created.absolutePath, initialEditMode = true)
                            }
                        }
                    },
                )
            }

            renameTarget?.let { (paneId, item) ->
                RenameItemDialog(
                    item = item,
                    validator = { newName -> explorerViewModel.validateRename(item, newName) },
                    onDismiss = { renameTarget = null },
                    onConfirm = { newName -> explorerViewModel.renameItem(paneId, item.path, newName) },
                )
            }

            compressTargets?.let { (paneId, paths) ->
                val defaultZipName = if (paths.size == 1) "${File(paths.first()).nameWithoutExtension}.zip" else "Archive.zip"
                TextInputDialog(
                    title = stringResource(R.string.action_compress_zip),
                    label = stringResource(R.string.ui_archive_name),
                    initialValue = defaultZipName,
                    validator = { explorerViewModel.validateNewEntryName(it) },
                    onDismiss = { compressTargets = null },
                    onConfirm = { archiveName -> explorerViewModel.compressPaths(paneId, paths, archiveName) },
                )
            }

            archiveBrowserTarget?.let { (sourcePaneId, archivePath) ->
                val oppositePaneId = if (sourcePaneId == PaneId.A) PaneId.B else PaneId.A
                val sourcePath = (if (sourcePaneId == PaneId.A) paneA else paneB).currentPath
                val oppositePath = (if (oppositePaneId == PaneId.A) paneA else paneB).currentPath
                val destinations = buildList {
                    if (sourcePaneId !in installedApplicationPanes && sourcePath.isNotBlank()) add(ArchiveDestination(context.getString(R.string.ui_pane, sourcePaneId.name), sourcePath))
                    if (isDualPane && oppositePaneId !in installedApplicationPanes && oppositePath.isNotBlank()) add(ArchiveDestination(context.getString(R.string.ui_pane, oppositePaneId.name), oppositePath))
                }
                ArchiveBrowserDialog(
                    archiveName = File(archivePath).name,
                    entries = archiveBrowserEntries,
                    destinations = destinations,
                    isLoading = archiveBrowserLoading,
                    errorMessage = archiveBrowserError,
                    showExtractionInitially = archiveExtractOnOpen,
                    showBrowser = activeViewer == null,
                    isOpeningPreview = archivePreviewRequest != null || archivePreviewDirectory != null,
                    previewError = archivePreviewError,
                    onDismiss = { archiveBrowserTarget = null },
                    onUnlock = {
                        archiveUnlockPassword = it
                        archiveUnlockAttempt++
                    },
                    onPreview = { entry, password ->
                        val category = FileCategory.fromNameAndMime(entry.name, false, null)
                        val item = FileItem(entry.name, entry.name, false, entry.sizeBytes, 0L, category = category)
                        archivePreviewError = when (ViewerRouting.resolveFileOpenTarget(item)) {
                            FileOpenTarget.EXTERNAL, FileOpenTarget.ARCHIVE, FileOpenTarget.DIRECTORY ->
                                context.getString(R.string.archive_preview_unsupported)
                            else -> if (entry.sizeBytes !in 0..(32L * 1024 * 1024)) context.getString(R.string.archive_preview_size) else null
                        }
                        if (archivePreviewError == null) archivePreviewRequest = entry to password
                    },
                    onExtract = { selected, destination, password ->
                        explorerViewModel.extractArchive(sourcePaneId, archivePath, destination, selected, password)
                        archiveBrowserTarget = null
                    },
                )
            }

            deleteTargets?.let { (paneId, paths) ->
                val singleName = if (paths.size == 1) File(paths.first()).name else null
                val hasDirectory = paths.any { File(it).isDirectory }
                ConfirmDeleteDialog(
                    count = paths.size,
                    singleName = singleName,
                    containsDirectory = hasDirectory,
                    onDismiss = { deleteTargets = null },
                    onConfirm = { explorerViewModel.deletePaths(paneId, paths) },
                )
            }

            if (localExport) {
                appExportProgress?.let { progress ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.device_app_exporting,
                            progress.currentAppName, progress.currentIndex, progress.totalApps)) },
                        text = { androidx.compose.material3.LinearProgressIndicator(progress = { progress.fraction }) },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = appManagerViewModel::cancelExport) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        },
                    )
                }
                appExportResult?.let { result ->
                    val message = stringResource(R.string.device_app_export_done, result.exportedFiles.size)
                    val cancelledMessage = stringResource(R.string.action_cancel)
                    LaunchedEffect(result) {
                        appManagerViewModel.dismissExportResult()
                        localExport = false
                        val details = listOfNotNull(
                            message,
                            result.failedApps.takeIf { it.isNotEmpty() }?.joinToString(),
                            cancelledMessage.takeIf { result.wasCancelled },
                        )
                        snackbarHostState.showSnackbar(details.joinToString(" · "))
                    }
                }
            }

            operationProgress?.let { progress ->
                OperationProgressDialog(
                    progress = progress,
                    onCancel = { explorerViewModel.cancelActiveOperation() },
                )
            }

            conflictPrompt?.let { conflict ->
                ConflictResolutionDialog(
                    conflict = conflict,
                    onDecision = { decision -> explorerViewModel.resolveConflict(decision) },
                )
            }

            batchResult?.let { result ->
                BatchResultDialog(
                    result = result,
                    onDismiss = { explorerViewModel.dismissBatchResult() },
                )
            }

            recoveryReport?.let { report ->
                RecoveryReportDialog(
                    report = report,
                    onDismiss = { explorerViewModel.dismissRecoveryReport() },
                )
            }

            detailsTarget?.let { details ->
                FilePropertiesDialog(
                    details = details,
                    onDismiss = { detailsTarget = null },
                )
            }

            pendingTransferConfirmation?.let { pending ->
                ConfirmCrossPaneTransferDialog(
                    confirmation = pending,
                    onDismiss = { explorerViewModel.dismissPendingTransfer() },
                    onConfirm = { explorerViewModel.confirmPendingTransfer() },
                )
            }

            sortTargetPaneId?.let { targetPaneId ->
                val targetPane = if (targetPaneId == PaneId.A) paneA else paneB
                SortOptionsDialog(
                    paneId = targetPaneId,
                    showApplyToBoth = isDualPane,
                    currentField = targetPane.sortField,
                    currentOrder = targetPane.sortOrder,
                    onDismiss = { sortTargetPaneId = null },
                    onApply = { field, order, applyToBoth ->
                        explorerViewModel.updateSort(
                            field = field,
                            order = order,
                            paneId = targetPaneId,
                            applyToBoth = applyToBoth,
                        )
                    },
                )
            }

            if (showStorageAccessDisclosure) {
                AllFilesAccessDisclosureDialog(
                    onDismiss = { showStorageAccessDisclosure = false },
                    onContinue = {
                        showStorageAccessDisclosure = false
                        launchSystemStorageAccessSettings()
                    },
                )
            }
        }
    }
}

@Composable
private fun SimpleRouteScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle.current
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skySurfaceStyle.screenBackdrop),
    ) {
        androidx.compose.material3.Surface(color = skySurfaceStyle.topBarSurface, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.testTag("route_back")) {
                    Icon(
                        androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.net_back),
                    )
                }
                Text(
                    text = title,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) { content() }
    }
}
