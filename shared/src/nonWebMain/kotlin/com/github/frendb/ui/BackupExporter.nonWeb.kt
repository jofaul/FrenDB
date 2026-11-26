package com.github.frendb.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import io.github.vinceglb.filekit.dialogs.FileKitDialogSettings
import io.github.vinceglb.filekit.dialogs.compose.rememberFileSaverLauncher
import io.github.vinceglb.filekit.writeString
import kotlinx.coroutines.launch

@Composable
actual fun rememberBackupExporter(onResult: (Boolean) -> Unit): (fileName: String, text: String) -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnResult by rememberUpdatedState(onResult)
    var pendingText by remember { mutableStateOf<String?>(null) }
    val saver = rememberFileSaverLauncher(
        dialogSettings = FileKitDialogSettings.createDefault(),
        onError = {
            pendingText = null
            currentOnResult(false)
        },
    ) { file ->
        val text = pendingText
        pendingText = null
        if (file == null || text == null) return@rememberFileSaverLauncher
        scope.launch {
            currentOnResult(runCatching { file.writeString(text) }.isSuccess)
        }
    }
    return remember(saver) {
        { fileName, text ->
            pendingText = text
            saver.launch(
                suggestedName = fileName.substringBeforeLast('.'),
                defaultExtension = fileName.substringAfterLast('.', "json"),
            )
        }
    }
}
