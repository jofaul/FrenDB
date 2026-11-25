package com.github.frendb.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.resources.*
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

@Composable
fun DetailsDialog(
    entityId: Uuid,
    onClickBack: () -> Unit,
    onEntityClick: ((Entity) -> Unit)? = null,
    onEditClick: ((Entity) -> Unit)? = null,
    onDeleteClick: ((Entity) -> Unit)? = null,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val scrollState = rememberScrollState()
    val headerScrolledAway by remember {
        derivedStateOf { scrollState.value > HEADER_NAME_SCROLL_PX }
    }
    val mapState by viewModel.mapScreenUiState.collectAsState()

    // Always shows the current DB state, not a navigation snapshot.
    val currentEntity = mapState.entities.find { it.id == entityId }

    // The entity may have been deleted elsewhere; close instead of showing a ghost.
    LaunchedEffect(mapState.isLoaded, mapState.entities, entityId) {
        if (mapState.isLoaded && currentEntity == null) onClickBack()
    }

    val allEntities = mapState.entities
    val byId = remember(allEntities) { allEntities.associateBy { it.id } }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarScrollBehavior,
                title = {
                    // The name sits in the header below; it moves up here once scrolled away.
                    if (headerScrolledAway && currentEntity != null) {
                        Text(currentEntity.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClickBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
                actions = {
                    if (currentEntity != null && onEditClick != null) {
                        IconButton(onClick = { onEditClick(currentEntity) }) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(Res.string.action_edit))
                        }
                    }
                    if (currentEntity != null && onDeleteClick != null) {
                        IconButton(onClick = { onDeleteClick(currentEntity) }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.action_delete))
                        }
                    }
                },
            )
        },
    ) { paddingValues ->
        // Nothing to display while popping (or before data loads).
        if (currentEntity == null) return@Scaffold

        val entityConnections = mapState.connections.filter {
            it.entityA == currentEntity.id || it.entityB == currentEntity.id
        }
        val relations = entityConnections.mapNotNull { conn ->
            val otherId = if (conn.entityA == currentEntity.id) conn.entityB else conn.entityA
            val other = byId[otherId] ?: return@mapNotNull null
            RelationRow(other, byId[conn.connectingEntity], conn.details, conn.startDate, conn.endDate)
        }
        // Grouped by the connecting entity: "where" first, then "who".
        val grouped = relations.groupBy { it.viaEntity }
            .toList()
            .sortedWith(compareBy({ it.first?.type ?: "~" }, { it.first?.name ?: "" }))

        // For context entities (schools, parties, places...): pairs connected through it.
        val throughRelations = mapState.connections
            .filter { it.connectingEntity == currentEntity.id }
            .mapNotNull { conn ->
                val first = byId[conn.entityA] ?: return@mapNotNull null
                val second = byId[conn.entityB] ?: return@mapNotNull null
                ThroughRow(first, second, conn.details, conn.startDate, conn.endDate)
            }
            .sortedBy { it.firstEntity.name.lowercase() }

        val connectedCount = connectedEntityIds(currentEntity.id, mapState.connections).size

        Column(
            modifier = modifier
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DetailsHeader(entity = currentEntity, connectedCount = connectedCount)

            if (grouped.isEmpty() && throughRelations.isEmpty()) {
                Text(
                    text = stringResource(Res.string.no_connections),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                )
            }

            if (grouped.isNotEmpty()) {
                SectionHeader(stringResource(Res.string.section_connections))
                grouped.forEach { (viaEntity, rows) ->
                    ConnectionGroupCard(
                        viaEntity = viaEntity,
                        rows = rows.sortedBy { it.otherEntity.name.lowercase() },
                        onEntityClick = onEntityClick,
                    )
                }
            }

            if (throughRelations.isNotEmpty()) {
                SectionHeader(stringResource(Res.string.section_connected_through))
                DetailsCard {
                    throughRelations.forEachIndexed { index, row ->
                        if (index > 0) HorizontalDivider(modifier = Modifier.padding(start = 16.dp))
                        ThroughRowItem(row = row, onEntityClick = onEntityClick)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Roughly where the header's name leaves the screen. */
private const val HEADER_NAME_SCROLL_PX = 400

private data class RelationRow(
    val otherEntity: Entity,
    val viaEntity: Entity?,
    val details: String?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
)

private data class ThroughRow(
    val firstEntity: Entity,
    val secondEntity: Entity,
    val details: String?,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
)

/** Theme-aware fill color of an entity type, matching the map. */
@Composable
fun typeColor(type: String): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (type == NodeType.Person.toString()) MaterialTheme.colorScheme.primary
    else entityTypeColor(type, isDark)
}

@Composable
private fun DetailsHeader(entity: Entity, connectedCount: Int) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EntityTypeBadge(type = entity.type, size = 80.dp)
        Spacer(Modifier.height(4.dp))
        Text(
            text = entity.name,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        TypePill(type = entity.type)
        Text(
            text = pluralStringResource(Res.plurals.connected_count, connectedCount, connectedCount),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        entity.details?.let { details ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** Small rounded label in the type's color. */
@Composable
fun TypePill(type: String, modifier: Modifier = Modifier) {
    val color = typeColor(type)
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        Text(
            text = type,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
    )
}

@Composable
private fun DetailsCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun ConnectionGroupCard(
    viaEntity: Entity?,
    rows: List<RelationRow>,
    onEntityClick: ((Entity) -> Unit)?,
) {
    DetailsCard {
        // Group header: where these people are connected.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = viaEntity != null && onEntityClick != null) {
                    viaEntity?.let { onEntityClick?.invoke(it) }
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (viaEntity != null) {
                EntityTypeBadge(type = viaEntity.type, size = 28.dp)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = viaEntity?.name ?: stringResource(Res.string.via_unknown),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            viaEntity?.let { TypePill(type = it.type) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        rows.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(start = 68.dp))
            EntityRowItem(
                entity = row.otherEntity,
                details = row.details,
                startDate = row.startDate,
                endDate = row.endDate,
                onClick = onEntityClick?.let { { it(row.otherEntity) } },
            )
        }
    }
}

@Composable
private fun EntityRowItem(
    entity: Entity,
    details: String?,
    startDate: LocalDate?,
    endDate: LocalDate?,
    onClick: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
    ) {
        EntityTypeBadge(type = entity.type, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entity.name, style = MaterialTheme.typography.bodyLarge)
            details?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ConnectionDatesText(startDate = startDate, endDate = endDate)?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ThroughRowItem(row: ThroughRow, onEntityClick: ((Entity) -> Unit)?) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PersonChip(row.firstEntity, onEntityClick, Modifier.weight(1f, fill = false))
            Icon(
                imageVector = Icons.Filled.SyncAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp).size(18.dp),
            )
            PersonChip(row.secondEntity, onEntityClick, Modifier.weight(1f, fill = false))
        }
        row.details?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        ConnectionDatesText(startDate = row.startDate, endDate = row.endDate)?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun PersonChip(entity: Entity, onEntityClick: ((Entity) -> Unit)?, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = modifier,
        onClick = { onEntityClick?.invoke(entity) },
        enabled = onEntityClick != null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        ) {
            EntityTypeBadge(type = entity.type, size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text(entity.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
