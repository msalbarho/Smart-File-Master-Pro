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
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.smartfilemaster.pro.model.RestoreConflictChoice
import com.smartfilemaster.pro.model.RestoreDestinationMode
import com.smartfilemaster.pro.model.TrashSortField
import com.smartfilemaster.pro.ui.components.FileExtensionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionIcon
import com.smartfilemaster.pro.ui.components.SpecialSectionKind
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.LocalSkySurfaceStyle
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.StorageAnalyzerViewModel
import java.io.File

@Composable
fun RecycleBinScreen(
    viewModel: StorageAnalyzerViewModel,
    onBack: () -> Unit,
    onSelectAlternativeRestoreDir: ((onDirPicked: (File) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAppColors.current
    val skyStyle = LocalSkySurfaceStyle.current
    val trashEntries by viewModel.trashEntries.collectAsStateWithLifecycle()
    val searchQuery by viewModel.trashSearchQuery.collectAsStateWithLifecycle()
    val sortField by viewModel.trashSortField.collectAsStateWithLifecycle()
    val sortOrder by viewModel.trashSortOrder.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedTrashIds.collectAsStateWithLifecycle()
    val conflictPrompt by viewModel.restoreConflictPrompt.collectAsStateWithLifecycle()

    var showEmptyConfirm by remember { mutableStateOf(false) }
    var showPermanentDeleteConfirm by remember { mutableStateOf(false) }

    val filtered = remember(trashEntries, searchQuery, sortField, sortOrder) {
        viewModel.filteredTrashEntries()
    }
    val totalTrashBytes = remember(trashEntries) { trashEntries.sumOf { it.sizeBytes } }
    val selectedBytes = remember(filtered, selectedIds) {
        filtered.filter { it.id in selectedIds }.sumOf { it.sizeBytes }
    }

    // Conflict resolution dialog during restore
    conflictPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { viewModel.resolveRestoreConflict(RestoreConflictChoice.SKIP) },
            title = { Text(stringResource(R.string.restore_conflict_title), fontFamily = NotoSansArabicFontFamily) },
            text = {
                Text(
                    stringResource(R.string.restore_conflict_message, prompt.existingTargetPath),
                    fontFamily = NotoSansArabicFontFamily,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.resolveRestoreConflict(RestoreConflictChoice.RENAME) }) {
                        Text(stringResource(R.string.conflict_rename_btn), fontFamily = NotoSansArabicFontFamily)
                    }
                    TextButton(onClick = { viewModel.resolveRestoreConflict(RestoreConflictChoice.REPLACE) }) {
                        Text(stringResource(R.string.conflict_replace_btn), color = Color(0xFFD32F2F), fontFamily = NotoSansArabicFontFamily)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.resolveRestoreConflict(RestoreConflictChoice.SKIP) }) {
                    Text(stringResource(R.string.conflict_skip_btn), fontFamily = NotoSansArabicFontFamily)
                }
            },
        )
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            title = { Text(stringResource(R.string.empty_trash_confirm_title), fontFamily = NotoSansArabicFontFamily) },
            text = {
                Text(
                    stringResource(
                        R.string.empty_trash_confirm_message,
                        trashEntries.size,
                        FileFormatters.formatSize(totalTrashBytes),
                    ),
                    fontFamily = NotoSansArabicFontFamily,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyConfirm = false
                        viewModel.emptyRecycleBin(confirmedByUser = true)
                    }
                ) {
                    Text(stringResource(R.string.empty_trash_btn), color = Color(0xFFD32F2F), fontFamily = NotoSansArabicFontFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyConfirm = false }) {
                    Text(stringResource(R.string.cancel_btn), fontFamily = NotoSansArabicFontFamily)
                }
            },
        )
    }

    if (showPermanentDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showPermanentDeleteConfirm = false },
            title = { Text(stringResource(R.string.permanent_delete_title), fontFamily = NotoSansArabicFontFamily) },
            text = {
                Text(
                    stringResource(
                        R.string.permanent_delete_message,
                        selectedIds.size,
                        FileFormatters.formatSize(selectedBytes),
                    ),
                    fontFamily = NotoSansArabicFontFamily,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPermanentDeleteConfirm = false
                        viewModel.permanentlyDeleteSelectedTrash(confirmedByUser = true)
                    }
                ) {
                    Text(stringResource(R.string.permanent_delete_confirm_btn), color = Color(0xFFD32F2F), fontFamily = NotoSansArabicFontFamily)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermanentDeleteConfirm = false }) {
                    Text(stringResource(R.string.cancel_btn), fontFamily = NotoSansArabicFontFamily)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.recycle_bin_title),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                    Text(
                        text = stringResource(R.string.ui_trash_summary, trashEntries.size, FileFormatters.formatSize(totalTrashBytes)),
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontFamily = NotoSansArabicFontFamily,
                    )
                }
                if (trashEntries.isNotEmpty()) {
                    TextButton(onClick = { showEmptyConfirm = true }) {
                        Text(
                            stringResource(R.string.empty_trash_btn),
                            color = Color(0xFFEF5350),
                            fontFamily = NotoSansArabicFontFamily,
                        )
                    }
                }
            }
        }

        // Search & Sort
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { viewModel.setTrashSearchQuery(it) },
            placeholder = { Text(stringResource(R.string.search_trash_hint), fontFamily = NotoSansArabicFontFamily) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(TrashSortField.entries) { field ->
                FilterChip(
                    selected = sortField == field,
                    onClick = { viewModel.setTrashSort(field) },
                    label = { Text(bilingualLabel(field.labelAr, field.labelEn), fontSize = 12.sp, fontFamily = NotoSansArabicFontFamily) },
                )
            }
        }

        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SpecialSectionIcon(kind = SpecialSectionKind.RECYCLE_BIN, size = 56.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.recycle_bin_empty_message),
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
                items(filtered, key = { it.id }) { entry ->
                    val checked = entry.id in selectedIds
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = skyStyle.listSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleTrashSelection(entry.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { viewModel.toggleTrashSelection(entry.id) },
                            )
                            FileExtensionIcon(
                                fileName = entry.originalName,
                                isDirectory = entry.isDirectory,
                                size = 30.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.originalName,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(textDirection = TextDirection.Content),
                                )
                                Text(
                                    text = entry.originalPath,
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(textDirection = TextDirection.Ltr),
                                )
                                Text(
                                    text = "${FileFormatters.formatSize(entry.sizeBytes)} • ${FileFormatters.formatDate(entry.deletedAtMillis)}",
                                    color = colors.textSecondary,
                                    fontSize = 10.sp,
                                )
                            }
                            IconButton(
                                onClick = {
                                    viewModel.restoreSingleTrashEntry(entry, RestoreDestinationMode.ORIGINAL)
                                }
                            ) {
                                Icon(
                                    Icons.Rounded.Restore,
                                    contentDescription = stringResource(R.string.restore_btn),
                                    tint = colors.activeAccent,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedIds.isNotEmpty()) {
            Surface(
                color = skyStyle.bottomBarSurface,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { viewModel.restoreSelectedTrashEntries(RestoreDestinationMode.ORIGINAL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.restore_btn), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                    }
                    if (onSelectAlternativeRestoreDir != null) {
                        OutlinedButton(
                            onClick = {
                                onSelectAlternativeRestoreDir { dir ->
                                    viewModel.restoreSelectedTrashEntries(RestoreDestinationMode.ALTERNATIVE, dir)
                                }
                            },
                        ) {
                            Text(stringResource(R.string.restore_to_folder_btn), fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(onClick = { showPermanentDeleteConfirm = true }) {
                        Icon(
                            Icons.Rounded.DeleteForever,
                            contentDescription = null,
                            tint = Color(0xFFD32F2F),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
