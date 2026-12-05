package com.smartfilemaster.pro.util

import android.content.Context
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.model.BatchOperationResult
import com.smartfilemaster.pro.model.OperationErrorCode
import com.smartfilemaster.pro.model.OperationStatus
import com.smartfilemaster.pro.model.OperationType

object OperationMessageLocalizer {
    fun progressLabel(context: Context, type: OperationType): String = context.getString(
        when (type) {
            OperationType.COPY -> R.string.ui_copying
            OperationType.MOVE -> R.string.ui_moving
            OperationType.DELETE -> R.string.ui_deleting
            OperationType.RENAME -> R.string.ui_renaming
            OperationType.CREATE_FOLDER -> R.string.ui_creating_folder
            OperationType.CREATE_FILE -> R.string.ui_creating_file
            OperationType.COMPRESS -> R.string.ui_compressing
            OperationType.EXTRACT -> R.string.ui_extracting
        }
    )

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
            OperationStatus.SUCCESS -> context.getString(R.string.op_status_success)
            OperationStatus.SKIPPED -> context.getString(R.string.op_status_skipped)
            OperationStatus.CANCELLED -> context.getString(R.string.op_status_cancelled)
            OperationStatus.FAILED -> localizedFailures.firstOrNull()?.reason
                ?: errorMessage(context, result.primaryErrorCode, context.getString(R.string.op_status_failed))
            OperationStatus.PARTIAL -> context.getString(R.string.op_status_partial)
        }
        return result.copy(
            failedItems = localizedFailures,
            partialMoveItems = localizedPartials,
            summaryMessage = summary,
        )
    }
}
