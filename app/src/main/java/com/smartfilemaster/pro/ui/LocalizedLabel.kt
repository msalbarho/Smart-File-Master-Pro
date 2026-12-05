package com.smartfilemaster.pro.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.smartfilemaster.pro.R

@Composable
internal fun bilingualLabel(arabic: String, english: String): String =
    if (LocalConfiguration.current.locales[0].language == "en") english else arabic

@Composable
internal fun localizedItemCount(count: Int): String =
    if (count == 0) {
        stringResource(R.string.folder_empty_count)
    } else {
        pluralStringResource(R.plurals.folder_item_count, count, count)
    }
