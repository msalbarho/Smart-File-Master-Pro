package com.smartfilemaster.pro.ui.screens

import com.smartfilemaster.pro.ui.bilingualLabel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.StorageAnalyzerViewModel

@Composable
fun DuplicateFinderScreen(
    viewModel: StorageAnalyzerViewModel,
    onBack: () -> Unit,
    onNavigateToExplorerPath: (String) -> Unit,
    onOpenFilePreview: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current
    val isScanning by viewModel.isScanningDuplicates.collectAsStateWithLifecycle()
    val progress by viewModel.duplicateProgress.collectAsStateWithLifecycle()
    val result by viewModel.duplicateResult.collectAsStateWithLifecycle()
    val selectedPaths by viewModel.selectedDuplicatePaths.collectAsStateWithLifecycle()
    var showConfirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (result == null && !isScanning) {
            viewModel.startDuplicateScan()
        }
    }

    val selectedBytes = remember(result, selectedPaths) {
        result?.groups?.flatMap { it.files }
            ?.filter { it.path in selectedPaths }
            ?.sumOf { it.sizeBytes } ?: 0L
    }

    if (showConfirmDelete) {
        AlertDialog(
            onDismissRequest = { showConfirmDelete = false },
            title = { Text(stringResource(R.string.confirm_trash_title), fontFamily = NotoSansArabicFontFamily) },
            text = {
                Text(
                    stringResource(
                        R.string.confirm_trash_message,
                        selectedPaths.size,
                        FileFormatters.formatSize(selectedBytes),
                    ),
                    fontFamily = NotoSansArabicFontFamily,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmDelete = false
                        viewModel.deleteSelectedDuplicatesThroughTrash()
                    }
                ) {
                    Text(stringResource(R.string.move_to_trash_btn), color = Color(0xFFD32F2F))
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDelete = false }) {
                    Text(stringResource(R.string.cancel_btn))
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(skyStyle.screenBackdrop),
    ) {
        // Header Bar
        Surface(color = skyStyle.headerStripSurface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back_btn), tint = colors.textPrimary)
                }
                Text(
                    text = stringResource(R.string.duplicate_files_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    fontFamily = NotoSansArabicFontFamily,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewModel.suggestDuplicateSelectionPreservingOne() }) {
                    Icon(
                        Icons.Rounded.AutoFixHigh,
                        contentDescription = stringResource(R.string.suggest_selection_btn),
                        tint = colors.folderGold,
                    )
                }
                IconButton(onClick = { viewModel.startDuplicateScan() }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.rescan_btn), tint = colors.textPrimary)
                }
            }
        }

        if (isScanning) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = skyStyle.listSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = progress?.phase?.let { bilingualLabel(it.labelAr, it.labelEn) } ?: stringResource(R.string.scanning_duplicates),
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = NotoSansArabicFontFamily,
                        )
                        IconButton(onClick = { viewModel.cancelDuplicateScan() }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cancel_btn))
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    progress?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.ui_duplicates_progress, it.processedFiles, it.totalCandidateFiles, it.groupsFound),
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = NotoSansArabicFontFamily,
                        )
                    }
                }
            }
        }

        result?.let { scan ->
            Surface(
                color = skyStyle.listSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.ui_duplicate_group_count, scan.groups.size),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                    Text(
                        text = stringResource(
                            R.string.recoverable_space_label,
                            FileFormatters.formatSize(scan.totalRecoverableBytes),
                        ),
                        color = colors.activeAccent,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                }
            }

            if (scan.groups.isEmpty() && !isScanning) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.no_duplicates_found),
                        color = colors.textSecondary,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(scan.groups, key = { it.groupId }) { group ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = skyStyle.listSurface,
                            tonalElevation = 1.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.ui_duplicate_copy_count, group.files.size),
                                        color = colors.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        fontFamily = NotoSansArabicFontFamily,
                                    )
                                    Text(
                                        text = FileFormatters.formatSize(group.sizeBytes),
                                        color = colors.folderGold,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                HorizontalDivider(color = colors.divider)
                                group.files.forEach { entry ->
                                    val checked = entry.path in selectedPaths
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                val ext = FileCategory.extractCompoundExtension(entry.name)
                                                onOpenFilePreview(
                                                    FileItem(
                                                        path = entry.path,
                                                        name = entry.name,
                                                        isDirectory = false,
                                                        sizeBytes = entry.sizeBytes,
                                                        lastModifiedMillis = entry.lastModifiedMillis,
                                                        extension = ext,
                                                        category = FileCategory.fromExtension(ext, false),
                                                    )
                                                )
                                            }
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { viewModel.toggleDuplicateSelection(entry.path) },
                                        )
                                        val entryExt = FileCategory.extractCompoundExtension(entry.name)
                                        FileTypeIcon(
                                            item = FileItem(
                                                path = entry.path,
                                                name = entry.name,
                                                isDirectory = false,
                                                sizeBytes = entry.sizeBytes,
                                                lastModifiedMillis = entry.lastModifiedMillis,
                                                extension = entryExt,
                                                category = FileCategory.fromExtension(entryExt, false),
                                            ),
                                            size = 30.dp,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = entry.name,
                                                color = colors.textPrimary,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = TextStyle(textDirection = TextDirection.Content),
                                            )
                                            Text(
                                                text = entry.parentPath,
                                                color = colors.textSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = TextStyle(textDirection = TextDirection.Ltr),
                                            )
                                            Text(
                                                text = FileFormatters.formatDate(entry.lastModifiedMillis),
                                                color = colors.textSecondary,
                                                fontSize = 10.sp,
                                            )
                                        }
                                        IconButton(onClick = { onNavigateToExplorerPath(entry.parentPath) }) {
                                            Icon(
                                                Icons.Rounded.FolderOpen,
                                                contentDescription = stringResource(R.string.open_folder_btn),
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom Action Bar when items selected
        if (selectedPaths.isNotEmpty()) {
            Surface(
                color = skyStyle.bottomBarSurface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = stringResource(R.string.ui_selection_count, selectedPaths.size),
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontFamily = NotoSansArabicFontFamily,
                        )
                        Text(
                            text = FileFormatters.formatSize(selectedBytes),
                            color = colors.activeAccent,
                            fontSize = 12.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.clearDuplicateSelection() }) {
                            Text(stringResource(R.string.clear_selection_btn), fontFamily = NotoSansArabicFontFamily)
                        }
                        Button(onClick = { showConfirmDelete = true }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.move_to_trash_btn), fontFamily = NotoSansArabicFontFamily)
                        }
                    }
                }
            }
        }
    }
}
