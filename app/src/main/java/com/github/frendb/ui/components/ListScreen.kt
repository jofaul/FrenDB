package com.github.frendb.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel

@Composable
fun ListScreen(
    onMapClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAddClick: () -> Unit,
    onEntityClick: (Entity) -> Unit,
    onEditClick: (Entity) -> Unit,
    onDeleteClick: (Entity) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val uiState by viewModel.listScreenUiState.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var typeFilter by rememberSaveable { mutableStateOf<String?>(null) }

    val types = remember(uiState.entities) {
        uiState.entities.map { it.type }.distinct().sortedWith(
            compareBy<String> { it != NodeType.Person.toString() }.thenBy { it }
        )
    }
    // A filter for a type that no longer exists would hide everything.
    val activeTypeFilter = typeFilter?.takeIf { it in types }
    val filtered = remember(uiState.entities, query, activeTypeFilter) {
        val q = query.trim()
        uiState.entities
            .filter { activeTypeFilter == null || it.type == activeTypeFilter }
            .filter {
                q.isEmpty() || it.name.contains(q, ignoreCase = true) ||
                    it.details?.contains(q, ignoreCase = true) == true
            }
            .sortedBy { it.name.lowercase() }
    }

    // A new search starts at the top instead of keeping the old scroll anchor.
    val lazyListState = rememberLazyListState()
    LaunchedEffect(query, activeTypeFilter) { lazyListState.scrollToItem(0) }

    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(scrollBehavior = topAppBarScrollBehavior, title = {
                Text(text = stringResource(R.string.title_entity_list))
            }, actions = {
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Filled.Settings, contentDescription = stringResource(R.string.title_settings)
                    )
                }
            })
        },
        bottomBar = {
            BottomAppBar(floatingActionButton = {
                FloatingActionButton(
                    onClick = onAddClick,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add, contentDescription = stringResource(R.string.action_add)
                    )
                }
            }, actions = {
                IconButton(onClick = onMapClick) {
                    Icon(
                        imageVector = Icons.Filled.Map,
                        contentDescription = stringResource(R.string.action_map),
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(onClick = { }, enabled = false) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = stringResource(R.string.action_list),
                        modifier = Modifier.size(28.dp),
                    )
                }
            })
        },
    ) { paddingValues ->
        Column(
            modifier = modifier
                .padding(paddingValues)
                .fillMaxSize(),
        ) {
            if (uiState.entities.isNotEmpty()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_clear))
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (types.size > 1) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = activeTypeFilter == null,
                            onClick = { typeFilter = null },
                            label = { Text(stringResource(R.string.filter_all)) },
                        )
                        types.forEach { type ->
                            FilterChip(
                                selected = activeTypeFilter == type,
                                onClick = { typeFilter = if (activeTypeFilter == type) null else type },
                                label = { Text(type) },
                            )
                        }
                    }
                }
            }

            when {
                !uiState.isLoaded -> Unit
                uiState.entities.isEmpty() -> EmptyListMessage(
                    title = stringResource(R.string.list_empty_title),
                    hint = stringResource(R.string.map_empty_hint),
                )
                filtered.isEmpty() -> EmptyListMessage(
                    title = stringResource(R.string.list_no_results),
                    hint = null,
                )
                else -> LazyColumn(
                    state = lazyListState,
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection),
                ) {
                    items(items = filtered, key = { it.id }) { entity ->
                        EntityItem(
                            entity = entity,
                            onEntityClick = onEntityClick,
                            onEditClick = onEditClick,
                            onDeleteClick = { onDeleteClick(entity) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        HorizontalDivider(modifier = Modifier.padding(start = 72.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyListMessage(title: String, hint: String?) {
    Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            hint?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Small colored badge with the type's icon, matching the map's look. */
@Composable
fun EntityTypeBadge(type: String, modifier: Modifier = Modifier) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val color = if (type == NodeType.Person.toString()) MaterialTheme.colorScheme.primary
    else entityTypeColor(type, isDark)
    val isPerson = type == NodeType.Person.toString()
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(if (isPerson) CircleShape else RoundedCornerShape(12.dp))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = iconForType(type),
            contentDescription = type,
            tint = contentColorOn(color),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun EntityItem(
    entity: Entity,
    onEntityClick: (entity: Entity) -> Unit,
    onEditClick: (Entity) -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clickable {
                onEntityClick(entity)
            }
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EntityTypeBadge(type = entity.type)
        Spacer(modifier = Modifier.width(16.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = entity.name,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entity.details?.let { "${entity.type} · $it" } ?: entity.type,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = { onEditClick(entity) },
        ) {
            Icon(
                Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit)
            )
        }
        IconButton(
            onClick = { onDeleteClick() },
        ) {
            Icon(
                Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete)
            )
        }
    }
}
