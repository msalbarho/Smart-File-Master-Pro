package com.smartfilemaster.pro.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.ui.theme.DangerRed
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import java.io.File

@Composable
fun ExplorerTopBar(
    title: String,
    activePaneId: PaneId,
    isSelectionMode: Boolean,
    selectedCount: Int,
    selectedTotalBytes: Long,
    isSearchActive: Boolean,
    searchQuery: String,
    isDualPane: Boolean,
    onMenuClick: () -> Unit,
    onSearchToggle: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onDualPaneToggle: () -> Unit,
    onMoreClick: () -> Unit,
    onCloseSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onSelectionMore: () -> Unit,
    showSearch: Boolean = true,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    Surface(
        color = skySurfaceStyle.topBarSurface,
        contentColor = appColors.onTopBar,
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isSelectionMode -> {
                    IconButton(
                        onClick = onCloseSelection,
                        modifier = Modifier.testTag("close_selection_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_close_selection),
                            tint = appColors.onTopBar,
                        )
                    }
                    PaneBadgeChip(paneId = activePaneId)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (selectedTotalBytes > 0L) {
                            stringResource(R.string.ui_selection_size, selectedCount, FileFormatters.formatSize(selectedTotalBytes))
                        } else {
                            stringResource(R.string.ui_selection_count, selectedCount)
                        },
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        color = appColors.onTopBar,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp),
                    )
                    IconButton(
                        onClick = onSelectAll,
                        modifier = Modifier.testTag("select_all_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = stringResource(R.string.ui_select_all),
                            tint = appColors.onTopBar,
                        )
                    }
                    IconButton(
                        onClick = onInvertSelection,
                        modifier = Modifier.testTag("invert_selection_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Flip,
                            contentDescription = stringResource(R.string.action_invert_selection),
                            tint = appColors.onTopBar,
                        )
                    }
                    IconButton(
                        onClick = onSelectionMore,
                        modifier = Modifier.testTag("selection_more_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = appColors.onTopBar,
                        )
                    }
                }

                isSearchActive -> {
                    IconButton(
                        onClick = onSearchToggle,
                        modifier = Modifier.testTag("close_search_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = appColors.onTopBar,
                        )
                    }
                    PaneBadgeChip(paneId = activePaneId)
                    Spacer(modifier = Modifier.width(6.dp))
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
                                text = stringResource(R.string.search_hint),
                                color = appColors.onTopBar.copy(alpha = 0.68f),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 14.sp,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = appColors.onTopBar,
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 14.sp,
                                textDirection = TextDirection.Content,
                            ),
                            cursorBrush = SolidColor(appColors.onTopBar),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_input"),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.ui_clear),
                                tint = appColors.onTopBar,
                            )
                        }
                    }
                }

                else -> {
                    IconButton(
                        onClick = onMenuClick,
                        modifier = Modifier.testTag("menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = stringResource(R.string.cd_menu),
                            tint = appColors.onTopBar,
                        )
                    }
                    Text(
                        text = title,
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 19.sp,
                        color = appColors.onTopBar,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp),
                    )
                    PaneBadgeChip(paneId = activePaneId)
                    if (showSearch) IconButton(
                        onClick = onSearchToggle,
                        modifier = Modifier.testTag("search_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.cd_search),
                            tint = appColors.onTopBar,
                        )
                    }
                    IconButton(
                        onClick = onDualPaneToggle,
                        modifier = Modifier.testTag("dual_pane_toggle_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ViewColumn,
                            contentDescription = stringResource(R.string.cd_dual_pane),
                            tint = if (isDualPane) appColors.folderGold else appColors.onTopBar,
                        )
                    }
                    IconButton(
                        onClick = onMoreClick,
                        modifier = Modifier.testTag("explorer_more_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = appColors.onTopBar,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneBadgeChip(paneId: PaneId) {
    val appColors = LocalAppColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(appColors.folderGold.copy(alpha = 0.22f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = paneId.name,
            fontFamily = RobotoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.5.sp,
            color = appColors.folderGold,
        )
    }
}

@Composable
fun BreadcrumbBar(
    rootTitle: String,
    rootPath: String,
    currentPath: String,
    onNavigatePath: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    canGoBack: Boolean = false,
    onNavigateBack: (() -> Unit)? = null,
    canGoForward: Boolean = false,
    onNavigateForward: (() -> Unit)? = null,
) {
    val appColors = LocalAppColors.current
    val scrollState = rememberScrollState()
    val segments = buildList {
        if (rootPath.isNotEmpty() && (currentPath == rootPath || currentPath.startsWith("$rootPath${File.separator}"))) {
            add(rootTitle to rootPath)
            val relative = currentPath.removePrefix(rootPath).trim(File.separatorChar)
            if (relative.isNotEmpty()) {
                var running = rootPath.trimEnd(File.separatorChar)
                relative.split(File.separatorChar).filter { it.isNotEmpty() }.forEach { part ->
                    running = "$running${File.separator}$part"
                    add(part to running)
                }
            }
        } else if (currentPath.isEmpty() && rootTitle.isNotEmpty()) {
            add(rootTitle to "")
        } else if (currentPath.isNotEmpty()) {
            val parts = currentPath.split(File.separatorChar).filter { it.isNotEmpty() }
            if (parts.isEmpty()) {
                add(rootTitle.ifEmpty { "/" } to currentPath)
            } else {
                var running = ""
                parts.forEach { part ->
                    running = "$running${File.separator}$part"
                    add(part to running)
                }
            }
        }
    }

    LaunchedEffect(currentPath) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val skySurfaceStyle = LocalSkySurfaceStyle.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 36.dp else 42.dp)
                .background(skySurfaceStyle.headerStripSurface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onNavigateBack != null) {
                IconButton(
                    onClick = onNavigateBack,
                    enabled = canGoBack,
                    modifier = Modifier.size(if (compact) 30.dp else 34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = if (canGoBack) appColors.activeAccent else appColors.textSecondary.copy(alpha = 0.3f),
                        modifier = Modifier.size(if (compact) 16.dp else 18.dp),
                    )
                }
            }
            if (onNavigateForward != null) {
                IconButton(
                    onClick = onNavigateForward,
                    enabled = canGoForward,
                    modifier = Modifier.size(if (compact) 30.dp else 34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.cd_forward),
                        tint = if (canGoForward) appColors.activeAccent else appColors.textSecondary.copy(alpha = 0.3f),
                        modifier = Modifier.size(if (compact) 16.dp else 18.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(scrollState)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                segments.forEachIndexed { index, (label, path) ->
                    val isLast = index == segments.lastIndex
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onNavigatePath(path) }
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (index == 0) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = stringResource(R.string.cd_home_storage),
                                tint = if (isLast) appColors.activeAccent else appColors.textSecondary,
                                modifier = Modifier.size(if (compact) 14.dp else 16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = label,
                            fontFamily = if (index == 0) NotoSansArabicFontFamily else RobotoFontFamily,
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = if (compact) 11.5.sp else 12.5.sp,
                            color = if (isLast) appColors.activeAccent else appColors.textSecondary,
                            maxLines = 1,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                    }
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = appColors.textSecondary.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileItemRow(
    item: FileItem,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appColors = LocalAppColors.current
    val skySurfaceStyle = LocalSkySurfaceStyle.current
    val rowBg = if (isSelected) skySurfaceStyle.selectionSurface else Color.Transparent
    val iconSize: Dp = if (compact) 28.dp else 36.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (compact) 48.dp else 56.dp)
                .background(rowBg)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
                .padding(
                    start = if (compact) 8.dp else 12.dp,
                    end = if (compact) 2.dp else 4.dp,
                    top = if (compact) 6.dp else 8.dp,
                    bottom = if (compact) 6.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = appColors.activeAccent,
                        uncheckedColor = appColors.textSecondary,
                    ),
                    modifier = Modifier.size(if (compact) 32.dp else 40.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
            }

            FileTypeIcon(
                item = item,
                size = iconSize,
            )

            Spacer(modifier = Modifier.width(if (compact) 8.dp else 12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontFamily = RobotoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (compact) 13.sp else 15.sp,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Content),
                )
                Spacer(modifier = Modifier.height(2.dp))
                val countLabel = if (item.isDirectory) com.smartfilemaster.pro.ui.localizedItemCount(item.childCount) else ""
                val meta = if (item.isDirectory) {
                    if (compact) {
                        countLabel
                    } else {
                        "${FileFormatters.formatDate(item.lastModifiedMillis)}  |  $countLabel"
                    }
                } else {
                    if (compact) {
                        FileFormatters.formatSize(item.sizeBytes)
                    } else {
                        "${FileFormatters.formatDate(item.lastModifiedMillis)}  |  ${FileFormatters.formatSize(item.sizeBytes)}"
                    }
                }
                Text(
                    text = meta,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    color = appColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!isSelectionMode) {
                IconButton(
                    onClick = onMoreClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("file_more_${item.name}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.cd_more_options),
                        tint = appColors.textSecondary,
                        modifier = Modifier.size(if (compact) 18.dp else 20.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}

@Composable
fun ContextualSelectionBottomBar(
    visible: Boolean,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
    ) {
        Surface(
            color = appColors.contextualBarBg,
            contentColor = Color.White,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionActionItem(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete), onDelete, "selection_delete_button")
                SelectionActionItem(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy), onCopy, "selection_copy_button")
                SelectionActionItem(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(R.string.action_move), onMove, "selection_move_button")
                SelectionActionItem(Icons.Rounded.Share, stringResource(R.string.action_share), onShare, "selection_share_button")
                SelectionActionItem(Icons.Rounded.MoreVert, stringResource(R.string.action_more), onMore, "selection_bottom_more_button")
            }
        }
    }
}

@Composable
private fun SelectionActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tag: String,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = Color.White,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = label,
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 11.sp,
            color = Color.White,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionBottomSheet(
    item: FileItem,
    isFavorite: Boolean,
    isDualPane: Boolean,
    paneId: PaneId,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit = {},
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onSaveToCloud: (() -> Unit)? = null,
    onCompress: () -> Unit,
    onExtract: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val copyLabel = if (isDualPane) {
        stringResource(if (paneId == PaneId.A) R.string.action_copy_to_b else R.string.action_copy_to_a)
    } else {
        stringResource(R.string.action_copy)
    }
    val moveLabel = if (isDualPane) {
        stringResource(if (paneId == PaneId.A) R.string.action_move_to_b else R.string.action_move_to_a)
    } else {
        stringResource(R.string.action_move)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                FileTypeIcon(item = item, size = 38.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        fontFamily = RobotoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        color = appColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Content),
                    )
                    Text(
                        text = if (item.isDirectory) com.smartfilemaster.pro.ui.localizedItemCount(item.childCount)
                        else "${FileFormatters.formatSize(item.sizeBytes)} • ${FileFormatters.formatDate(item.lastModifiedMillis)}",
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = appColors.textSecondary,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)

            SheetActionRow(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open)) {
                onDismiss(); onOpen()
            }
            if (!item.isDirectory) {
                SheetActionRow(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open_with)) {
                    onDismiss(); onOpenWith()
                }
            }
            SheetActionRow(Icons.Rounded.ContentCopy, copyLabel) {
                onDismiss(); onCopy()
            }
            SheetActionRow(Icons.AutoMirrored.Rounded.DriveFileMove, moveLabel) {
                onDismiss(); onMove()
            }
            SheetActionRow(Icons.Rounded.DriveFileRenameOutline, stringResource(R.string.action_rename)) {
                onDismiss(); onRename()
            }
            if (!item.isDirectory) {
                SheetActionRow(Icons.Rounded.Share, stringResource(R.string.action_share)) {
                    onDismiss(); onShare()
                }
                if (onSaveToCloud != null) {
                    SheetActionRow(Icons.Rounded.CloudUpload, stringResource(R.string.cloud_save_to)) {
                        onDismiss(); onSaveToCloud()
                    }
                }
            }
            if (item.category == FileCategory.ZIP && com.smartfilemaster.pro.data.ArchiveManager.isArchiveFileName(item.name)) {
                SheetActionRow(Icons.Rounded.Unarchive, stringResource(R.string.action_extract_zip)) {
                    onDismiss(); onExtract()
                }
            } else {
                SheetActionRow(Icons.Rounded.FolderZip, stringResource(R.string.action_compress_zip)) {
                    onDismiss(); onCompress()
                }
            }
            SheetActionRow(
                icon = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                label = stringResource(if (isFavorite) R.string.action_remove_favorite else R.string.action_add_favorite),
                iconTint = if (isFavorite) appColors.folderGold else appColors.textSecondary,
            ) {
                onDismiss(); onToggleFavorite()
            }
            SheetActionRow(Icons.Rounded.Info, stringResource(R.string.action_properties)) {
                onDismiss(); onDetails()
            }
            SheetActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = stringResource(R.string.action_delete),
                iconTint = DangerRed,
                labelColor = DangerRed,
            ) {
                onDismiss(); onDelete()
            }
        }
    }
}

@Composable
fun SheetActionRow(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    iconTint: Color? = null,
    labelColor: Color? = null,
    onClick: () -> Unit,
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(if (highlighted) appColors.selectionBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint ?: if (highlighted) appColors.activeAccent else appColors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            fontFamily = NotoSansArabicFontFamily,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 14.5.sp,
            color = labelColor ?: if (highlighted) appColors.activeAccent else appColors.textPrimary,
        )
    }
}
