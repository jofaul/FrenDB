package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.viewmodel.EntityViewModel
import com.github.frendb.viewmodel.EntityViewModel.Companion.ENTITY_ID_KEY
import kotlin.uuid.Uuid

@Composable
fun EntityDetails(
    id: Uuid,
    modifier: Modifier = Modifier,
    viewModel: EntityViewModel = viewModel(
        factory = LocalAppContainer.current.entityViewModelFactory,
        extras = CreationExtras {
            set(ENTITY_ID_KEY, id)
        },
    ),
) {
    val state = viewModel.state.collectAsState().value

    Box(
        contentAlignment = Alignment.Center
    ) {
        Text("Details " + ((state as? EntityViewModel.State.Content)?.entity?.name ?: "null"))
    }
}