package com.github.frendb.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

actual fun formatLocalizedDate(date: LocalDate): String =
    date.toJavaLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@Composable
actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null
