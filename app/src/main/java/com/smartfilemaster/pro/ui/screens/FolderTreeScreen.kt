package com.smartfilemaster.pro.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.StorageRoot
import com.smartfilemaster.pro.model.TreeNodeItem
import com.smartfilemaster.pro.ui.components.GoldenFolderIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionKind
import com.smartfilemaster.pro.ui.components.StorageRootBadgeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily

@Composable
fun FolderTreeScreen(
    storageRoots: List<StorageRoot>,
    nodesByRoot: Map<String, List<TreeNodeItem>>,
    expandedRoots: Set<String>,
    selectedPath: String?,
    onToggleRootExpand: (String) -> Unit,
    onToggleFolderExpand: (rootPath: String, folderPath: String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onOpenInExplorer: (String) -> Unit,
    onRefresh: () -> Unit,
    onInstalledApps: (() -> Unit)? = null,
) {
    val appColors = LocalAppColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(appColors.listSurface),
    ) {
        Surface(color = appColors.topBar, contentColor = appColors.onTopBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_folder_tree),
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 19.sp,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRefresh, modifier = Modifier.testTag("tree_refresh_button")) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.ui_refresh))
                }
            }
        }

        if (selectedPath != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(appColors.selectionBg)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = selectedPath,
                    fontFamily = RobotoFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(textDirection = TextDirection.Ltr),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onOpenInExplorer(selectedPath) },
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.height(34.dp).testTag("tree_open_in_explorer"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_open), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(appColors.listSurface),
        ) {
            item(key = "device") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Smartphone, null, tint = appColors.activeAccent)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.device_this_phone), color = appColors.textPrimary,
                        fontWeight = FontWeight.SemiBold)
                }
            }
            storageRoots.filterNot { it.isAppPrivate }.forEach { root ->
                val isRootExpanded = expandedRoots.contains(root.path)
                val isRootSelected = selectedPath == root.path
                item(key = "root_${root.path}") {
                    StorageRootHeaderRow(
                        root = root,
                        isExpanded = isRootExpanded,
                        isSelected = isRootSelected,
                        onToggleExpand = { onToggleRootExpand(root.path) },
                        onClick = { onSelectFolder(root.path) },
                    )
                }
                if (isRootExpanded) {
                    val nodes = nodesByRoot[root.path].orEmpty()
                    items(nodes, key = { "node_${root.path}_${it.fileItem.path}" }) { node ->
                        TreeFolderRow(
                            node = node,
                            isSelected = selectedPath == node.fileItem.path,
                            onToggleExpand = { onToggleFolderExpand(root.path, node.fileItem.path) },
                            onSelect = { onSelectFolder(node.fileItem.path) },
                        )
                    }
                }
            }
            if (onInstalledApps != null) item(key = "installed_apps") {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onInstalledApps)
                        .heightIn(min = 48.dp).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SpecialSectionIcon(kind = SpecialSectionKind.INSTALLED_APPS, size = 26.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.device_installed_apps), color = appColors.textPrimary)
                }
            }
            storageRoots.filter { it.isAppPrivate }.forEach { root ->
                val isRootExpanded = expandedRoots.contains(root.path)
                val isRootSelected = selectedPath == root.path
                item(key = "root_${root.path}") {
                    StorageRootHeaderRow(
                        root = root,
                        isExpanded = isRootExpanded,
                        isSelected = isRootSelected,
                        onToggleExpand = { onToggleRootExpand(root.path) },
                        onClick = { onSelectFolder(root.path) },
                    )
                }
                if (isRootExpanded) {
                    val nodes = nodesByRoot[root.path].orEmpty()
                    items(nodes, key = { "node_${root.path}_${it.fileItem.path}" }) { node ->
                        TreeFolderRow(
                            node = node,
                            isSelected = selectedPath == node.fileItem.path,
                            onToggleExpand = { onToggleFolderExpand(root.path, node.fileItem.path) },
                            onSelect = { onSelectFolder(node.fileItem.path) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageRootHeaderRow(
    root: StorageRoot,
    isExpanded: Boolean,
    isSelected: Boolean,
    onToggleExpand: () -> Unit,
    onClick: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val usedBytes = (root.totalBytes - root.availableBytes).coerceAtLeast(0L)
    val progress = if (root.totalBytes > 0L) (usedBytes.toFloat() / root.totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) appColors.selectionBg else appColors.listSurface)
            .clickable(enabled = root.isAccessible, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleExpand,
                enabled = root.isAccessible,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(if (isExpanded) R.string.cd_collapse_folder else R.string.cd_expand_folder),
                    tint = appColors.textSecondary,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            StorageRootBadgeIcon(root = root, size = 34.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = root.title,
                    fontFamily = NotoSansArabicFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = appColors.textPrimary,
                )
                StorageCapacity(root)
                if (root.isAccessible && root.totalBytes > 0L) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        color = appColors.activeAccent,
                        trackColor = appColors.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}

@Composable
private fun TreeFolderRow(
    node: TreeNodeItem,
    isSelected: Boolean,
    onToggleExpand: () -> Unit,
    onSelect: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val indentDp = ((node.depth + 1).coerceAtMost(7) * 14).dp

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .background(if (isSelected) appColors.selectionBg else appColors.listSurface)
                .clickable(enabled = node.fileItem.isReadable, onClick = onSelect)
                .padding(start = indentDp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(32.dp),
            ) {
                if (node.hasChildren) {
                    Icon(
                        imageVector = if (node.isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(if (node.isExpanded) R.string.cd_collapse_folder else R.string.cd_expand_folder),
                        tint = appColors.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(4.dp))
            GoldenFolderIcon(
                folderName = node.fileItem.name,
                goldColor = appColors.folderGold,
                goldDarkColor = appColors.folderGoldDark,
                modifier = Modifier.size(28.dp),
                isOpen = node.isExpanded,
                isEmpty = !node.hasChildren,
                isHidden = node.fileItem.isHidden,
                isLocked = !node.fileItem.isReadable || !node.fileItem.isWritable,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = node.fileItem.name,
                fontFamily = RobotoFontFamily,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 14.sp,
                color = if (isSelected) appColors.activeAccent else appColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(textDirection = TextDirection.Content),
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = appColors.divider)
    }
}
