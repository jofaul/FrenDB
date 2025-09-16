package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign

@Composable
fun AddWindow() {
    Box(
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Add", textAlign = TextAlign.Center
        )
    }
}