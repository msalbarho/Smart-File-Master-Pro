package com.smartfilemaster.pro.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.data.ArchiveEntry
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import java.io.File

data class ArchiveDestination(val label: String, val path: String)

private data class ArchiveBrowserRow(val path: String, val entry: ArchiveEntry) {
    val name: String get() = path.substringAfterLast('/')
}

@Composable
fun ArchiveBrowserDialog(
    archiveName: String,
    entries: List<ArchiveEntry>,
    destinations: List<ArchiveDestination>,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    showExtractionInitially: Boolean = false,
    showBrowser: Boolean = true,
    isOpeningPreview: Boolean = false,
    previewError: String? = null,
    onDismiss: () -> Unit,
    onUnlock: (String) -> Unit,
    onPreview: (ArchiveEntry, String?) -> Unit,
    onExtract: (selectedEntries: Set<String>?, destinationPath: String, password: String?) -> Unit,
) {
    val colors = LocalAppColors.current
    var directory by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var password by remember { mutableStateOf("") }
    var showExtraction by remember { mutableStateOf(showExtractionInitially) }
    var customPath by remember { mutableStateOf("") }
    var showCustomDestination by remember { mutableStateOf(false) }
    val supportsEncryptedHeaders = archiveName.substringAfterLast('.').lowercase() in setOf("7z", "rar", "rar5")
    val needsPasswordField = supportsEncryptedHeaders || entries.any { it.isEncrypted }
    val folders = remember(entries) {
        val children = mutableMapOf<String, MutableMap<String, ArchiveBrowserRow>>()
        for (entry in entries) {
            var path = entry.name.trimEnd('/')
            var item = entry
            while (path.isNotEmpty()) {
                val parent = path.substringBeforeLast('/', "")
                val siblings = children.getOrPut(parent) { linkedMapOf() }
                val alreadyIndexed = siblings.putIfAbsent(path, ArchiveBrowserRow(path, item)) != null
                if (item === entry) siblings[path] = ArchiveBrowserRow(path, entry)
                if (alreadyIndexed) break
                path = parent
                item = entry.copy(name = path, isDirectory = true)
            }
        }
        children.mapValues { (_, rows) ->
            rows.values.sortedWith(compareBy<ArchiveBrowserRow> { !it.entry.isDirectory }.thenBy { it.name.lowercase() })
        }
    }
    val visibleRows = folders[directory].orEmpty()
    val directorySelected = generateSequence(directory.takeIf(String::isNotEmpty)) {
        it.substringBeforeLast('/', "").takeIf(String::isNotEmpty)
    }.any { it in selected }
    val selectedEntries = remember(entries, selected) {
        entries.filterTo(mutableListOf()) { entry ->
            val path = entry.name.trimEnd('/')
            path in selected || generateSequence(path.substringBeforeLast('/', "")) {
                it.substringBeforeLast('/', "").takeIf(String::isNotEmpty)
            }.any { it in selected }
        }.mapTo(linkedSetOf()) { it.name }
    }

    fun goBack() {
        if (directory.isEmpty()) onDismiss() else directory = directory.substringBeforeLast('/', "")
    }
    if (!showBrowser) return

    Dialog(
        onDismissRequest = ::goBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        BackHandler(onBack = ::goBack)
        Surface(modifier = Modifier.fillMaxSize(), color = colors.listSurface) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = ::goBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = archiveName,
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(textDirection = TextDirection.Content),
                        )
                        if (directory.isNotEmpty()) {
                            Text(
                                text = directory,
                                fontFamily = RobotoFontFamily,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(textDirection = TextDirection.Ltr),
                            )
                        }
                    }
                    TextButton(
                        enabled = !isLoading && !isOpeningPreview && errorMessage == null && entries.isNotEmpty(),
                        onClick = { showExtraction = true },
                    ) {
                        Text(stringResource(R.string.archive_extract), fontFamily = NotoSansArabicFontFamily)
                    }
                }
                if (needsPasswordField) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.archive_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
                if (supportsEncryptedHeaders && errorMessage != null && !isLoading) {
                    TextButton(enabled = password.isNotEmpty(), onClick = { onUnlock(password) }) {
                        Text(stringResource(R.string.archive_unlock))
                    }
                }
                val message = when {
                    isLoading -> stringResource(R.string.archive_loading)
                    errorMessage != null -> errorMessage
                    isOpeningPreview -> stringResource(R.string.archive_preview_loading)
                    previewError != null -> previewError
                    entries.isEmpty() -> stringResource(R.string.archive_empty)
                    else -> null
                }
                message?.let { Text(it, Modifier.padding(16.dp), color = colors.textSecondary, fontFamily = NotoSansArabicFontFamily) }
                LazyColumn {
                    items(visibleRows, key = { it.path }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !isOpeningPreview) {
                                if (row.entry.isDirectory) directory = row.path
                                else onPreview(row.entry, password.takeIf(String::isNotEmpty))
                            }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = row.path in selected || directorySelected,
                                enabled = !directorySelected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) selected + row.path else selected - row.path
                                },
                            )
                            FileExtensionIcon(
                                fileName = row.name,
                                isDirectory = row.entry.isDirectory,
                                size = 30.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                                Text(
                                    text = row.name,
                                    fontFamily = RobotoFontFamily,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(textDirection = TextDirection.Content),
                                )
                                if (!row.entry.isDirectory) {
                                    Text(
                                        text = "${row.entry.sizeBytes} B",
                                        color = colors.textSecondary,
                                        fontFamily = RobotoFontFamily,
                                        style = TextStyle(textDirection = TextDirection.Ltr),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExtraction && !isLoading && errorMessage == null && entries.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showExtraction = false },
            containerColor = colors.listSurface,
            title = { Text(stringResource(R.string.archive_extract)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(destinations, key = { "${it.label}|${it.path}" }) { destination ->
                        if (selectedEntries.isNotEmpty()) {
                            Button(onClick = { onExtract(selectedEntries, destination.path, password.takeIf(String::isNotEmpty)) }) {
                                Text(stringResource(R.string.archive_extract_selected_to, destination.label))
                            }
                        }
                        Button(onClick = { onExtract(null, destination.path, password.takeIf(String::isNotEmpty)) }) {
                            Text(stringResource(R.string.archive_extract_all_to, destination.label))
                        }
                    }
                    item {
                        TextButton(onClick = { showCustomDestination = !showCustomDestination }) {
                            Text(stringResource(R.string.archive_other_folder))
                        }
                        if (showCustomDestination) {
                            OutlinedTextField(
                                value = customPath,
                                onValueChange = { customPath = it },
                                label = { Text(stringResource(R.string.archive_folder_path)) },
                                singleLine = true,
                                textStyle = TextStyle(textDirection = TextDirection.Ltr),
                            )
                            if (selectedEntries.isNotEmpty()) {
                                TextButton(enabled = File(customPath.trim()).isAbsolute,
                                    onClick = { onExtract(selectedEntries, customPath.trim(), password.takeIf(String::isNotEmpty)) }) {
                                    Text(stringResource(R.string.archive_extract_selected))
                                }
                            }
                            TextButton(enabled = File(customPath.trim()).isAbsolute,
                                onClick = { onExtract(null, customPath.trim(), password.takeIf(String::isNotEmpty)) }) {
                                Text(stringResource(R.string.archive_extract_all))
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExtraction = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}
