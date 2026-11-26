package com.example.util

import android.content.Context
import com.example.R
import com.example.model.BatchOperationResult
import com.example.model.OperationErrorCode
import com.example.model.OperationStatus

object OperationMessageLocalizer {

    fun errorMessage(context: Context, code: OperationErrorCode, fallback: String = ""): String {
        val resId = when (code) {
            OperationErrorCode.NONE -> return fallback
            OperationErrorCode.PERMISSION_DENIED -> R.string.err_permission_denied
            OperationErrorCode.FILE_NOT_FOUND -> R.string.err_file_not_found
            OperationErrorCode.SOURCE_UNAVAILABLE -> R.string.err_source_unavailable
            OperationErrorCode.DEST_UNAVAILABLE -> R.string.err_dest_unavailable
            OperationErrorCode.INSUFFICIENT_STORAGE -> R.string.err_insufficient_storage
            OperationErrorCode.DUPLICATE_NAME -> R.string.err_duplicate_name
            OperationErrorCode.INVALID_NAME -> R.string.err_invalid_name
            OperationErrorCode.READ_FAILURE -> R.string.err_read_failure
            OperationErrorCode.WRITE_FAILURE -> R.string.err_write_failure
            OperationErrorCode.SYNC_FAILURE -> R.string.err_sync_failure
            OperationErrorCode.VERIFICATION_FAILED -> R.string.err_verification_failed
            OperationErrorCode.DELETE_FAILED -> R.string.err_delete_failed
            OperationErrorCode.CANCELLED -> R.string.err_cancelled
            OperationErrorCode.PARTIAL_FAILURE -> R.string.err_partial_failure
            OperationErrorCode.SELF_OR_DESCENDANT -> R.string.err_self_or_descendant
            OperationErrorCode.SAME_FILE -> R.string.err_same_file
            OperationErrorCode.PROTECTED_ROOT -> R.string.err_protected_root
            OperationErrorCode.BUSY_OPERATION -> R.string.err_busy_operation
            OperationErrorCode.SYMLINK_UNSUPPORTED -> R.string.err_symlink_unsupported
            OperationErrorCode.SOURCE_CHANGED -> R.string.err_source_changed
            OperationErrorCode.DEST_CHANGED -> R.string.err_dest_changed
            OperationErrorCode.DIR_NOT_EMPTY -> R.string.err_dir_not_empty_after_copy
            OperationErrorCode.CANONICAL_FAILED -> R.string.err_canonical_failed
            OperationErrorCode.BACKUP_RESTORE_FAILED -> R.string.err_backup_restore_failed
            OperationErrorCode.JOURNAL_FAILURE -> R.string.err_journal_failure
            OperationErrorCode.TYPE_MISMATCH -> R.string.conflict_title_type_mismatch
            OperationErrorCode.UNKNOWN -> return fallback.ifBlank { context.getString(R.string.op_status_failed) }
        }
        return context.getString(resId)
    }

    fun localizeResult(context: Context, result: BatchOperationResult): BatchOperationResult {
        val localizedFailures = result.failedItems.map { item ->
            val msg = if (item.errorCode != OperationErrorCode.UNKNOWN && item.errorCode != OperationErrorCode.NONE) {
                errorMessage(context, item.errorCode, item.reason)
            } else {
                item.reason
            }
            item.copy(reason = msg)
        }
        val localizedPartials = result.partialMoveItems.map { partial ->
            val msg = if (partial.errorCode != OperationErrorCode.UNKNOWN && partial.errorCode != OperationErrorCode.NONE) {
                errorMessage(context, partial.errorCode, partial.reason)
            } else {
                partial.reason
            }
            partial.copy(reason = msg)
        }
        val summary = when (result.status) {
            OperationStatus.SUCCESS -> "تم ${result.operationType.labelAr} ${result.succeededPaths.size} عنصر بنجاح"
            OperationStatus.SKIPPED -> "تم تخطي ${result.skippedPaths.size} عنصر"
            OperationStatus.CANCELLED -> context.getString(R.string.op_status_cancelled)
            OperationStatus.FAILED -> localizedFailures.firstOrNull()?.reason
                ?: errorMessage(context, result.primaryErrorCode, context.getString(R.string.op_status_failed))
            OperationStatus.PARTIAL -> buildString {
                append(context.getString(R.string.op_status_partial))
                append(": نجح ${result.succeededPaths.size}")
                if (result.skippedPaths.isNotEmpty()) append(" • تخطي ${result.skippedPaths.size}")
                if (localizedPartials.isNotEmpty()) {
                    val label = if (result.operationType == com.example.model.OperationType.COPY) "غير مكتمل" else "محفوظ بالمصدر"
                    append(" • $label ${localizedPartials.size}")
                }
                if (localizedFailures.isNotEmpty()) append(" • فشل ${localizedFailures.size}")
                if (result.cancelledPaths.isNotEmpty()) append(" • ملغى ${result.cancelledPaths.size}")
            }
        }
        return result.copy(
            failedItems = localizedFailures,
            partialMoveItems = localizedPartials,
            summaryMessage = summary,
        )
    }
}
