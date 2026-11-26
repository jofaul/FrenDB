package com.github.frendb.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.download
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

@Composable
actual fun rememberBackupExporter(onResult: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)
    return remember {
        { fileName, text ->
            scope.launch {
                currentOnResult(runCatching { FileKit.download(text.encodeToByteArray(), fileName) }.isSuccess)
            }
        }
    }
}

private fun jsLocalizedDate(year: Int, month: Int, day: Int): String =
    js("new Date(Date.UTC(year, month - 1, day)).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC' })")

actual fun formatLocalizedDate(date: LocalDate): String =
    jsLocalizedDate(date.year, date.month.ordinal + 1, date.day)

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null
