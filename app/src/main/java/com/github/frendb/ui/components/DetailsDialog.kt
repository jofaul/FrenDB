package com.github.frendb.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.viewmodel.MainViewModel
import kotlin.uuid.Uuid

@Composable
fun DetailsDialog(
    entityId: Uuid,
    onClickBack: () -> Unit,
    onEntityClick: ((com.github.frendb.model.Entity) -> Unit)? = null,
    onEditClick: ((com.github.frendb.model.Entity) -> Unit)? = null,
    onDeleteClick: ((com.github.frendb.model.Entity) -> Unit)? = null,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val mapState by viewModel.mapScreenUiState.collectAsState()

    // Always shows the current DB state, not a navigation snapshot.
    val currentEntity = mapState.entities.find { it.id == entityId }

    // The entity may have been deleted elsewhere; close instead of showing a ghost.
    LaunchedEffect(mapState.isLoaded, mapState.entities, entityId) {
        if (mapState.isLoaded && currentEntity == null) onClickBack()
    }

    if (currentEntity == null) {
        // Nothing to display while popping (or before data loads).
        if (!mapState.isLoaded) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        navigationIcon = {
                            IconButton(onClick = onClickBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                )
                            }
                        },
                    )
                },
            ) { padding -> Spacer(Modifier.padding(padding)) }
        }
        return
    }

    val allEntities = mapState.entities
    val entityConnections = mapState.connections.filter {
        it.entityA == currentEntity.id || it.entityB == currentEntity.id
    }

    // For context entities (schools, parties, places...): the pairs of
    // entities connected through this entity.
    val throughConnections = mapState.connections.filter {
        it.connectingEntity == currentEntity.id
    }

    data class RelationRow(
        val otherEntity: com.github.frendb.model.Entity,
        val viaEntity: com.github.frendb.model.Entity?,
        val details: String?,
        val startDate: java.time.LocalDate?,
        val endDate: java.time.LocalDate?,
    )

    data class ThroughRow(
        val firstEntity: com.github.frendb.model.Entity,
        val secondEntity: com.github.frendb.model.Entity,
        val details: String?,
        val startDate: java.time.LocalDate?,
        val endDate: java.time.LocalDate?,
    )

    val relations: List<RelationRow> = entityConnections.mapNotNull { conn ->
        val otherId = if (conn.entityA == currentEntity.id) conn.entityB else conn.entityA
        val other = allEntities.find { it.id == otherId } ?: return@mapNotNull null
        val via = allEntities.find { it.id == conn.connectingEntity }
        RelationRow(other, via, conn.details, conn.startDate, conn.endDate)
    }

    val throughRelations: List<ThroughRow> = throughConnections.mapNotNull { conn ->
        val first = allEntities.find { it.id == conn.entityA } ?: return@mapNotNull null
        val second = allEntities.find { it.id == conn.entityB } ?: return@mapNotNull null
        ThroughRow(first, second, conn.details, conn.startDate, conn.endDate)
    }

    // Group by the connecting ("via") entity — each via entity is a section header,
    // with all entities connected through it listed underneath.
    val grouped = remember(relations, allEntities) {
        relations.groupBy { it.viaEntity }
            .toList()
            .sortedBy { (via, _) -> via?.type ?: "Other" }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarScrollBehavior,
                title = { Text(text = stringResource(R.string.title_details, currentEntity.name)) },
                navigationIcon = {
                    IconButton(onClick = onClickBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    if (onEditClick != null) {
                        IconButton(onClick = { onEditClick(currentEntity) }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.action_edit),
                            )
                        }
                    }
                    if (onDeleteClick != null) {
                        IconButton(onClick = { onDeleteClick(currentEntity) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                            )
                        }
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = modifier
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EntityTypeBadge(type = currentEntity.type)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = currentEntity.name,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            Text(
                text = stringResource(R.string.details_type, currentEntity.type),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = currentEntity.details ?: stringResource(R.string.details_no_details),
                style = MaterialTheme.typography.bodyLarge,
                color = if (currentEntity.details == null) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
            )

            HorizontalDivider()

            Text(
                text = stringResource(R.string.section_connections),
                style = MaterialTheme.typography.titleMedium,
            )

            if (grouped.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_connections),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                grouped.forEach { (viaEntity, rows) ->
                    // Via entity header: name + type, opens the via entity's details
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = viaEntity != null && onEntityClick != null,
                            ) {
                                viaEntity?.let { onEntityClick?.invoke(it) }
                            }
                            .padding(top = 12.dp, bottom = 4.dp),
                    ) {
                        Text(
                            text = viaEntity?.name ?: stringResource(R.string.via_unknown),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = viaEntity?.type ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    rows.sortedBy { it.otherEntity.name }.forEach { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEntityClick?.invoke(row.otherEntity) }
                                .padding(vertical = 4.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = "→",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = row.otherEntity.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = row.otherEntity.type,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                viaEntity?.let {
                                    Text(
                                        text = stringResource(R.string.via, it.name),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                row.details?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                ConnectionDatesText(startDate = row.startDate, endDate = row.endDate)?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }

            // For context entities: the pairs connected through this entity
            if (throughRelations.isNotEmpty()) {
                HorizontalDivider()

                Text(
                    text = stringResource(R.string.section_connected_through),
                    style = MaterialTheme.typography.titleMedium,
                )

                throughRelations.sortedBy { it.firstEntity.name }.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = row.firstEntity.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.clickable(
                                        enabled = onEntityClick != null,
                                    ) { onEntityClick?.invoke(row.firstEntity) },
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "↔",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = row.secondEntity.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.clickable(
                                        enabled = onEntityClick != null,
                                    ) { onEntityClick?.invoke(row.secondEntity) },
                                )
                            }
                            row.details?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            ConnectionDatesText(startDate = row.startDate, endDate = row.endDate)?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
