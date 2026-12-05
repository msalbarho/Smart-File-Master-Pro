package com.smartfilemaster.pro.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.data.SearchDate
import com.smartfilemaster.pro.data.SearchHit
import com.smartfilemaster.pro.data.SearchSize
import com.smartfilemaster.pro.data.SearchType
import com.smartfilemaster.pro.model.FileCategory
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.ui.components.FileTypeIcon
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.viewmodel.StorageSearchViewModel
import java.io.File

fun SearchHit.toFileItem(): FileItem {
    val ext = FileCategory.extractCompoundExtension(name)
    return FileItem(
        path = path,
        name = name,
        isDirectory = isDirectory,
        sizeBytes = size,
        lastModifiedMillis = modified,
        extension = ext,
        category = FileCategory.fromExtension(ext, isDirectory),
        isHidden = name.startsWith("."),
    )
}

@Composable
fun StorageSearchScreen(
    viewModel: StorageSearchViewModel,
    roots: List<File>,
    onOpen: (FileItem) -> Unit,
    onLocate: (FileItem) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = LocalAppColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("storage_search_screen")) {
        Spacer(Modifier.padding(top = 8.dp))
        OutlinedTextField(
            value = state.query,
            onValueChange = { viewModel.updateQuery(it) },
            modifier = Modifier.fillMaxWidth().testTag("storage_search_field"),
            singleLine = true,
            placeholder = { Text(stringResource(R.string.search_storage_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                Row {
                    if (state.running) {
                        IconButton(onClick = { viewModel.stop() }, modifier = Modifier.testTag("storage_search_stop")) {
                            Icon(Icons.Rounded.Stop, contentDescription = stringResource(R.string.search_stop))
                        }
                    } else if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateQuery("") }) { Icon(Icons.Rounded.Clear, contentDescription = stringResource(R.string.search_clear)) }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); viewModel.start(roots) }),
        )
        val filters = state.filters
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchType.entries.forEach { t ->
                FilterChip(
                    selected = filters.type == t,
                    onClick = { viewModel.updateFilters(filters.copy(type = t), roots) },
                    label = { Text(stringResource(typeLabel(t))) },
                )
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SearchSize.entries.forEach { sz ->
                FilterChip(
                    selected = filters.size == sz,
                    onClick = { viewModel.updateFilters(filters.copy(size = sz), roots) },
                    label = { Text(stringResource(sizeLabel(sz))) },
                )
            }
            Spacer(Modifier.width(8.dp))
            SearchDate.entries.forEach { d ->
                FilterChip(
                    selected = filters.date == d,
                    onClick = { viewModel.updateFilters(filters.copy(date = d), roots) },
                    label = { Text(stringResource(dateLabel(d))) },
                )
            }
        }
        if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
        val status = when {
            state.running -> stringResource(R.string.search_running, state.results.size, state.scannedFolders)
            state.finished && state.limitReached -> stringResource(R.string.search_limit, state.results.size)
            state.finished -> stringResource(R.string.search_done, state.results.size)
            else -> stringResource(R.string.search_idle)
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, modifier = Modifier.padding(vertical = 4.dp).testTag("storage_search_status"))
        HorizontalDivider(color = colors.divider)
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.results, key = { it.path }) { hit ->
                val item = remember(hit) { hit.toFileItem() }
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(item) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileTypeIcon(item = item, size = 34.dp, allowMediaThumbnail = false)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(hit.name, color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            hit.path.substringBeforeLast('/'),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hit.isDirectory) {
                        Text(
                            FileFormatters.formatSize(hit.size),
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                            color = colors.textSecondary,
                        )
                    }
                    IconButton(onClick = { onLocate(item) }) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = stringResource(R.string.search_locate))
                    }
                }
            }
        }
    }
}

private fun typeLabel(t: SearchType): Int = when (t) {
    SearchType.ALL -> R.string.search_type_all
    SearchType.FOLDERS -> R.string.search_type_folders
    SearchType.IMAGES -> R.string.search_type_images
    SearchType.VIDEO -> R.string.search_type_video
    SearchType.AUDIO -> R.string.search_type_audio
    SearchType.DOCUMENTS -> R.string.search_type_documents
    SearchType.ARCHIVES -> R.string.search_type_archives
    SearchType.APK -> R.string.search_type_apk
}

private fun sizeLabel(s: SearchSize): Int = when (s) {
    SearchSize.ANY -> R.string.search_size_any
    SearchSize.OVER_1MB -> R.string.search_size_1mb
    SearchSize.OVER_10MB -> R.string.search_size_10mb
    SearchSize.OVER_100MB -> R.string.search_size_100mb
    SearchSize.OVER_1GB -> R.string.search_size_1gb
}

private fun dateLabel(d: SearchDate): Int = when (d) {
    SearchDate.ANY -> R.string.search_date_any
    SearchDate.DAY -> R.string.search_date_day
    SearchDate.WEEK -> R.string.search_date_week
    SearchDate.MONTH -> R.string.search_date_month
    SearchDate.YEAR -> R.string.search_date_year
}
