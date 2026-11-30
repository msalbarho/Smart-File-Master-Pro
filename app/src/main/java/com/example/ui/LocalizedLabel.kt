package com.example.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

@Composable
internal fun bilingualLabel(arabic: String, english: String): String =
    if (LocalConfiguration.current.locales[0].language == "en") english else arabic
