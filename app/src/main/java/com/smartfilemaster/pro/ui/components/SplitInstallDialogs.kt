package com.smartfilemaster.pro.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartfilemaster.pro.R
import com.smartfilemaster.pro.install.FailureReason
import com.smartfilemaster.pro.install.ObbNote
import com.smartfilemaster.pro.install.SplitApkInstaller
import com.smartfilemaster.pro.install.SplitInstallState
import com.smartfilemaster.pro.util.FileFormatters

/** Shows progress, the result, and readable errors for split-APK installs. */
@Composable
fun SplitInstallStatusHost(onInstalled: () -> Unit = {}) {
    val context = LocalContext.current
    val state by SplitApkInstaller.state.collectAsStateWithLifecycle()
    LaunchedEffect(state) { if (state is SplitInstallState.Success) onInstalled() }
    when (val s = state) {
        SplitInstallState.Idle -> Unit
        is SplitInstallState.Preparing, is SplitInstallState.Writing -> {
            val name = (s as? SplitInstallState.Writing)?.fileName ?: (s as SplitInstallState.Preparing).fileName
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.split_install_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.split_install_preparing, name))
                        Spacer(Modifier.height(12.dp))
                        if (s is SplitInstallState.Writing) {
                            LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth().testTag("split_install_progress"))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(
                                    R.string.split_install_progress,
                                    s.apkCount,
                                    FileFormatters.formatSize(s.bytesWritten),
                                    FileFormatters.formatSize(s.totalBytes),
                                )
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { SplitApkInstaller.cancel(context) }) { Text(stringResource(R.string.cancel_btn)) }
                },
            )
        }
        is SplitInstallState.WaitingForUser -> Unit
        is SplitInstallState.Success -> AlertDialog(
            onDismissRequest = { SplitApkInstaller.dismiss() },
            title = { Text(stringResource(R.string.split_install_success_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.split_install_success, s.fileName))
                    when (s.obbNote) {
                        ObbNote.COPIED -> Text(stringResource(R.string.split_install_obb_copied))
                        ObbNote.SKIPPED -> Text(stringResource(R.string.split_install_obb_skipped))
                        ObbNote.NONE -> Unit
                    }
                }
            },
            confirmButton = { TextButton(onClick = { SplitApkInstaller.dismiss() }) { Text(stringResource(R.string.net_ok)) } },
        )
        is SplitInstallState.Failure -> {
            if (s.reason == FailureReason.CANCELLED || s.reason == FailureReason.ABORTED) {
                LaunchedEffect(s) { SplitApkInstaller.dismiss() }
                return
            }
            val reasonText = stringResource(
                when (s.reason) {
                    FailureReason.NOT_AN_ARCHIVE -> R.string.split_err_not_archive
                    FailureReason.NO_APKS_FOUND -> R.string.split_err_no_apks
                    FailureReason.NO_COMPATIBLE_ABI -> R.string.split_err_abi
                    FailureReason.INCOMPATIBLE -> R.string.split_err_incompatible
                    FailureReason.STORAGE -> R.string.split_err_storage
                    FailureReason.CONFLICT -> R.string.split_err_conflict
                    FailureReason.BLOCKED -> R.string.split_err_blocked
                    else -> R.string.split_err_generic
                }
            )
            AlertDialog(
                onDismissRequest = { SplitApkInstaller.dismiss() },
                title = { Text(stringResource(R.string.split_install_failed_title)) },
                text = {
                    Column {
                        Text(reasonText)
                        s.detail?.takeIf { it.isNotBlank() }?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(it.take(300))
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { SplitApkInstaller.dismiss() }) { Text(stringResource(R.string.net_ok)) } },
            )
        }
    }
}
