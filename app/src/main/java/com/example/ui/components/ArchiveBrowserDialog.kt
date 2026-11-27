package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ArchiveEntry
import com.example.ui.theme.LocalAppColors
import com.example.ui.theme.NotoSansArabicFontFamily
import com.example.ui.theme.RobotoFontFamily

 data class ArchiveDestination(val label: String, val path: String)

@Composable
fun ArchiveBrowserDialog(
    archiveName: String,
    entries: List<ArchiveEntry>,
    destinations: List<ArchiveDestination>,
    isLoading: Boolean = false,
    errorMessage: String? = null,
    onDismiss: () -> Unit,
    onExtract: (selectedEntries: Set<String>?, destinationPath: String, password: String?) -> Unit,
) {
    val colors = LocalAppColors.current
    var selected by remember(archiveName) { mutableStateOf(emptySet<String>()) }
    var password by remember(archiveName) { mutableStateOf("") }
    val hasSelection = selected.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.listSurface,
        title = {
            Column {
                Text(archiveName, fontFamily = RobotoFontFamily, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                Text("تصفح الأرشيف", fontFamily = NotoSansArabicFontFamily, fontSize = 13.sp, color = colors.textSecondary)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (entries.any { it.isEncrypted }) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("كلمة مرور ZIP (إن وجدت)", fontFamily = NotoSansArabicFontFamily) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                when {
                    isLoading -> Text("جارٍ قراءة محتويات الأرشيف…", fontFamily = NotoSansArabicFontFamily, color = colors.textSecondary)
                    errorMessage != null -> Text(errorMessage, fontFamily = NotoSansArabicFontFamily, color = colors.textSecondary)
                    entries.isEmpty() -> Text("الأرشيف فارغ", fontFamily = NotoSansArabicFontFamily, color = colors.textSecondary)
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = selected.size == entries.size,
                                onCheckedChange = {
                                    selected = if (selected.size == entries.size) emptySet() else entries.mapTo(LinkedHashSet()) { it.name }
                                },
                            )
                            Text("تحديد الكل (${entries.size})", fontFamily = NotoSansArabicFontFamily, color = colors.textPrimary)
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 300.dp),
                        ) {
                            items(entries, key = { it.name }) { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = entry.name in selected,
                                        onCheckedChange = { checked ->
                                            selected = if (checked) selected + entry.name else selected - entry.name
                                        },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name + if (entry.isDirectory) "/" else "",
                                            fontFamily = RobotoFontFamily,
                                            fontSize = 12.5.sp,
                                            color = colors.textPrimary,
                                            maxLines = 2,
                                        )
                                        if (!entry.isDirectory) {
                                            Text("${entry.sizeBytes} B", fontFamily = RobotoFontFamily, fontSize = 10.5.sp, color = colors.textSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (!isLoading && errorMessage == null && entries.isNotEmpty()) destinations.forEach { destination ->
                    if (hasSelection) {
                        Button(
                            onClick = { onExtract(selected, destination.path, password.takeIf { it.isNotEmpty() }) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("استخراج المحدد إلى ${destination.label}", fontFamily = NotoSansArabicFontFamily)
                        }
                    }
                    Button(
                        onClick = { onExtract(null, destination.path, password.takeIf { it.isNotEmpty() }) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("استخراج الكل إلى ${destination.label}", fontFamily = NotoSansArabicFontFamily)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق", fontFamily = NotoSansArabicFontFamily) }
        },
    )
}
