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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.LargeFileSortField
import com.smartfilemaster.pro.model.StorageBucket
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.StorageAnalyzerViewModel

@Composable
fun LargeFilesScreen(
    viewModel: StorageAnalyzerViewModel,
    onBack: () -> Unit,
    onNavigateToExplorerPath: (String) -> Unit,
    onOpenFilePreview: (FileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current
    val minMb by viewModel.largeFilesMinMb.collectAsStateWithLifecycle()
    val sortField by viewModel.largeFilesSortField.collectAsStateWithLifecycle()
    val bucketFilter by viewModel.largeFilesBucketFilter.collectAsStateWithLifecycle()
    val selectedPaths by viewModel.selectedLargeFilePaths.collectAsStateWithLifecycle()
    val analysisResult by viewModel.analysisResult.collectAsStateWithLifecycle()

    var showConfirmDelete by remember { mutableStateOf(false) }

    val files = remember(analysisResult, minMb, sortField, bucketFilter, viewModel.largeFilesSortOrder.collectAsStateWithLifecycle().value) {
        viewModel.filteredLargeFiles()
    }

    val selectedBytes = remember(files, selectedPaths) {
        files.filter { it.path in selectedPaths }.sumOf { it.sizeBytes }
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
                        viewModel.deleteSelectedLargeFilesThroughTrash()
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
                    text = stringResource(R.string.large_files_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    fontFamily = NotoSansArabicFontFamily,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Minimum size & Sort chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(1, 10, 50, 100, 500).forEach { mb ->
                item {
                    FilterChip(
                        selected = minMb == mb,
                        onClick = { viewModel.setLargeFilesMinMb(mb) },
                        label = {
                            Text(
                                text = stringResource(R.string.large_files_min_size_chip, mb),
                                fontSize = 12.sp,
                                style = TextStyle(textDirection = TextDirection.Ltr),
                            )
                        },
                    )
                }
            }
            items(LargeFileSortField.entries) { field ->
                FilterChip(
                    selected = sortField == field,
                    onClick = { viewModel.setLargeFilesSort(field) },
                    label = { Text(bilingualLabel(field.labelAr, field.labelEn), fontSize = 12.sp, fontFamily = NotoSansArabicFontFamily) },
                )
            }
        }

        // Bucket filter chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                FilterChip(
                    selected = bucketFilter == null,
                    onClick = { viewModel.setLargeFilesBucketFilter(null) },
                    label = { Text(stringResource(R.string.all_types_label), fontSize = 12.sp, fontFamily = NotoSansArabicFontFamily) },
                )
            }
            items(StorageBucket.entries) { bucket ->
                FilterChip(
                    selected = bucketFilter == bucket,
                    onClick = { viewModel.setLargeFilesBucketFilter(bucket) },
                    label = { Text(bilingualLabel(bucket.labelAr, bucket.labelEn), fontSize = 12.sp, fontFamily = NotoSansArabicFontFamily) },
                )
            }
        }

        if (files.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.no_large_files_found),
                    color = colors.textSecondary,
                    fontFamily = NotoSansArabicFontFamily,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(files, key = { it.path }) { entry ->
                    val checked = entry.path in selectedPaths
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = skyStyle.listSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOpenFilePreview(
                                    FileItem(
                                        path = entry.path,
                                        name = entry.name,
                                        isDirectory = false,
                                        sizeBytes = entry.sizeBytes,
                                        lastModifiedMillis = entry.lastModifiedMillis,
                                        extension = entry.extension,
                                        category = entry.category,
                                    )
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { viewModel.toggleLargeFileSelection(entry.path) },
                            )
                            FileTypeIcon(
                                item = FileItem(
                                    path = entry.path,
                                    name = entry.name,
                                    isDirectory = false,
                                    sizeBytes = entry.sizeBytes,
                                    lastModifiedMillis = entry.lastModifiedMillis,
                                    extension = entry.extension,
                                    category = entry.category,
                                ),
                                size = 30.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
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
                                    text = "${FileFormatters.formatSize(entry.sizeBytes)} • ${FileFormatters.formatDate(entry.lastModifiedMillis)}",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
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
                        OutlinedButton(onClick = { viewModel.clearLargeFileSelection() }) {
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
