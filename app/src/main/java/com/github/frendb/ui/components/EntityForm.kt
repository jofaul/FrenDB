package com.github.frendb.ui.components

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.frendb.R
import com.github.frendb.RelationDraft
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlin.uuid.Uuid

/** Tracks which relation is being edited: null = not editing, "new:$index" = editing a new draft, "existing:$connId" = editing an existing connection. */
private const val EDIT_NONE = "none"

@Composable
fun EntityFormContent(
    initialName: String,
    initialType: String?,
    initialDetails: String,
    existingRelations: List<Connection>,
    selfEntityId: Uuid?,
    allEntities: List<Entity>,
    entityTypes: List<EntityType>,
    onSave: (name: String, type: String, details: String?, relationsToAdd: List<RelationDraft>, connectionsToRemove: List<Connection>) -> Unit,
    onBack: () -> Unit,
    dirtyState: MutableState<Boolean>? = null,
    modifier: Modifier = Modifier,
) {
    var name by remember { mutableStateOf(initialName) }
    var details by remember { mutableStateOf(initialDetails) }
    var selectedType by remember { mutableStateOf(initialType) }
    var typeExpanded by remember { mutableStateOf(false) }
    var nameError by remember { mutableStateOf(false) }
    var typeError by remember { mutableStateOf(false) }

    var removedConnections by remember { mutableStateOf<List<Connection>>(emptyList()) }
    var newRelations by remember { mutableStateOf<List<RelationDraft>>(emptyList()) }

    // Relation sub-form state. editingKey tracks what's being edited.
    var showRelationForm by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf(EDIT_NONE) }
    var relOtherExpanded by remember { mutableStateOf(false) }
    var relViaExpanded by remember { mutableStateOf(false) }
    var relOtherEntity by remember { mutableStateOf<Entity?>(null) }
    var relViaEntity by remember { mutableStateOf<Entity?>(null) }
    var relDetails by remember { mutableStateOf("") }
    var relOtherError by remember { mutableStateOf(false) }
    var relViaError by remember { mutableStateOf(false) }

    val hasUnsavedChanges = name != initialName ||
        selectedType != initialType ||
        details != initialDetails ||
        newRelations.isNotEmpty() ||
        removedConnections.isNotEmpty()

    LaunchedEffect(hasUnsavedChanges) {
        dirtyState?.value = hasUnsavedChanges
    }

    val pickableEntities = if (selfEntityId != null) {
        allEntities.filter { it.id != selfEntityId }
    } else {
        allEntities
    }

    fun openAddRelationForm() {
        editingKey = EDIT_NONE
        relOtherEntity = null
        relViaEntity = null
        relDetails = ""
        relOtherError = false
        relViaError = false
        showRelationForm = true
    }

    fun openEditNewRelation(index: Int) {
        val draft = newRelations[index]
        editingKey = "new:$index"
        relOtherEntity = allEntities.find { it.id == draft.otherEntityId }
        relViaEntity = allEntities.find { it.id == draft.connectingEntityId }
        relDetails = draft.details ?: ""
        relOtherError = false
        relViaError = false
        showRelationForm = true
    }

    fun openEditExistingRelation(conn: Connection) {
        editingKey = "existing:${conn.id}"
        val otherId = if (conn.entityA == selfEntityId) conn.entityB else conn.entityA
        relOtherEntity = allEntities.find { it.id == otherId }
        relViaEntity = allEntities.find { it.id == conn.connectingEntity }
        relDetails = conn.details ?: ""
        relOtherError = false
        relViaError = false
        showRelationForm = true
    }

    fun closeRelationForm() {
        showRelationForm = false
        editingKey = EDIT_NONE
        relOtherEntity = null
        relViaEntity = null
        relDetails = ""
    }

    fun saveRelationForm() {
        val validOther = relOtherEntity != null
        val validVia = relViaEntity != null
        relOtherError = !validOther
        relViaError = !validVia
        if (!validOther || !validVia) return

        val draft = RelationDraft(
            otherEntityId = relOtherEntity!!.id,
            connectingEntityId = relViaEntity!!.id,
            details = relDetails.trim().ifBlank { null },
        )

        when {
            editingKey.startsWith("new:") -> {
                val index = editingKey.removePrefix("new:").toInt()
                newRelations = newRelations.toMutableList().also { it[index] = draft }
            }
            editingKey.startsWith("existing:") -> {
                val connId = editingKey.removePrefix("existing:").let { Uuid.parse(it) }
                val conn = existingRelations.find { it.id == connId }
                if (conn != null && conn !in removedConnections) {
                    removedConnections = removedConnections + conn
                }
                newRelations = newRelations + draft
            }
            else -> {
                newRelations = newRelations + draft
            }
        }
        closeRelationForm()
    }

    Column(
        modifier = modifier
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Name
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; nameError = false },
            label = { Text(stringResource(R.string.label_name)) },
            isError = nameError,
            supportingText = if (nameError) { { Text(stringResource(R.string.error_name_required)) } } else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        // Type dropdown
        ExposedDropdownMenuBox(
            expanded = typeExpanded,
            onExpandedChange = { typeExpanded = it },
        ) {
            OutlinedTextField(
                value = selectedType ?: "",
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.label_type)) },
                isError = typeError,
                supportingText = if (typeError) { { Text(stringResource(R.string.error_type_required)) } } else null,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(
                expanded = typeExpanded,
                onDismissRequest = { typeExpanded = false },
            ) {
                entityTypes.forEach { entityType ->
                    DropdownMenuItem(
                        text = { Text(entityType.name) },
                        onClick = {
                            selectedType = entityType.name
                            typeError = false
                            typeExpanded = false
                        },
                    )
                }
            }
        }

        // Details
        OutlinedTextField(
            value = details,
            onValueChange = { details = it },
            label = { Text(stringResource(R.string.label_details)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider()

        // Relations section
        Text(
            text = stringResource(R.string.section_relations),
            style = MaterialTheme.typography.titleMedium,
        )

        // Existing relations (edit mode) with edit + remove buttons
        val visibleExisting = existingRelations.filter { it !in removedConnections }
        visibleExisting.forEach { conn ->
            val otherId = if (conn.entityA == selfEntityId) conn.entityB else conn.entityA
            val other = allEntities.find { it.id == otherId }
            val via = allEntities.find { it.id == conn.connectingEntity }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = other?.name ?: "?", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.via, via?.name ?: "?"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    conn.details?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { openEditExistingRelation(conn) }) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                }
                IconButton(onClick = { removedConnections = removedConnections + conn }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_delete))
                }
            }
        }

        // New relation drafts with edit + remove buttons
        newRelations.forEachIndexed { index, draft ->
            val other = allEntities.find { it.id == draft.otherEntityId }
            val via = allEntities.find { it.id == draft.connectingEntityId }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = other?.name ?: "?", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = stringResource(R.string.via, via?.name ?: "?"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    draft.details?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { openEditNewRelation(index) }) {
                    Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
                }
                IconButton(onClick = { newRelations = newRelations.toMutableList().also { it.removeAt(index) } }) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_delete))
                }
            }
        }

        if (visibleExisting.isEmpty() && newRelations.isEmpty()) {
            Text(
                text = stringResource(R.string.no_relations),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Add relation button / sub-form
        if (!showRelationForm) {
            OutlinedButton(
                onClick = { openAddRelationForm() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_add_relation))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Related entity dropdown
                ExposedDropdownMenuBox(
                    expanded = relOtherExpanded,
                    onExpandedChange = { relOtherExpanded = it },
                ) {
                    OutlinedTextField(
                        value = relOtherEntity?.name ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.label_related_entity)) },
                        isError = relOtherError,
                        supportingText = if (relOtherError) { { Text(stringResource(R.string.error_select_entity)) } } else null,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = relOtherExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = relOtherExpanded,
                        onDismissRequest = { relOtherExpanded = false },
                    ) {
                        pickableEntities.forEach { e ->
                            DropdownMenuItem(
                                text = { Text("${e.name} (${e.type})") },
                                onClick = {
                                    relOtherEntity = e
                                    relOtherError = false
                                    relOtherExpanded = false
                                },
                            )
                        }
                    }
                }

                // Connecting entity dropdown
                ExposedDropdownMenuBox(
                    expanded = relViaExpanded,
                    onExpandedChange = { relViaExpanded = it },
                ) {
                    OutlinedTextField(
                        value = relViaEntity?.name ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.label_connecting_entity)) },
                        isError = relViaError,
                        supportingText = if (relViaError) { { Text(stringResource(R.string.error_select_connection)) } } else null,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = relViaExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = relViaExpanded,
                        onDismissRequest = { relViaExpanded = false },
                    ) {
                        allEntities.forEach { e ->
                            DropdownMenuItem(
                                text = { Text("${e.name} (${e.type})") },
                                onClick = {
                                    relViaEntity = e
                                    relViaError = false
                                    relViaExpanded = false
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = relDetails,
                    onValueChange = { relDetails = it },
                    label = { Text(stringResource(R.string.label_connection_details)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { closeRelationForm() }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    Button(onClick = { saveRelationForm() }) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }

        HorizontalDivider()

        // Save button
        Button(
            onClick = {
                val validName = name.isNotBlank()
                val validType = selectedType != null
                nameError = !validName
                typeError = !validType
                if (validName && validType) {
                    onSave(
                        name.trim(),
                        selectedType!!,
                        details.trim().ifBlank { null },
                        newRelations,
                        removedConnections,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_save))
        }
    }
}

@Composable
fun DiscardChangesDialog(
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.discard_changes_title)) },
        text = { Text(stringResource(R.string.discard_changes_message)) },
        confirmButton = {
            TextButton(onClick = onDiscard) {
                Text(stringResource(R.string.action_discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) {
                Text(stringResource(R.string.action_keep_editing))
            }
        },
    )
}
