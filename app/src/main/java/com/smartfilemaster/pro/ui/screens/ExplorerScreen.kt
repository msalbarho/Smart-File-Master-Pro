package com.smartfilemaster.pro.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.ClipboardState
import com.smartfilemaster.pro.model.ExplorerDisplayMode
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PaneOrder
import com.smartfilemaster.pro.model.PaneState
import com.smartfilemaster.pro.model.PaneViewMode
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.oppositePane
import com.smartfilemaster.pro.model.orderedPaneIds
import com.smartfilemaster.pro.ui.components.BreadcrumbBar
import com.smartfilemaster.pro.ui.components.ContextualSelectionBottomBar
import com.smartfilemaster.pro.ui.components.FileItemRow
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

@Composable
fun ExplorerScreen(
    displayMode: ExplorerDisplayMode,
    activePaneId: PaneId,
    maximizedPane: PaneId?,
    paneOrder: PaneOrder,
    splitFraction: Float,
    paneA: PaneState,
    paneB: PaneState,
    storageRoots: List<StorageRoot>,
    hasAllFilesAccess: Boolean,
    clipboardState: ClipboardState,
    hasBlockingOverlay: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onActivatePane: (PaneId) -> Unit,
    onSwitchSinglePane: (PaneId) -> Unit,
    onRestoreDualPane: () -> Unit,
    onSwapPanes: () -> Unit,
    onToggleMaximize: (PaneId) -> Unit,
    onSplitFractionChange: (Float, Boolean) -> Unit,
    onSwitchRoot: (PaneId, StorageRoot) -> Unit,
    onNavigateBreadcrumb: (PaneId, String) -> Unit,
    onNavigateBack: (PaneId) -> Boolean,
    onNavigateForward: (PaneId) -> Boolean,
    onScrollPositionChanged: (PaneId, Int, Int) -> Unit,
    onTogglePaneViewMode: (PaneId) -> Unit,
    onOpenPaneSort: (PaneId) -> Unit,
    onItemClick: (PaneId, FileItem) -> Unit,
    onItemLongClick: (PaneId, FileItem) -> Unit,
    onItemMoreClick: (PaneId, FileItem) -> Unit,
    onPasteClipboard: (PaneId) -> Unit,
    onClearClipboard: () -> Unit,
    onDualCopy: () -> Unit,
    onDualMove: () -> Unit,
    onDualDelete: () -> Unit,
    onDualRename: () -> Unit,
    onDualToggleSelect: () -> Unit,
    onDualMore: () -> Unit,
    onSingleSelectionDelete: () -> Unit,
    onSingleSelectionCopy: () -> Unit,
    onSingleSelectionMove: () -> Unit,
    onSingleSelectionShare: () -> Unit,
    onSingleSelectionMore: () -> Unit,
) {
    val activePane = if (activePaneId == PaneId.A) paneA else paneB
    val installedAppsPanes = LocalInstalledAppsNavigation.current?.visiblePanes.orEmpty()
    val activeShowsApps = activePaneId in installedAppsPanes
    val canActiveNavigateBack = activeShowsApps || activePane.isSelectionMode ||
        activePane.isSearchActive ||
        activePane.backStack.isNotEmpty() ||
        (activePane.currentPath != activePane.rootPath && activePane.rootPath.isNotEmpty())

    BackHandler(enabled = canActiveNavigateBack && !hasBlockingOverlay) {
        onNavigateBack(activePaneId)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val renderDualPane = displayMode == ExplorerDisplayMode.DUAL_PANE

        Column(modifier = Modifier.fillMaxSize()) {
            if (!hasAllFilesAccess) {
                CompactPermissionBanner(onGrantClick = onRequestAllFilesAccess)
            }

            if (clipboardState.paths.isNotEmpty() && !activeShowsApps) {
                val opposite = oppositePane(activePaneId)
                val oppositePaneState = if (opposite == PaneId.A) paneA else paneB
                ClipboardActionBar(
                    clipboardState = clipboardState,
                    activePaneId = activePaneId,
                    canPasteOpposite = opposite !in installedAppsPanes && oppositePaneState.currentPath.isNotBlank(),
                    onPasteHere = { onPasteClipboard(activePaneId) },
                    onPasteOpposite = { onPasteClipboard(opposite) },
                    onClear = onClearClipboard,
                )
            }

            if (!renderDualPane) {
                SinglePaneContent(
                    activePaneId = activePaneId,
                    paneOrder = paneOrder,
                    paneA = paneA,
                    paneB = paneB,
                    storageRoots = storageRoots,
                    hasBlockingOverlay = hasBlockingOverlay,
                    onActivatePane = onActivatePane,
                    onSwitchSinglePane = onSwitchSinglePane,
                    onSwitchRoot = onSwitchRoot,
                    onNavigateBreadcrumb = onNavigateBreadcrumb,
                    onNavigateBack = onNavigateBack,
                    onNavigateForward = onNavigateForward,
                    onScrollPositionChanged = onScrollPositionChanged,
                    onTogglePaneViewMode = onTogglePaneViewMode,
                    onOpenPaneSort = onOpenPaneSort,
                    onItemClick = onItemClick,
                    onItemLongClick = onItemLongClick,
                    onItemMoreClick = onItemMoreClick,
                    modifier = Modifier.weight(1f),
                )
                ContextualSelectionBottomBar(
                    visible = activePane.isSelectionMode,
                    onDelete = onSingleSelectionDelete,
                    onCopy = onSingleSelectionCopy,
                    onMove = onSingleSelectionMove,
                    onShare = onSingleSelectionShare,
                    onMore = onSingleSelectionMore,
                )
            } else {
                DualPaneContent(
                    activePaneId = activePaneId,
                    maximizedPane = maximizedPane,
                    paneOrder = paneOrder,
                    splitFraction = splitFraction,
                    paneA = paneA,
                    paneB = paneB,
                    storageRoots = storageRoots,
                    onActivatePane = onActivatePane,
                    onRestoreDualPane = onRestoreDualPane,
                    onSwapPanes = onSwapPanes,
                    onToggleMaximize = onToggleMaximize,
                    onSplitFractionChange = onSplitFractionChange,
                    onSwitchRoot = onSwitchRoot,
                    onNavigateBreadcrumb = onNavigateBreadcrumb,
                    onNavigateBack = onNavigateBack,
                    onNavigateForward = onNavigateForward,
                    onScrollPositionChanged = onScrollPositionChanged,
                    onTogglePaneViewMode = onTogglePaneViewMode,
                    onOpenPaneSort = onOpenPaneSort,
                    onItemClick = onItemClick,
                    onItemLongClick = onItemLongClick,
                    onItemMoreClick = onItemMoreClick,
                    modifier = Modifier.weight(1f),
                )
                if (!activeShowsApps) DualPaneBottomToolbar(
                    activePaneId = activePaneId,
                    onCopy = onDualCopy,
                    onMove = onDualMove,
                    onDelete = onDualDelete,
                    onRename = onDualRename,
                    onSelect = onDualToggleSelect,
                    onMore = onDualMore,
                )
            }
        }
    }
}

@Composable
private fun CompactPermissionBanner(onGrantClick: () -> Unit) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(skySurfaceStyle.selectionSurface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.LockOpen,
            contentDescription = null,
            tint = appColors.activeAccent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.permission_banner_text),
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 12.sp,
            color = appColors.textPrimary,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onGrantClick,
            modifier = Modifier.testTag("grant_storage_permission_button"),
        ) {
            Text(
                text = stringResource(R.string.action_grant_permission),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                color = appColors.activeAccent,
            )
        }
    }
}

@Composable
private fun ClipboardActionBar(
    clipboardState: ClipboardState,
    activePaneId: PaneId,
    canPasteOpposite: Boolean,
    onPasteHere: () -> Unit,
    onPasteOpposite: () -> Unit,
    onClear: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val labelRes = if (clipboardState.isMove) R.string.clipboard_cut_label else R.string.clipboard_copy_label
    val opposite = oppositePane(activePaneId)
    val oppositeRes = if (opposite == PaneId.A) R.string.clipboard_paste_opposite_a else R.string.clipboard_paste_opposite_b

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(skySurfaceStyle.selectionSurface)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.ContentPaste,
            contentDescription = null,
            tint = appColors.activeAccent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = stringResource(labelRes, clipboardState.paths.size),
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 12.5.sp,
            color = appColors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onPasteHere, modifier = Modifier.testTag("paste_button")) {
            Text(
                text = stringResource(R.string.clipboard_paste_here),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
            )
        }
        if (canPasteOpposite) {
            TextButton(onClick = onPasteOpposite, modifier = Modifier.testTag("paste_opposite_button")) {
                Text(
                    text = stringResource(oppositeRes),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }
        IconButton(onClick = onClear, modifier = Modifier.testTag("clear_clipboard_button")) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_cancel), tint = appColors.textSecondary)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SinglePaneContent(
    activePaneId: PaneId,
    paneOrder: PaneOrder,
    paneA: PaneState,
    paneB: PaneState,
    storageRoots: List<StorageRoot>,
    hasBlockingOverlay: Boolean,
    onActivatePane: (PaneId) -> Unit,
    onSwitchSinglePane: (PaneId) -> Unit,
    onSwitchRoot: (PaneId, StorageRoot) -> Unit,
    onNavigateBreadcrumb: (PaneId, String) -> Unit,
    onNavigateBack: (PaneId) -> Boolean,
    onNavigateForward: (PaneId) -> Boolean,
    onScrollPositionChanged: (PaneId, Int, Int) -> Unit,
    onTogglePaneViewMode: (PaneId) -> Unit,
    onOpenPaneSort: (PaneId) -> Unit,
    onItemClick: (PaneId, FileItem) -> Unit,
    onItemLongClick: (PaneId, FileItem) -> Unit,
    onItemMoreClick: (PaneId, FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val orderedIds = remember(paneOrder) { orderedPaneIds(paneOrder) }
    val activePaneIdUpdated by rememberUpdatedState(activePaneId)
    val onActivatePaneUpdated by rememberUpdatedState(onActivatePane)
    val targetPage = orderedIds.indexOf(activePaneId).coerceAtLeast(0)
    val pagerState = rememberPagerState(initialPage = targetPage, pageCount = { orderedIds.size })
    val activePane = if (activePaneId == PaneId.A) paneA else paneB

    LaunchedEffect(targetPage) {
        if (pagerState.currentPage != targetPage) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    LaunchedEffect(pagerState, orderedIds) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .filter { (_, isScrolling) -> !isScrolling }
            .map { (page, _) -> page }
            .distinctUntilChanged()
            .drop(1)
            .collect { page ->
                val settledId = orderedIds.getOrNull(page)
                if (settledId != null && settledId != activePaneIdUpdated) {
                    onActivatePaneUpdated(settledId)
                }
            }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // A / B Pane Switcher Tabs in Single-Pane Mode
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .background(skySurfaceStyle.topBarSurface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            orderedIds.forEach { id ->
                val pane = if (id == PaneId.A) paneA else paneB
                val isSelected = activePaneId == id
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (isSelected) appColors.activeAccent.copy(alpha = 0.25f) else Color.Transparent)
                        .clickable { onSwitchSinglePane(id) }
                        .testTag("single_pane_tab_${id.name}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(if (id == PaneId.A) R.string.pane_a else R.string.pane_b),
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 13.sp,
                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.72f),
                        )
                        if (pane.selectedPaths.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(appColors.folderGold)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "${pane.selectedPaths.size}",
                                    fontFamily = RobotoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    color = appColors.topBar,
                                )
                            }
                        }
                    }
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(appColors.folderGold),
                        )
                    }
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            userScrollEnabled = !activePane.isSelectionMode && !hasBlockingOverlay,
            key = { page -> orderedIds[page].name },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("single_pane_pager"),
        ) { page ->
            val id = orderedIds[page]
            val pane = if (id == PaneId.A) paneA else paneB
            SinglePanePage(
                pane = pane,
                storageRoots = storageRoots,
                onSwitchRoot = { onSwitchRoot(id, it) },
                onNavigateBreadcrumb = { onNavigateBreadcrumb(id, it) },
                onNavigateBack = { onNavigateBack(id) },
                onNavigateForward = { onNavigateForward(id) },
                onScrollPositionChanged = { idx, off -> onScrollPositionChanged(id, idx, off) },
                onTogglePaneViewMode = { onTogglePaneViewMode(id) },
                onOpenPaneSort = { onOpenPaneSort(id) },
                onItemClick = { onItemClick(id, it) },
                onItemLongClick = { onItemLongClick(id, it) },
                onItemMoreClick = { onItemMoreClick(id, it) },
            )
        }
    }
}

@Composable
private fun SinglePanePage(
    pane: PaneState,
    storageRoots: List<StorageRoot>,
    onSwitchRoot: (StorageRoot) -> Unit,
    onNavigateBreadcrumb: (String) -> Unit,
    onNavigateBack: () -> Boolean,
    onNavigateForward: () -> Boolean,
    onScrollPositionChanged: (Int, Int) -> Unit,
    onTogglePaneViewMode: () -> Unit,
    onOpenPaneSort: () -> Unit,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMoreClick: (FileItem) -> Unit,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    var showRootMenu by remember { mutableStateOf(false) }
    val appsNavigation = LocalInstalledAppsNavigation.current
    val showsApps = pane.id in appsNavigation?.visiblePanes.orEmpty()
    val canGoBack = showsApps || pane.backStack.isNotEmpty() || (pane.currentPath != pane.rootPath && pane.rootPath.isNotEmpty())
    val canGoForward = pane.forwardStack.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(skySurfaceStyle.headerStripSurface)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = (storageRoots.size > 1 || appsNavigation != null)) { showRootMenu = true }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showsApps) stringResource(R.string.device_installed_apps)
                            else pane.rootTitle.ifEmpty { stringResource(R.string.internal_storage) },
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = appColors.activeAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if ((storageRoots.size > 1 || appsNavigation != null)) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = stringResource(R.string.ui_switch_storage),
                            tint = appColors.activeAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                DropdownMenu(expanded = showRootMenu, onDismissRequest = { showRootMenu = false }) {
                    DeviceStorageMenuContent(
                        roots = storageRoots,
                        onRoot = { root -> showRootMenu = false; onSwitchRoot(root) },
                        onApps = appsNavigation?.let { navigation ->
                            { showRootMenu = false; navigation.open(pane.id) }
                        },
                    )
                }
            }

            IconButton(
                onClick = onOpenPaneSort,
                modifier = Modifier.size(36.dp).testTag("pane_sort_${pane.id.name}"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = stringResource(R.string.ui_sort_pane, pane.id.name),
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(
                onClick = onTogglePaneViewMode,
                modifier = Modifier.size(36.dp).testTag("pane_view_${pane.id.name}"),
            ) {
                Icon(
                    imageVector = if (pane.viewMode == PaneViewMode.COMPACT) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.ViewAgenda,
                    contentDescription = stringResource(
                        if (pane.viewMode == PaneViewMode.COMPACT) R.string.pane_view_list else R.string.pane_view_compact
                    ),
                    tint = appColors.textSecondary,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (showsApps) {
            BreadcrumbBar(
                rootTitle = stringResource(R.string.device_installed_apps),
                rootPath = "",
                currentPath = "",
                onNavigatePath = {},
                canGoBack = true,
                onNavigateBack = { onNavigateBack() },
            )
            Box(Modifier.weight(1f)) { appsNavigation?.content?.invoke(pane.id) }
            return@Column
        }

        BreadcrumbBar(
            rootTitle = pane.rootTitle,
            rootPath = pane.rootPath,
            currentPath = pane.currentPath,
            onNavigatePath = onNavigateBreadcrumb,
            canGoBack = canGoBack,
            onNavigateBack = { onNavigateBack() },
            canGoForward = canGoForward,
            onNavigateForward = { onNavigateForward() },
        )

        if (pane.isSearching) {
            LinearProgressIndicator(
                color = appColors.activeAccent,
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        }

        if (pane.isSearchActive && pane.searchResults != null) {
            SearchResultList(
                results = pane.searchResults,
                selectedPaths = pane.selectedPaths,
                isSelectionMode = pane.isSelectionMode,
                compact = pane.viewMode == PaneViewMode.COMPACT,
                onItemClick = onItemClick,
                onItemLongClick = onItemLongClick,
                onItemMoreClick = onItemMoreClick,
                modifier = Modifier.weight(1f),
            )
        } else {
            PaneFileList(
                pane = pane,
                compact = pane.viewMode == PaneViewMode.COMPACT,
                onScrollPositionChanged = onScrollPositionChanged,
                onItemClick = onItemClick,
                onItemLongClick = onItemLongClick,
                onItemMoreClick = onItemMoreClick,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DualPaneContent(
    activePaneId: PaneId,
    maximizedPane: PaneId?,
    paneOrder: PaneOrder,
    splitFraction: Float,
    paneA: PaneState,
    paneB: PaneState,
    storageRoots: List<StorageRoot>,
    onActivatePane: (PaneId) -> Unit,
    onRestoreDualPane: () -> Unit,
    onSwapPanes: () -> Unit,
    onToggleMaximize: (PaneId) -> Unit,
    onSplitFractionChange: (Float, Boolean) -> Unit,
    onSwitchRoot: (PaneId, StorageRoot) -> Unit,
    onNavigateBreadcrumb: (PaneId, String) -> Unit,
    onNavigateBack: (PaneId) -> Boolean,
    onNavigateForward: (PaneId) -> Boolean,
    onScrollPositionChanged: (PaneId, Int, Int) -> Unit,
    onTogglePaneViewMode: (PaneId) -> Unit,
    onOpenPaneSort: (PaneId) -> Unit,
    onItemClick: (PaneId, FileItem) -> Unit,
    onItemLongClick: (PaneId, FileItem) -> Unit,
    onItemMoreClick: (PaneId, FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val orderedIds = remember(paneOrder) { orderedPaneIds(paneOrder) }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val totalWidthDp = maxWidth
        val isWideAdjustable = totalWidthDp >= 600.dp
        val minFrac = if (isWideAdjustable) (240f / totalWidthDp.value).coerceIn(0.28f, 0.48f) else 0.5f
        val effectiveSplit = if (isWideAdjustable) splitFraction.coerceIn(minFrac, 1f - minFrac) else 0.5f
        var liveFraction by remember(effectiveSplit) { mutableFloatStateOf(effectiveSplit) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Dual Pane Header Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(skySurfaceStyle.topBarSurface),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (maximizedPane != null) {
                    val pane = if (maximizedPane == PaneId.A) paneA else paneB
                    PaneHeaderTab(
                        paneId = maximizedPane,
                        label = stringResource(if (maximizedPane == PaneId.A) R.string.pane_a else R.string.pane_b),
                        selectedCount = pane.selectedPaths.size,
                        isActive = true,
                        isMaximized = true,
                        onSelect = { onActivatePane(maximizedPane) },
                        onToggleMaximize = { onToggleMaximize(maximizedPane) },
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRestoreDualPane,
                        modifier = Modifier.testTag("restore_dual_pane_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_restore_dual_pane),
                            fontFamily = NotoSansArabicFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = appColors.folderGold,
                        )
                    }
                } else {
                    val firstId = orderedIds[0]
                    val secondId = orderedIds[1]
                    val firstPane = if (firstId == PaneId.A) paneA else paneB
                    val secondPane = if (secondId == PaneId.A) paneA else paneB

                    PaneHeaderTab(
                        paneId = firstId,
                        label = stringResource(if (firstId == PaneId.A) R.string.pane_a else R.string.pane_b),
                        selectedCount = firstPane.selectedPaths.size,
                        isActive = activePaneId == firstId,
                        isMaximized = false,
                        onSelect = { onActivatePane(firstId) },
                        onToggleMaximize = { onToggleMaximize(firstId) },
                        modifier = Modifier.weight(if (isWideAdjustable) liveFraction else 1f),
                    )
                    IconButton(
                        onClick = onSwapPanes,
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("swap_panes_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = stringResource(R.string.cd_swap_panes),
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    PaneHeaderTab(
                        paneId = secondId,
                        label = stringResource(if (secondId == PaneId.A) R.string.pane_a else R.string.pane_b),
                        selectedCount = secondPane.selectedPaths.size,
                        isActive = activePaneId == secondId,
                        isMaximized = false,
                        onSelect = { onActivatePane(secondId) },
                        onToggleMaximize = { onToggleMaximize(secondId) },
                        modifier = Modifier.weight(if (isWideAdjustable) 1f - liveFraction else 1f),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("dual_pane_row"),
            ) {
                if (maximizedPane != null) {
                    val pane = if (maximizedPane == PaneId.A) paneA else paneB
                    DualSinglePaneColumn(
                        pane = pane,
                        isActive = true,
                        compact = pane.viewMode == PaneViewMode.COMPACT,
                        storageRoots = storageRoots,
                        onActivate = { onActivatePane(maximizedPane) },
                        onSwitchRoot = { onSwitchRoot(maximizedPane, it) },
                        onNavigateBreadcrumb = { onNavigateBreadcrumb(maximizedPane, it) },
                        onNavigateBack = { onNavigateBack(maximizedPane) },
                        onNavigateForward = { onNavigateForward(maximizedPane) },
                        onScrollPositionChanged = { idx, off -> onScrollPositionChanged(maximizedPane, idx, off) },
                        onTogglePaneViewMode = { onTogglePaneViewMode(maximizedPane) },
                        onOpenPaneSort = { onOpenPaneSort(maximizedPane) },
                        onItemClick = { onItemClick(maximizedPane, it) },
                        onItemLongClick = { onItemLongClick(maximizedPane, it) },
                        onItemMoreClick = { onItemMoreClick(maximizedPane, it) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                } else {
                    val firstId = orderedIds[0]
                    val secondId = orderedIds[1]
                    val firstPane = if (firstId == PaneId.A) paneA else paneB
                    val secondPane = if (secondId == PaneId.A) paneA else paneB
                    val forceCompactNarrow = !isWideAdjustable

                    DualSinglePaneColumn(
                        pane = firstPane,
                        isActive = activePaneId == firstId,
                        compact = forceCompactNarrow || firstPane.viewMode == PaneViewMode.COMPACT,
                        storageRoots = storageRoots,
                        onActivate = { onActivatePane(firstId) },
                        onSwitchRoot = { onSwitchRoot(firstId, it) },
                        onNavigateBreadcrumb = { onNavigateBreadcrumb(firstId, it) },
                        onNavigateBack = { onNavigateBack(firstId) },
                        onNavigateForward = { onNavigateForward(firstId) },
                        onScrollPositionChanged = { idx, off -> onScrollPositionChanged(firstId, idx, off) },
                        onTogglePaneViewMode = { onTogglePaneViewMode(firstId) },
                        onOpenPaneSort = { onOpenPaneSort(firstId) },
                        onItemClick = { onItemClick(firstId, it) },
                        onItemLongClick = { onItemLongClick(firstId, it) },
                        onItemMoreClick = { onItemMoreClick(firstId, it) },
                        modifier = Modifier
                            .weight(if (isWideAdjustable) liveFraction else 1f)
                            .fillMaxHeight()
                            .testTag("pane_column_${firstId.name}"),
                    )

                    if (isWideAdjustable) {
                        val totalWidthPx = with(density) { totalWidthDp.toPx() }
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .fillMaxHeight()
                                .background(skySurfaceStyle.headerStripSurface)
                                .pointerInput(layoutDirection, totalWidthPx, minFrac) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { change, dragAmount ->
                                            change.consume()
                                            val sign = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                                            val delta = (dragAmount * sign) / totalWidthPx.coerceAtLeast(1f)
                                            liveFraction = (liveFraction + delta).coerceIn(minFrac, 1f - minFrac)
                                            onSplitFractionChange(liveFraction, false)
                                        },
                                        onDragEnd = {
                                            onSplitFractionChange(liveFraction, true)
                                        },
                                    )
                                }
                                .testTag("dual_pane_divider"),
                            contentAlignment = Alignment.Center,
                        ) {
                            VerticalDivider(thickness = 1.dp, color = appColors.divider)
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(appColors.activeAccent.copy(alpha = 0.45f)),
                            )
                        }
                    } else {
                        VerticalDivider(thickness = 1.dp, color = appColors.divider)
                    }

                    DualSinglePaneColumn(
                        pane = secondPane,
                        isActive = activePaneId == secondId,
                        compact = forceCompactNarrow || secondPane.viewMode == PaneViewMode.COMPACT,
                        storageRoots = storageRoots,
                        onActivate = { onActivatePane(secondId) },
                        onSwitchRoot = { onSwitchRoot(secondId, it) },
                        onNavigateBreadcrumb = { onNavigateBreadcrumb(secondId, it) },
                        onNavigateBack = { onNavigateBack(secondId) },
                        onNavigateForward = { onNavigateForward(secondId) },
                        onScrollPositionChanged = { idx, off -> onScrollPositionChanged(secondId, idx, off) },
                        onTogglePaneViewMode = { onTogglePaneViewMode(secondId) },
                        onOpenPaneSort = { onOpenPaneSort(secondId) },
                        onItemClick = { onItemClick(secondId, it) },
                        onItemLongClick = { onItemLongClick(secondId, it) },
                        onItemMoreClick = { onItemMoreClick(secondId, it) },
                        modifier = Modifier
                            .weight(if (isWideAdjustable) 1f - liveFraction else 1f)
                            .fillMaxHeight()
                            .testTag("pane_column_${secondId.name}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaneHeaderTab(
    paneId: PaneId,
    label: String,
    selectedCount: Int,
    isActive: Boolean,
    isMaximized: Boolean,
    onSelect: () -> Unit,
    onToggleMaximize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    Box(
        modifier = modifier
            .fillMaxHeight()
            .background(if (isActive) appColors.activeAccent.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .testTag("pane_header_tab_${paneId.name}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = label,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 12.5.sp,
                    color = if (isActive) Color.White else Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (selectedCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(appColors.folderGold)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "$selectedCount",
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = appColors.topBar,
                        )
                    }
                }
            }
            IconButton(
                onClick = onToggleMaximize,
                modifier = Modifier
                    .size(28.dp)
                    .testTag("maximize_pane_button_${paneId.name}"),
            ) {
                Icon(
                    imageVector = if (isMaximized) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = stringResource(if (isMaximized) R.string.cd_restore_dual_pane else R.string.cd_maximize_pane),
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(appColors.folderGold),
            )
        }
    }
}

@Composable
private fun DualSinglePaneColumn(
    pane: PaneState,
    isActive: Boolean,
    compact: Boolean,
    storageRoots: List<StorageRoot>,
    onActivate: () -> Unit,
    onSwitchRoot: (StorageRoot) -> Unit,
    onNavigateBreadcrumb: (String) -> Unit,
    onNavigateBack: () -> Boolean,
    onNavigateForward: () -> Boolean,
    onScrollPositionChanged: (Int, Int) -> Unit,
    onTogglePaneViewMode: () -> Unit,
    onOpenPaneSort: () -> Unit,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMoreClick: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    var showRootMenu by remember { mutableStateOf(false) }
    val appsNavigation = LocalInstalledAppsNavigation.current
    val showsApps = pane.id in appsNavigation?.visiblePanes.orEmpty()
    val canGoBack = showsApps || pane.backStack.isNotEmpty() || (pane.currentPath != pane.rootPath && pane.rootPath.isNotEmpty())
    val canGoForward = pane.forwardStack.isNotEmpty()

    Column(
        modifier = modifier
            .border(
                width = if (isActive) 1.5.dp else 0.dp,
                color = if (isActive) appColors.activeAccent.copy(alpha = 0.55f) else Color.Transparent,
            )
            .clickable(onClick = onActivate),
    ) {
        // Storage selector + per-pane sort/density strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isActive) skySurfaceStyle.selectionSurface.copy(alpha = 0.55f) else skySurfaceStyle.headerStripSurface)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onActivate()
                            showRootMenu = true
                        }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showsApps) stringResource(R.string.device_installed_apps)
                            else pane.rootTitle.ifEmpty { stringResource(R.string.internal_storage) },
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        color = if (isActive) appColors.activeAccent else appColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        tint = appColors.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                DropdownMenu(expanded = showRootMenu, onDismissRequest = { showRootMenu = false }) {
                    DeviceStorageMenuContent(
                        roots = storageRoots,
                        onRoot = { root -> showRootMenu = false; onSwitchRoot(root) },
                        onApps = appsNavigation?.let { navigation ->
                            { showRootMenu = false; navigation.open(pane.id) }
                        },
                    )
                }
            }

            IconButton(
                onClick = {
                    onActivate()
                    onOpenPaneSort()
                },
                modifier = Modifier.size(30.dp).testTag("pane_sort_${pane.id.name}"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                    contentDescription = stringResource(R.string.ui_sort_pane, pane.id.name),
                    tint = if (isActive) appColors.activeAccent else appColors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }

            IconButton(
                onClick = {
                    onActivate()
                    onTogglePaneViewMode()
                },
                modifier = Modifier.size(30.dp).testTag("pane_view_${pane.id.name}"),
            ) {
                Icon(
                    imageVector = if (pane.viewMode == PaneViewMode.COMPACT) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.ViewAgenda,
                    contentDescription = stringResource(
                        if (pane.viewMode == PaneViewMode.COMPACT) R.string.pane_view_list else R.string.pane_view_compact
                    ),
                    tint = if (isActive) appColors.activeAccent else appColors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        if (showsApps) {
            BreadcrumbBar(
                rootTitle = stringResource(R.string.device_installed_apps),
                rootPath = "",
                currentPath = "",
                onNavigatePath = {},
                canGoBack = true,
                onNavigateBack = { onNavigateBack() },
            )
            Box(Modifier.weight(1f)) { appsNavigation?.content?.invoke(pane.id) }
            return@Column
        }

        BreadcrumbBar(
            rootTitle = pane.rootTitle,
            rootPath = pane.rootPath,
            currentPath = pane.currentPath,
            onNavigatePath = {
                onActivate()
                onNavigateBreadcrumb(it)
            },
            compact = true,
            canGoBack = canGoBack,
            onNavigateBack = {
                onActivate()
                onNavigateBack()
            },
            canGoForward = canGoForward,
            onNavigateForward = {
                onActivate()
                onNavigateForward()
            },
        )

        if (pane.isSearching) {
            LinearProgressIndicator(
                color = appColors.activeAccent,
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        }

        if (pane.isSearchActive && pane.searchResults != null) {
            SearchResultList(
                results = pane.searchResults,
                selectedPaths = pane.selectedPaths,
                isSelectionMode = pane.isSelectionMode,
                compact = compact,
                isActive = isActive,
                onItemClick = {
                    onActivate()
                    onItemClick(it)
                },
                onItemLongClick = {
                    onActivate()
                    onItemLongClick(it)
                },
                onItemMoreClick = {
                    onActivate()
                    onItemMoreClick(it)
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            PaneFileList(
                pane = pane,
                compact = compact,
                isActive = isActive,
                onScrollPositionChanged = onScrollPositionChanged,
                onItemClick = {
                    onActivate()
                    onItemClick(it)
                },
                onItemLongClick = {
                    onActivate()
                    onItemLongClick(it)
                },
                onItemMoreClick = {
                    onActivate()
                    onItemMoreClick(it)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PaneFileList(
    pane: PaneState,
    compact: Boolean,
    isActive: Boolean = true,
    onScrollPositionChanged: (Int, Int) -> Unit,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMoreClick: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val listBg = if (isActive) skySurfaceStyle.listSurface else skySurfaceStyle.inactivePaneSurface
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(listBg),
    ) {
        when {
            pane.isLoading -> {
                CircularProgressIndicator(
                    color = appColors.activeAccent,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            pane.errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.smartfilemaster.pro.ui.components.GoldenFolderIcon(
                        folderName = pane.currentPath.substringAfterLast('/', ""),
                        goldColor = appColors.folderGold,
                        goldDarkColor = appColors.folderGoldDark,
                        isOpen = true,
                        isEmpty = true,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = pane.errorMessage,
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.sp,
                        color = appColors.textSecondary,
                    )
                }
            }

            pane.items.isEmpty() -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    com.smartfilemaster.pro.ui.components.GoldenFolderIcon(
                        folderName = pane.currentPath.substringAfterLast('/', ""),
                        goldColor = appColors.folderGold,
                        goldDarkColor = appColors.folderGoldDark,
                        isOpen = true,
                        isEmpty = true,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.empty_folder),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.5.sp,
                        color = appColors.textSecondary,
                    )
                }
            }

            else -> {
                val listState = key(pane.id, pane.currentPath) {
                    rememberLazyListState(
                        initialFirstVisibleItemIndex = pane.scrollPosition.firstVisibleItemIndex,
                        initialFirstVisibleItemScrollOffset = pane.scrollPosition.firstVisibleItemScrollOffset,
                    )
                }

                LaunchedEffect(listState, pane.currentPath) {
                    snapshotFlow {
                        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                    }
                        .distinctUntilChanged()
                        .collect { (index, offset) ->
                            onScrollPositionChanged(index, offset)
                        }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(pane.items, key = { it.path }) { item ->
                        FileItemRow(
                            item = item,
                            isSelected = pane.selectedPaths.contains(item.path),
                            isSelectionMode = pane.isSelectionMode,
                            compact = compact,
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                            onMoreClick = { onItemMoreClick(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultList(
    results: List<FileItem>,
    selectedPaths: Set<String>,
    isSelectionMode: Boolean,
    compact: Boolean,
    isActive: Boolean = true,
    onItemClick: (FileItem) -> Unit,
    onItemLongClick: (FileItem) -> Unit,
    onItemMoreClick: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val listBg = if (isActive) skySurfaceStyle.listSurface else skySurfaceStyle.inactivePaneSurface
    if (results.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().background(listBg), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.ui_no_matching_results),
                fontFamily = NotoSansArabicFontFamily,
                fontSize = 14.sp,
                color = appColors.textSecondary,
            )
        }
    } else {
        LazyColumn(modifier = modifier.fillMaxWidth().background(listBg)) {
            items(results, key = { it.path }) { item ->
                FileItemRow(
                    item = item,
                    isSelected = selectedPaths.contains(item.path),
                    isSelectionMode = isSelectionMode,
                    compact = compact,
                    onClick = { onItemClick(item) },
                    onLongClick = { onItemLongClick(item) },
                    onMoreClick = { onItemMoreClick(item) },
                )
            }
        }
    }
}

@Composable
private fun DualPaneBottomToolbar(
    activePaneId: PaneId,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onSelect: () -> Unit,
    onMore: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val copyLabel = stringResource(if (activePaneId == PaneId.A) R.string.action_copy_to_b else R.string.action_copy_to_a)
    val moveLabel = stringResource(if (activePaneId == PaneId.A) R.string.action_move_to_b else R.string.action_move_to_a)

    Surface(
        color = skySurfaceStyle.bottomBarSurface,
        contentColor = appColors.textPrimary,
        shadowElevation = 4.dp,
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DualToolbarAction(Icons.Rounded.ContentCopy, copyLabel, onCopy, "dual_copy_button")
                DualToolbarAction(Icons.AutoMirrored.Rounded.DriveFileMove, moveLabel, onMove, "dual_move_button")
                DualToolbarAction(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), onDelete, "dual_delete_button")
                DualToolbarAction(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.action_rename), onRename, "dual_rename_button")
                DualToolbarAction(Icons.Rounded.CheckBox, stringResource(R.string.action_select), onSelect, "dual_select_button")
                DualToolbarAction(Icons.Rounded.MoreHoriz, stringResource(R.string.action_more), onMore, "dual_more_button")
            }
        }
    }
}

@Composable
private fun DualToolbarAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tag: String,
) {
    val appColors = LocalAppColors.current
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = appColors.textPrimary,
            modifier = Modifier.size(19.dp),
        )
        Text(
            text = label,
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 10.sp,
            color = appColors.textSecondary,
            maxLines = 1,
        )
    }
}
