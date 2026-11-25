package com.github.frendb.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import com.github.frendb.resources.*

/** The two top-level destinations reachable from the bottom bar. */
enum class MainTab { Map, List }

/** Bottom navigation shared by the map and the list, so both look identical. */
@Composable
fun AppNavigationBar(
    selected: MainTab,
    onMapClick: () -> Unit,
    onListClick: () -> Unit,
) {
    NavigationBar {
        NavigationBarItem(
            selected = selected == MainTab.Map,
            onClick = { if (selected != MainTab.Map) onMapClick() },
            icon = {
                Icon(
                    imageVector = if (selected == MainTab.Map) Icons.Filled.Map else Icons.Outlined.Map,
                    contentDescription = null,
                )
            },
            label = { Text(stringResource(Res.string.action_map)) },
        )
        NavigationBarItem(
            selected = selected == MainTab.List,
            onClick = { if (selected != MainTab.List) onListClick() },
            icon = {
                Icon(
                    imageVector = if (selected == MainTab.List) {
                        Icons.AutoMirrored.Filled.ViewList
                    } else {
                        Icons.AutoMirrored.Outlined.ViewList
                    },
                    contentDescription = null,
                )
            },
            label = { Text(stringResource(Res.string.action_list)) },
        )
    }
}
