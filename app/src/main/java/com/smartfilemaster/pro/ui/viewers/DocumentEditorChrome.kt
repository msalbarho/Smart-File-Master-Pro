package com.smartfilemaster.pro.ui.viewers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.data.FileOperationsEngine
import com.smartfilemaster.pro.ui.theme.BadgePptOrange
import com.smartfilemaster.pro.ui.theme.DangerRed
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import java.io.File

/**
 * Bounded Undo/Redo snapshot history stack for document editing states.
 */
class EditHistoryStack<T>(private val maxCapacity: Int = 60) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun pushSnapshot(previousState: T) {
        if (undoStack.lastOrNull() == previousState) return
        if (undoStack.size >= maxCapacity) undoStack.removeFirst()
        undoStack.addLast(previousState)
        redoStack.clear()
    }

    fun undo(currentState: T): T? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        if (redoStack.size >= maxCapacity) redoStack.removeFirst()
        redoStack.addLast(currentState)
        return prev
    }

    fun redo(currentState: T): T? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        if (undoStack.size >= maxCapacity) undoStack.removeFirst()
        undoStack.addLast(currentState)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}

@Composable
fun DocumentEditToggleButton(
    isEditing: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onToggle,
        enabled = enabled,
        modifier = modifier.testTag("doc_edit_toggle_button"),
    ) {
        Icon(
            imageVector = Icons.Rounded.EditNote,
            contentDescription = stringResource(R.string.cd_toggle_edit_mode),
            tint = if (isEditing) Color(0xFFFFD54F) else Color.White,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
fun UnsavedChangesBadge(modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xFFFFD54F),
        contentColor = Color(0xFF1F2937),
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.testTag("doc_unsaved_badge"),
    ) {
        Text(
            text = stringResource(R.string.doc_unsaved_badge),
            fontFamily = NotoSansArabicFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun ReadOnlyNoticeBanner(
    reason: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val appColors = LocalAppColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(appColors.selectionBg)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("doc_readonly_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = BadgePptOrange,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = reason,
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 12.sp,
            color = appColors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.testTag("doc_save_editable_copy_btn")) {
                Text(actionLabel, fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun UnsavedChangesDialog(
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onContinue: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onContinue,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.doc_unsaved_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = appColors.textPrimary,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.doc_unsaved_message),
                fontFamily = NotoSansArabicFontFamily,
                color = appColors.textPrimary,
            )
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onSave,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.fillMaxWidth().testTag("unsaved_save_button"),
                ) {
                    Text(stringResource(R.string.doc_unsaved_save), fontFamily = NotoSansArabicFontFamily, color = Color.White)
                }
                OutlinedButton(
                    onClick = onDiscard,
                    modifier = Modifier.fillMaxWidth().testTag("unsaved_discard_button"),
                ) {
                    Text(stringResource(R.string.doc_unsaved_discard), fontFamily = NotoSansArabicFontFamily, color = DangerRed)
                }
                TextButton(
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth().testTag("unsaved_continue_button"),
                ) {
                    Text(stringResource(R.string.doc_unsaved_continue), fontFamily = NotoSansArabicFontFamily)
                }
            }
        },
    )
}

@Composable
fun DocumentSaveAsDialog(
    directory: File,
    suggestedFileName: String,
    onDismiss: () -> Unit,
    onConfirmSaveAs: (File) -> Unit,
) {
    val appColors = LocalAppColors.current
    var name by remember(suggestedFileName) { mutableStateOf(suggestedFileName) }
    val invalidName = remember(name) {
        name.isNotBlank() && FileOperationsEngine().validateEntryNameCode(name.trim()) != null
    }
    val nameError = if (invalidName) stringResource(R.string.ui_invalid_file_name) else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.doc_save_as_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = directory.absolutePath,
                    fontFamily = RobotoFontFamily,
                    fontSize = 11.5.sp,
                    color = appColors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.doc_save_as_filename), fontFamily = NotoSansArabicFontFamily) },
                    isError = nameError != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("doc_save_as_input"),
                )
                if (nameError != null) {
                    Text(nameError, fontFamily = NotoSansArabicFontFamily, fontSize = 12.sp, color = DangerRed)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty() && nameError == null) {
                        onConfirmSaveAs(File(directory, trimmed))
                    }
                },
                enabled = name.trim().isNotEmpty() && nameError == null,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                modifier = Modifier.testTag("doc_save_as_confirm"),
            ) {
                Text(stringResource(R.string.action_save), fontFamily = NotoSansArabicFontFamily, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
            }
        },
    )
}

@Composable
fun DocumentOverwriteConfirmDialog(
    destinationName: String,
    onConfirmOverwrite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(stringResource(R.string.doc_save_as_overwrite_title), fontFamily = NotoSansArabicFontFamily, color = appColors.textPrimary)
        },
        text = {
            Text(
                text = "${stringResource(R.string.doc_save_as_overwrite_msg)}\n($destinationName)",
                fontFamily = NotoSansArabicFontFamily,
                color = appColors.textPrimary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmOverwrite,
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
            ) {
                Text(stringResource(R.string.conflict_replace), fontFamily = NotoSansArabicFontFamily, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
            }
        },
    )
}

@Composable
fun DocumentExternalConflictDialog(
    deletedExternally: Boolean,
    onSaveAs: () -> Unit,
    onReloadOriginal: () -> Unit,
    onExplicitReplace: () -> Unit,
    onCancel: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.doc_conflict_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = BadgePptOrange,
            )
        },
        text = {
            Text(
                text = stringResource(
                    if (deletedExternally) R.string.doc_conflict_deleted_message else R.string.doc_conflict_message
                ),
                fontFamily = NotoSansArabicFontFamily,
                color = appColors.textPrimary,
            )
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onSaveAs,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.fillMaxWidth().testTag("conflict_save_as_btn"),
                ) {
                    Text(stringResource(R.string.doc_action_save_as), fontFamily = NotoSansArabicFontFamily, color = Color.White)
                }
                if (!deletedExternally) {
                    OutlinedButton(
                        onClick = onReloadOriginal,
                        modifier = Modifier.fillMaxWidth().testTag("conflict_reload_btn"),
                    ) {
                        Text(stringResource(R.string.doc_conflict_reload), fontFamily = NotoSansArabicFontFamily)
                    }
                }
                OutlinedButton(
                    onClick = onExplicitReplace,
                    modifier = Modifier.fillMaxWidth().testTag("conflict_replace_anyway_btn"),
                ) {
                    Text(stringResource(R.string.doc_conflict_replace_anyway), fontFamily = NotoSansArabicFontFamily, color = DangerRed)
                }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
                }
            }
        },
    )
}

@Composable
fun TextEncodingFallbackDialog(
    reason: String,
    onConvertToUtf8AndSave: () -> Unit,
    onSaveAsUtf8: () -> Unit,
    onCancel: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.doc_encoding_unmappable_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                color = BadgePptOrange,
            )
        },
        text = {
            Text(reason, fontFamily = NotoSansArabicFontFamily, color = appColors.textPrimary)
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onConvertToUtf8AndSave,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                    modifier = Modifier.fillMaxWidth().testTag("encoding_convert_utf8_btn"),
                ) {
                    Text(stringResource(R.string.doc_encoding_convert_utf8), fontFamily = NotoSansArabicFontFamily, color = Color.White)
                }
                OutlinedButton(
                    onClick = onSaveAsUtf8,
                    modifier = Modifier.fillMaxWidth().testTag("encoding_save_as_utf8_btn"),
                ) {
                    Text(stringResource(R.string.doc_encoding_save_as_utf8), fontFamily = NotoSansArabicFontFamily)
                }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
                }
            }
        },
    )
}
