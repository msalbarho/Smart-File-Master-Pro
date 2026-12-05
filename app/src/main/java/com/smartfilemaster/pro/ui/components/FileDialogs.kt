package com.smartfilemaster.pro.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.text.BidiFormatter
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.BatchOperationResult
import com.smartfilemaster.pro.model.ConflictDecision
import com.smartfilemaster.pro.model.ConflictPromptState
import com.smartfilemaster.pro.model.ConflictResolution
import com.smartfilemaster.pro.model.ConflictType
import com.smartfilemaster.pro.model.FileDetails
import com.smartfilemaster.pro.model.FileItem
import com.smartfilemaster.pro.model.OperationProgress
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.OperationType
import com.smartfilemaster.pro.model.PaneId
import com.smartfilemaster.pro.model.PendingTransferConfirmation
import com.smartfilemaster.pro.model.RecoveryReport
import com.smartfilemaster.pro.model.RenameValidationResult
import com.smartfilemaster.pro.model.SortField
import com.smartfilemaster.pro.model.SortOrder
import com.smartfilemaster.pro.ui.theme.BadgePptOrange
import com.smartfilemaster.pro.ui.theme.DangerRed
import com.smartfilemaster.pro.ui.theme.LocalAppColors
import com.smartfilemaster.pro.ui.theme.NotoSansArabicFontFamily
import com.smartfilemaster.pro.ui.theme.RobotoFontFamily
import com.smartfilemaster.pro.util.FileFormatters
import com.smartfilemaster.pro.util.OperationMessageLocalizer
import com.smartfilemaster.pro.viewmodel.NewDocumentKind

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmLabel: String = stringResource(R.string.action_confirm),
    validator: ((String) -> String?)? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val appColors = LocalAppColors.current
    var text by remember { mutableStateOf(initialValue) }
    val errorText = remember(text) {
        if (text.isEmpty()) null else validator?.invoke(text)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = title,
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(label, fontFamily = NotoSansArabicFontFamily) },
                    isError = errorText != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = errorText,
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = DangerRed,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = text.trim()
                    val err = validator?.invoke(trimmed)
                    if (trimmed.isNotEmpty() && err == null) {
                        onConfirm(trimmed)
                        onDismiss()
                    }
                },
                enabled = text.trim().isNotEmpty() && errorText == null,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
            ) {
                Text(confirmLabel, fontFamily = NotoSansArabicFontFamily, color = Color.White)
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
fun RenameItemDialog(
    item: FileItem,
    validator: (String) -> RenameValidationResult,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val appColors = LocalAppColors.current
    val initialSelection = remember(item.name, item.isDirectory) {
        if (item.isDirectory) {
            TextRange(0, item.name.length)
        } else {
            val dot = item.name.lastIndexOf('.')
            if (dot > 0) TextRange(0, dot) else TextRange(0, item.name.length)
        }
    }
    var fieldValue by remember(item.path) {
        mutableStateOf(TextFieldValue(text = item.name, selection = initialSelection))
    }
    val validation = remember(fieldValue.text) { validator(fieldValue.text) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.action_rename),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = fieldValue,
                    onValueChange = { fieldValue = it },
                    label = { Text(stringResource(R.string.ui_new_name), fontFamily = NotoSansArabicFontFamily) },
                    isError = validation is RenameValidationResult.Invalid,
                    singleLine = true,
                    textStyle = TextStyle(textDirection = TextDirection.Content),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_input_field"),
                )
                Spacer(modifier = Modifier.height(6.dp))
                when (validation) {
                    is RenameValidationResult.Invalid -> {
                        Text(
                            text = validation.reason,
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = DangerRed,
                        )
                    }
                    is RenameValidationResult.ExtensionChangedWarning -> {
                        Text(
                            text = stringResource(R.string.rename_ext_warning),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = BadgePptOrange,
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            val canSubmit = validation is RenameValidationResult.Valid ||
                validation is RenameValidationResult.ExtensionChangedWarning
            Button(
                onClick = {
                    if (canSubmit) {
                        onConfirm(fieldValue.text.trim())
                        onDismiss()
                    }
                },
                enabled = canSubmit,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
            ) {
                Text(stringResource(R.string.action_confirm), fontFamily = NotoSansArabicFontFamily, color = Color.White)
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
fun ConfirmDeleteDialog(
    count: Int,
    singleName: String?,
    containsDirectory: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val message = if (count == 1 && singleName != null) {
        stringResource(R.string.ui_delete_named, BidiFormatter.getInstance(LocalLayoutDirection.current == LayoutDirection.Rtl).unicodeWrap(singleName))
    } else {
        pluralStringResource(R.plurals.ui_confirm_permanent_delete, count, count)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.ui_confirm_delete),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = message,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 14.sp,
                    color = appColors.textPrimary,
                )
                if (containsDirectory) {
                    Text(
                        text = stringResource(R.string.delete_dir_warning),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = DangerRed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(DangerRed.copy(alpha = 0.10f))
                            .padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
            ) {
                Text(stringResource(R.string.action_delete), fontFamily = NotoSansArabicFontFamily, color = Color.White)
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
fun OperationProgressDialog(
    progress: OperationProgress,
    onCancel: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = if (progress.isCancelling) {
                    stringResource(R.string.op_cancelling)
                } else {
                    OperationMessageLocalizer.progressLabel(LocalContext.current, progress.operationType)
                },
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (progress.currentItemName.isNotEmpty()) {
                    Text(
                        text = progress.currentItemName,
                        fontFamily = RobotoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.5.sp,
                        color = appColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(textDirection = TextDirection.Content),
                    )
                }
                if (progress.isIndeterminate) {
                    LinearProgressIndicator(
                        color = appColors.activeAccent,
                        trackColor = appColors.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        color = appColors.activeAccent,
                        trackColor = appColors.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.ui_files_progress, progress.processedFiles, progress.totalFiles),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 12.sp,
                        color = appColors.textSecondary,
                    )
                    if (!progress.isIndeterminate) {
                        Text(
                            text = "${progress.percentInt}%",
                            fontFamily = RobotoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = appColors.activeAccent,
                        )
                    }
                }
                if (progress.totalBytes > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${FileFormatters.formatSize(progress.bytesProcessed)} / ${FileFormatters.formatSize(progress.totalBytes)}",
                            fontFamily = RobotoFontFamily,
                            fontSize = 11.5.sp,
                            color = appColors.textSecondary,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                        )
                        val speedStr = if (progress.speedBytesPerSec > 0L) {
                            "${FileFormatters.formatSize(progress.speedBytesPerSec)}/s"
                        } else ""
                        val etaStr = progress.estimatedRemainingSeconds?.let { sec ->
                            " • ${FileFormatters.formatDuration(sec * 1000L)}"
                        } ?: ""
                        if (speedStr.isNotEmpty()) {
                            Text(
                                text = "$speedStr$etaStr",
                                fontFamily = RobotoFontFamily,
                                fontSize = 11.5.sp,
                                color = appColors.textSecondary,
                                style = TextStyle(textDirection = TextDirection.Ltr),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancel,
                enabled = !progress.isCancelling,
                modifier = Modifier.testTag("cancel_operation_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    fontFamily = NotoSansArabicFontFamily,
                    color = DangerRed,
                )
            }
        },
    )
}

@Composable
fun ConflictResolutionDialog(
    conflict: ConflictPromptState,
    onDecision: (ConflictDecision) -> Unit,
) {
    val appColors = LocalAppColors.current
    var applyToAll by remember(conflict.sourcePath) { mutableStateOf(false) }

    val titleRes = when (conflict.conflictType) {
        ConflictType.FILE_EXISTS -> R.string.conflict_title_file
        ConflictType.DIRECTORY_EXISTS -> R.string.conflict_title_dir
        ConflictType.TYPE_MISMATCH -> R.string.conflict_title_type_mismatch
    }

    AlertDialog(
        onDismissRequest = { onDecision(ConflictDecision(ConflictResolution.CANCEL)) },
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(titleRes),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = conflict.sourceName,
                    fontFamily = RobotoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = appColors.activeAccent,
                    style = TextStyle(textDirection = TextDirection.Content),
                )
                ConflictInfoBox(
                    heading = stringResource(R.string.ui_source),
                    sizeBytes = conflict.sourceSizeBytes,
                    isDir = conflict.sourceIsDirectory,
                    modifiedMillis = conflict.sourceLastModified,
                )
                ConflictInfoBox(
                    heading = stringResource(R.string.ui_existing_destination),
                    sizeBytes = conflict.destinationSizeBytes,
                    isDir = conflict.destinationIsDirectory,
                    modifiedMillis = conflict.destinationLastModified,
                )
                if (conflict.conflictType != ConflictType.TYPE_MISMATCH) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { applyToAll = !applyToAll }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = applyToAll,
                            onCheckedChange = { applyToAll = it },
                            colors = CheckboxDefaults.colors(checkedColor = appColors.activeAccent),
                        )
                        Text(
                            text = stringResource(R.string.conflict_apply_all),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 13.sp,
                            color = appColors.textPrimary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (conflict.conflictType != ConflictType.TYPE_MISMATCH) {
                    Button(
                        onClick = { onDecision(ConflictDecision(ConflictResolution.REPLACE, applyToAll)) },
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                        modifier = Modifier.fillMaxWidth().testTag("conflict_replace_button"),
                    ) {
                        Text(
                            text = if (conflict.conflictType == ConflictType.DIRECTORY_EXISTS) stringResource(R.string.ui_merge_replace)
                            else stringResource(R.string.conflict_replace),
                            fontFamily = NotoSansArabicFontFamily,
                            color = Color.White,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onDecision(ConflictDecision(ConflictResolution.KEEP_BOTH, applyToAll)) },
                    modifier = Modifier.fillMaxWidth().testTag("conflict_keep_both_button"),
                ) {
                    Text(stringResource(R.string.conflict_keep_both), fontFamily = NotoSansArabicFontFamily)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onDecision(ConflictDecision(ConflictResolution.SKIP, applyToAll)) },
                        modifier = Modifier.weight(1f).testTag("conflict_skip_button"),
                    ) {
                        Text(stringResource(R.string.conflict_skip), fontFamily = NotoSansArabicFontFamily)
                    }
                    TextButton(
                        onClick = { onDecision(ConflictDecision(ConflictResolution.CANCEL, false)) },
                        modifier = Modifier.weight(1f).testTag("conflict_cancel_button"),
                    ) {
                        Text(
                            stringResource(R.string.conflict_cancel_op),
                            fontFamily = NotoSansArabicFontFamily,
                            color = DangerRed,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun ConflictInfoBox(
    heading: String,
    sizeBytes: Long,
    isDir: Boolean,
    modifiedMillis: Long,
) {
    val appColors = LocalAppColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(appColors.background)
            .padding(8.dp),
    ) {
        Text(
            text = heading,
            fontFamily = NotoSansArabicFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.5.sp,
            color = appColors.textSecondary,
        )
        Text(
            text = if (isDir) stringResource(R.string.ui_folder_modified, FileFormatters.formatDate(modifiedMillis))
            else "${FileFormatters.formatSize(sizeBytes)} • ${FileFormatters.formatDate(modifiedMillis)}",
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 12.5.sp,
            color = appColors.textPrimary,
        )
    }
}

@Composable
fun BatchResultDialog(
    result: BatchOperationResult,
    onDismiss: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val statusTitle = when (result.status) {
        OperationStatus.SUCCESS -> stringResource(R.string.op_status_success)
        OperationStatus.PARTIAL -> stringResource(R.string.op_status_partial)
        OperationStatus.SKIPPED -> stringResource(R.string.op_status_skipped)
        OperationStatus.CANCELLED -> stringResource(R.string.op_status_cancelled)
        OperationStatus.FAILED -> stringResource(R.string.op_status_failed)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = statusTitle,
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = if (result.status == OperationStatus.FAILED) DangerRed else appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = result.summaryMessage,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 13.5.sp,
                    color = appColors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.ui_operation_counts, result.totalRequested, result.succeededPaths.size, result.skippedPaths.size, result.failedItems.size, result.cancelledPaths.size),
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 12.sp,
                    color = appColors.textSecondary,
                )
                if (result.partialMoveItems.isNotEmpty()) {
                    HorizontalDivider(color = appColors.divider)
                    Text(
                        text = if (result.operationType == OperationType.COPY) {
                            stringResource(R.string.ui_incomplete_or_skipped)
                        } else {
                            stringResource(R.string.ui_copied_source_retained)
                        },
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = BadgePptOrange,
                    )
                    result.partialMoveItems.take(8).forEach { partial ->
                        Text(
                            text = "• ${partial.sourcePath}: ${partial.reason}",
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                        )
                    }
                }
                if (result.failedItems.isNotEmpty()) {
                    HorizontalDivider(color = appColors.divider)
                    Text(
                        text = stringResource(R.string.ui_failure_reasons),
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = DangerRed,
                    )
                    result.failedItems.take(8).forEach { failure ->
                        Text(
                            text = "• ${failure.name}: ${failure.reason}",
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_ok), fontFamily = NotoSansArabicFontFamily, color = appColors.activeAccent)
            }
        },
    )
}

@Composable
fun RecoveryReportDialog(
    report: RecoveryReport,
    onDismiss: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val hasWarnings = report.ambiguousBackupPaths.isNotEmpty() ||
        report.corruptedJournalPaths.isNotEmpty() ||
        report.pendingUnresolvedCount > 0 ||
        report.errorReasons.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.ui_recover_operations),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = if (hasWarnings) BadgePptOrange else appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (report.restoredCount > 0) {
                    Text(
                        text = stringResource(R.string.recovery_restored_notice, report.restoredCount),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.5.sp,
                        color = appColors.textPrimary,
                    )
                }
                if (report.finalizedCount > 0) {
                    Text(
                        text = stringResource(R.string.recovery_completed_notice, report.finalizedCount),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.5.sp,
                        color = appColors.textPrimary,
                    )
                }
                if (report.ambiguousBackupPaths.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.err_recovery_ambiguous),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = BadgePptOrange,
                    )
                    report.ambiguousBackupPaths.take(6).forEach { backupPath ->
                        Text(
                            text = "• $backupPath",
                            fontFamily = RobotoFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                        )
                    }
                }
                if (report.corruptedJournalPaths.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.err_recovery_corrupted),
                        fontFamily = NotoSansArabicFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = DangerRed,
                    )
                    report.corruptedJournalPaths.take(6).forEach { journalPath ->
                        Text(
                            text = "• $journalPath",
                            fontFamily = RobotoFontFamily,
                            fontSize = 12.sp,
                            color = appColors.textSecondary,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                        )
                    }
                }
                if (hasWarnings) {
                    report.errorReasons.distinct().take(4).forEach { reason ->
                        Text(
                            text = "• $reason",
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 12.sp,
                            color = DangerRed,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("recovery_dismiss_button"),
            ) {
                Text(stringResource(R.string.ui_ok), fontFamily = NotoSansArabicFontFamily, color = appColors.activeAccent)
            }
        },
    )
}

@Composable
fun FilePropertiesDialog(
    details: FileDetails,
    onDismiss: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.ui_item_details),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(stringResource(R.string.ui_name), details.item.name, isLtr = true)
                DetailRow(stringResource(R.string.ui_path), details.item.path, isLtr = true)
                DetailRow(stringResource(R.string.ui_size), "${FileFormatters.formatSize(details.totalSizeBytes)} (${details.totalSizeBytes} B)")
                if (details.item.isDirectory) {
                    DetailRow(stringResource(R.string.ui_contents), stringResource(R.string.ui_folder_details_count, details.folderCount, details.fileCount))
                } else {
                    DetailRow(stringResource(R.string.ui_type), details.mimeType, isLtr = true)
                }
                DetailRow(stringResource(R.string.ui_last_modified), FileFormatters.formatDate(details.item.lastModifiedMillis))
                val perms = buildString {
                    append(if (details.item.isReadable) stringResource(R.string.ui_read_access) + " • " else "")
                    append(if (details.item.isWritable) stringResource(R.string.ui_write_access) else stringResource(R.string.ui_read_only))
                }
                DetailRow(stringResource(R.string.ui_permissions), perms)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_close), fontFamily = NotoSansArabicFontFamily, color = appColors.activeAccent)
            }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String, isLtr: Boolean = false) {
    val appColors = LocalAppColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            fontFamily = NotoSansArabicFontFamily,
            fontSize = 11.5.sp,
            color = appColors.textSecondary,
        )
        Text(
            text = value,
            fontFamily = if (isLtr) RobotoFontFamily else NotoSansArabicFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.5.sp,
            color = appColors.textPrimary,
            style = TextStyle(textDirection = if (isLtr) TextDirection.Ltr else TextDirection.Content),
        )
    }
}

@Composable
fun SortOptionsDialog(
    paneId: PaneId,
    showApplyToBoth: Boolean,
    currentField: SortField,
    currentOrder: SortOrder,
    onDismiss: () -> Unit,
    onApply: (SortField, SortOrder, Boolean) -> Unit,
) {
    val appColors = LocalAppColors.current
    var selectedField by remember(paneId, currentField) { mutableStateOf(currentField) }
    var selectedOrder by remember(paneId, currentOrder) { mutableStateOf(currentOrder) }
    var applyToBoth by remember(paneId) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.ui_sort_pane, paneId.name),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                SortField.entries.forEach { field ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedField = field }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedField == field,
                            onClick = { selectedField = field },
                            colors = RadioButtonDefaults.colors(selectedColor = appColors.activeAccent),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(when (field) {
                                SortField.NAME -> R.string.ui_name
                                SortField.SIZE -> R.string.ui_size
                                SortField.DATE -> R.string.ui_last_modified
                                SortField.TYPE -> R.string.ui_type
                            }),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 14.sp,
                            color = appColors.textPrimary,
                        )
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = appColors.divider)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    SortOrder.entries.forEach { order ->
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedOrder = order }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedOrder == order,
                                onClick = { selectedOrder = order },
                                colors = RadioButtonDefaults.colors(selectedColor = appColors.activeAccent),
                            )
                            Text(
                                text = stringResource(if (order == SortOrder.ASC) R.string.ui_sort_ascending else R.string.ui_sort_descending),
                                fontFamily = NotoSansArabicFontFamily,
                                fontSize = 13.5.sp,
                                color = appColors.textPrimary,
                            )
                        }
                    }
                }
                if (showApplyToBoth) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = appColors.divider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { applyToBoth = !applyToBoth }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = applyToBoth,
                            onCheckedChange = { applyToBoth = it },
                            colors = CheckboxDefaults.colors(checkedColor = appColors.activeAccent),
                        )
                        Text(
                            text = stringResource(R.string.ui_apply_both_panes),
                            fontFamily = NotoSansArabicFontFamily,
                            fontSize = 13.sp,
                            color = appColors.textPrimary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(selectedField, selectedOrder, applyToBoth)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
            ) {
                Text(stringResource(R.string.ui_apply), fontFamily = NotoSansArabicFontFamily, color = Color.White)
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
fun ConfirmCrossPaneTransferDialog(
    confirmation: PendingTransferConfirmation,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val appColors = LocalAppColors.current
    val count = confirmation.sourcePaths.size
    val firstItemName = confirmation.sourcePaths.firstOrNull()?.substringAfterLast(java.io.File.separatorChar) ?: ""
    val sourceLabel = stringResource(R.string.ui_pane, confirmation.sourcePaneId.name)
    val targetLabel = stringResource(R.string.ui_pane, confirmation.targetPaneId.name)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.confirm_move_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (count == 1 && firstItemName.isNotEmpty()) {
                        stringResource(R.string.ui_move_named, BidiFormatter.getInstance(LocalLayoutDirection.current == LayoutDirection.Rtl).unicodeWrap(firstItemName), sourceLabel, targetLabel)
                    } else {
                        stringResource(R.string.ui_move_selected, count, FileFormatters.formatSize(confirmation.totalBytes), sourceLabel, targetLabel)
                    },
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 13.5.sp,
                    color = appColors.textPrimary,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(appColors.background)
                        .padding(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_destination_path, targetLabel),
                        fontFamily = NotoSansArabicFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        color = appColors.textSecondary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = confirmation.destinationDirPath,
                        fontFamily = RobotoFontFamily,
                        fontSize = 12.5.sp,
                        color = appColors.activeAccent,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                modifier = Modifier.testTag("confirm_cross_pane_move_button"),
            ) {
                Text(
                    text = stringResource(R.string.confirm_move_now),
                    fontFamily = NotoSansArabicFontFamily,
                    color = Color.White,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_cross_pane_move_button"),
            ) {
                Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
            }
        },
    )
}

@Composable
fun NewDocumentDialog(
    initialKind: NewDocumentKind = NewDocumentKind.TXT,
    validator: (NewDocumentKind, String) -> String?,
    onDismiss: () -> Unit,
    onConfirm: (NewDocumentKind, String) -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        title = {
            Text(
                text = stringResource(R.string.doc_new_document_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            NewDocumentDialogContent(
                initialKind = initialKind,
                validator = validator,
                onDismiss = onDismiss,
                onConfirm = onConfirm,
                showInlineButtons = false,
            )
        },
        confirmButton = {},
        dismissButton = {},
    )
}

@Composable
internal fun NewDocumentDialogContent(
    initialKind: NewDocumentKind = NewDocumentKind.TXT,
    validator: (NewDocumentKind, String) -> String?,
    onDismiss: () -> Unit,
    onConfirm: (NewDocumentKind, String) -> Unit,
    showInlineButtons: Boolean = true,
) {
    val appColors = LocalAppColors.current
    var selectedKind by remember { mutableStateOf(initialKind) }
    var fileName by remember { mutableStateOf("${initialKind.defaultBaseName}.${initialKind.extension}") }
    val errorText = remember(selectedKind, fileName) {
        if (fileName.isBlank()) null else validator(selectedKind, fileName)
    }

    val typeLabels = listOf(
        NewDocumentKind.TXT to stringResource(R.string.doc_type_txt),
        NewDocumentKind.DOCX to stringResource(R.string.doc_type_docx),
        NewDocumentKind.CSV to stringResource(R.string.doc_type_csv),
        NewDocumentKind.XLSX to stringResource(R.string.doc_type_xlsx),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (showInlineButtons) Modifier else Modifier.heightIn(max = 360.dp))
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        typeLabels.forEach { (kind, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        val prevExt = ".${selectedKind.extension}"
                        val curTrimmed = fileName.trim()
                        val base = if (curTrimmed.lowercase().endsWith(prevExt)) {
                            curTrimmed.dropLast(prevExt.length)
                        } else {
                            curTrimmed.substringBeforeLast('.', curTrimmed)
                        }.ifBlank { kind.defaultBaseName }
                        val oldDefaults = NewDocumentKind.entries.map { it.defaultBaseName }.toSet()
                        val nextBase = if (base in oldDefaults) kind.defaultBaseName else base
                        selectedKind = kind
                        fileName = "$nextBase.${kind.extension}"
                    }
                    .padding(vertical = 3.dp, horizontal = 4.dp)
                    .testTag("new_doc_type_${kind.extension}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = selectedKind == kind,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = appColors.activeAccent),
                )
                Spacer(modifier = Modifier.width(4.dp))
                FileExtensionIcon(
                    fileName = "new.${kind.extension}",
                    size = 22.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = label,
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 14.sp,
                    color = appColors.textPrimary,
                )
            }
        }
        OutlinedTextField(
            value = fileName,
            onValueChange = { fileName = it },
            label = { Text(stringResource(R.string.doc_save_as_filename), fontFamily = NotoSansArabicFontFamily) },
            isError = errorText != null,
            singleLine = true,
            textStyle = TextStyle(textDirection = TextDirection.Content),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("new_document_name_field"),
        )
        if (errorText != null) {
            Text(
                text = errorText,
                fontFamily = NotoSansArabicFontFamily,
                fontSize = 12.sp,
                color = DangerRed,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), fontFamily = NotoSansArabicFontFamily)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    val trimmed = fileName.trim()
                    if (trimmed.isNotEmpty() && validator(selectedKind, trimmed) == null) {
                        onConfirm(selectedKind, trimmed)
                        onDismiss()
                    }
                },
                enabled = fileName.trim().isNotEmpty() && errorText == null,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                modifier = Modifier.testTag("new_document_confirm_button"),
            ) {
                Text(stringResource(R.string.action_confirm), fontFamily = NotoSansArabicFontFamily, color = Color.White)
            }
        }
    }
}

@Composable
fun AllFilesAccessDisclosureDialog(
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    val appColors = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.listSurface,
        modifier = Modifier.testTag("all_files_disclosure_dialog"),
        title = {
            Text(
                text = stringResource(R.string.all_files_disclosure_title),
                fontFamily = NotoSansArabicFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = appColors.textPrimary,
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.all_files_disclosure_body),
                    fontFamily = NotoSansArabicFontFamily,
                    fontSize = 14.sp,
                    color = appColors.textPrimary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onContinue,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.activeAccent),
                modifier = Modifier.testTag("all_files_disclosure_continue_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_continue),
                    fontFamily = NotoSansArabicFontFamily,
                    color = Color.White,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("all_files_disclosure_not_now_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_not_now),
                    fontFamily = NotoSansArabicFontFamily,
                    color = appColors.textSecondary,
                )
            }
        },
    )
}

