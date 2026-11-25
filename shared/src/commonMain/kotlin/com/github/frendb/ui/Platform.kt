package com.github.frendb.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/**
 * Returns a function that saves `text` under the suggested `fileName`: a save dialog on
 * Android, iOS and desktop, a download in the browser. [onResult] reports success; it is
 * not called when the user cancels.
 */
@Composable
expect fun rememberBackupExporter(onResult: (Boolean) -> Unit): (fileName: String, text: String) -> Unit

/** [date] in the user's locale, medium length (e.g. "Mar 1, 2021" / "01.03.2021"). */
expect fun formatLocalizedDate(date: LocalDate): String

/** The platform's dynamic (wallpaper based) color scheme, if it has one. */
@Composable
expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?

fun todayIsoDate(): String = Clock.System.todayIn(TimeZone.currentSystemDefault()).toString()
