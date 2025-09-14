package com.github.frendb.ui.data

import com.github.frendb.model.Entity

data class EntityListUiState(
    val entities: List<Entity> = listOf(),
    /** Selected cupcake quantity (1, 6, 12) */
)