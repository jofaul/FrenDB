package com.github.frendb.ui.components

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.github.frendb.App
import com.github.frendb.ui.FrenDBApp

// Kept in this package so the launcher component name stays the same for existing installs.
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as App).container
        setContent { FrenDBApp(container) }
    }
}
