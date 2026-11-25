package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.frendb.ConnectionUpdate
import com.github.frendb.R
import com.github.frendb.RelationDraft
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.uuid.Uuid

private const val EDIT_NONE = "none"
private const val MILLIS_PER_DAY = 86_400_000L

/** Tracks which relation is being edited: [EDIT_NONE] = not editing, "new:$index" = editing a new draft, "existing:$connId" = editing an existing connection. */

@Composable
fun EntityFormContent(
    initialName: String,
    initialType: String?,
    initialDetails: String,
    existingRelations: List<Connection>,
    selfEntityId: Uuid?,
    allEntities: List<Entity>,
    entityTypes: List<EntityType>,
    onSave: (
        name: String,
        type: String,
        details: String?,
        relationsToAdd: List<RelationDraft>,
        connectionsToUpdate: List<ConnectionUpdate>,
        connectionsToRemove: List<Connection>,
    ) -> Unit,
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
    // connection id -> updated draft fields, applied in place on save
    val editedRelations = remember { mutableStateMapOf<Uuid, RelationDraft>() }

    // Relation sub-form state. editingKey tracks what's being edited.
    var showRelationForm by remember { mutableStateOf(false) }
    var editingKey by remember { mutableStateOf(EDIT_NONE) }
    var relOtherEntity by remember { mutableStateOf<Entity?>(null) }
    var relViaEntity by remember { mutableStateOf<Entity?>(null) }
    var relDetails by remember { mutableStateOf("") }
    var relStartDate by remember { mutableStateOf<LocalDate?>(null) }
    var relEndDate by remember { mutableStateOf<LocalDate?>(null) }
    var relDatesError by remember { mutableStateOf(false) }
    var relDuplicateError by remember { mutableStateOf(false) }
    var relOtherError by remember { mutableStateOf(false) }
    var relViaError by remember { mutableStateOf(false) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }

    val hasUnsavedChanges = name != initialName ||
        selectedType != initialType ||
        details != initialDetails ||
        newRelations.isNotEmpty() ||
        removedConnections.isNotEmpty() ||
        editedRelations.isNotEmpty()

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
        relStartDate = null
        relEndDate = null
        relOtherError = false
        relViaError = false
        relDatesError = false
        relDuplicateError = false
        showRelationForm = true
    }

    fun openEditNewRelation(index: Int) {
        val draft = newRelations[index]
        editingKey = "new:$index"
        relOtherEntity = allEntities.find { it.id == draft.otherEntityId }
        relViaEntity = allEntities.find { it.id == draft.connectingEntityId }
        relDetails = draft.details ?: ""
        relStartDate = draft.startDate
        relEndDate = draft.endDate
        relOtherError = false
        relViaError = false
        relDatesError = false
        relDuplicateError = false
        showRelationForm = true
    }

    fun openEditExistingRelation(conn: Connection) {
        val edited = editedRelations[conn.id]
        editingKey = "existing:${conn.id}"
        val otherId = if (conn.entityA == selfEntityId) conn.entityB else conn.entityA
        relOtherEntity = allEntities.find { it.id == edited?.otherEntityId ?: otherId }
        relViaEntity = allEntities.find { it.id == edited?.connectingEntityId ?: conn.connectingEntity }
        relDetails = edited?.details ?: conn.details ?: ""
        relStartDate = edited?.startDate ?: conn.startDate
        relEndDate = edited?.endDate ?: conn.endDate
        relOtherError = false
        relViaError = false
        relDatesError = false
        relDuplicateError = false
        showRelationForm = true
    }

    fun closeRelationForm() {
        showRelationForm = false
        editingKey = EDIT_NONE
        relOtherEntity = null
        relViaEntity = null
        relDetails = ""
        relStartDate = null
        relEndDate = null
    }

    /** Validates and stores the open relation sub-form; returns false if it has errors. */
    fun saveRelationForm(): Boolean {
        val validOther = relOtherEntity != null
        val validVia = relViaEntity != null
        relOtherError = !validOther
        relViaError = !validVia
        if (!validOther || !validVia) {
            relDuplicateError = false
            relDatesError = false
            return false
        }
        val datesValid = relStartDate == null || relEndDate == null || !relEndDate!!.isBefore(relStartDate)
        relDatesError = !datesValid
        if (!datesValid) {
            relDuplicateError = false
            return false
        }

        val otherId = relOtherEntity!!.id
        val viaId = relViaEntity!!.id
        val editingConnId = editingKey.takeIf { it.startsWith("existing:") }
            ?.removePrefix("existing:")?.let { Uuid.parse(it) }

        // The final state of each still-present relation after applied edits,
        // reduced to (other endpoint, via context) for duplicate detection.
        val finalExisting = existingRelations
            .filter { it.id != editingConnId && it !in removedConnections }
            .map { conn ->
                val edited = editedRelations[conn.id]
                if (edited != null) {
                    edited.otherEntityId to edited.connectingEntityId
                } else {
                    val otherIdFromConn = if (conn.entityA == selfEntityId) conn.entityB else conn.entityA
                    otherIdFromConn to conn.connectingEntity
                }
            }
        val duplicateInExisting = finalExisting.any { (other, via) -> other == otherId && via == viaId }
        val duplicateInNew = newRelations.withIndex().any { (index, d) ->
            editingKey != "new:$index" && d.otherEntityId == otherId && d.connectingEntityId == viaId
        }

        if (duplicateInExisting || duplicateInNew) {
            relDuplicateError = true
            return false
        }

        val draft = RelationDraft(
            otherEntityId = otherId,
            connectingEntityId = viaId,
            details = relDetails.trim().ifBlank { null },
            startDate = relStartDate,
            endDate = relEndDate,
        )

        when {
            editingKey.startsWith("new:") -> {
                val index = editingKey.removePrefix("new:").toInt()
                newRelations = newRelations.toMutableList().also { it[index] = draft }
            }
            editingKey.startsWith("existing:") -> {
                val connId = editingKey.removePrefix("existing:").let { Uuid.parse(it) }
                editedRelations[connId] = draft
            }
            else -> {
                newRelations = newRelations + draft
            }
        }
        closeRelationForm()
        return true
    }

    fun submit() {
        // A half-filled relation form counts as part of the edit: keep it
        // (or show its errors) instead of silently dropping it.
        if (showRelationForm && (relOtherEntity != null || relViaEntity != null)) {
            if (!saveRelationForm()) return
        } else if (showRelationForm) {
            closeRelationForm()
        }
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
                editedRelations.map { (connId, draft) ->
                    ConnectionUpdate(existingRelations.first { it.id == connId }, draft)
                },
                removedConnections,
            )
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // --- About ---
            FormSection(title = stringResource(R.string.section_about)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = false },
                    label = { Text(stringResource(R.string.label_name)) },
                    isError = nameError,
                    supportingText = if (nameError) { { Text(stringResource(R.string.error_name_required)) } } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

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
                        leadingIcon = selectedType?.let { type -> { EntityTypeBadge(type = type, size = 28.dp) } },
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
                                leadingIcon = { EntityTypeBadge(type = entityType.name, size = 28.dp) },
                                onClick = {
                                    selectedType = entityType.name
                                    typeError = false
                                    typeExpanded = false
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    label = { Text(stringResource(R.string.label_details)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // --- Relations ---
            val visibleExisting = existingRelations.filter { it !in removedConnections }
            FormSection(title = stringResource(R.string.section_relations)) {
                visibleExisting.forEach { conn ->
                    val effective = editedRelations[conn.id]
                    val otherId = effective?.otherEntityId
                        ?: if (conn.entityA == selfEntityId) conn.entityB else conn.entityA
                    RelationListItem(
                        other = allEntities.find { it.id == otherId },
                        via = allEntities.find { it.id == (effective?.connectingEntityId ?: conn.connectingEntity) },
                        details = effective?.details ?: conn.details,
                        startDate = effective?.startDate ?: conn.startDate,
                        endDate = effective?.endDate ?: conn.endDate,
                        isEditing = editingKey == "existing:${conn.id}",
                        onEdit = { openEditExistingRelation(conn) },
                        onRemove = {
                            if (editingKey == "existing:${conn.id}") closeRelationForm()
                            editedRelations.remove(conn.id)
                            removedConnections = removedConnections + conn
                        },
                    )
                }

                newRelations.forEachIndexed { index, draft ->
                    RelationListItem(
                        other = allEntities.find { it.id == draft.otherEntityId },
                        via = allEntities.find { it.id == draft.connectingEntityId },
                        details = draft.details,
                        startDate = draft.startDate,
                        endDate = draft.endDate,
                        isEditing = editingKey == "new:$index",
                        onEdit = { openEditNewRelation(index) },
                        onRemove = {
                            // Indices shift on removal, so an open editor on a draft is closed.
                            if (editingKey.startsWith("new:")) closeRelationForm()
                            newRelations = newRelations.toMutableList().also { it.removeAt(index) }
                        },
                    )
                }

                if (visibleExisting.isEmpty() && newRelations.isEmpty() && !showRelationForm) {
                    Text(
                        text = stringResource(R.string.no_relations),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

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
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (editingKey == EDIT_NONE) R.string.relation_new else R.string.relation_edit
                                ),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            EntityPickerField(
                                label = stringResource(R.string.label_related_entity),
                                selected = relOtherEntity,
                                options = pickableEntities.filter { it.id != relViaEntity?.id },
                                onSelect = {
                                    relOtherEntity = it
                                    relOtherError = false
                                    relDuplicateError = false
                                },
                                errorText = if (relOtherError) stringResource(R.string.error_select_entity) else null,
                            )
                            EntityPickerField(
                                label = stringResource(R.string.label_connecting_entity),
                                selected = relViaEntity,
                                options = pickableEntities.filter { it.id != relOtherEntity?.id },
                                onSelect = {
                                    relViaEntity = it
                                    relViaError = false
                                    relDuplicateError = false
                                },
                                errorText = if (relViaError) stringResource(R.string.error_select_connection) else null,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DateField(
                                    label = stringResource(R.string.label_start_date),
                                    date = relStartDate,
                                    onClick = { showStartPicker = true },
                                    modifier = Modifier.weight(1f),
                                )
                                DateField(
                                    label = stringResource(R.string.label_end_date),
                                    date = relEndDate,
                                    onClick = { showEndPicker = true },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (relDatesError) ErrorText(stringResource(R.string.error_end_before_start))
                            if (relDuplicateError) ErrorText(stringResource(R.string.error_duplicate_relation))
                            OutlinedTextField(
                                value = relDetails,
                                onValueChange = { relDetails = it },
                                label = { Text(stringResource(R.string.label_connection_details)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                TextButton(onClick = { closeRelationForm() }) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                                FilledTonalButton(onClick = { saveRelationForm() }) {
                                    Text(
                                        stringResource(
                                            if (editingKey == EDIT_NONE) R.string.action_add else R.string.action_update
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Save stays reachable at the bottom, however long the form gets.
        Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { submit() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Default.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_save))
            }
        }
    }

    if (showStartPicker) {
        RelationDatePicker(
            initialDate = relStartDate,
            onDismiss = { showStartPicker = false },
            onConfirm = { picked ->
                relStartDate = picked
                relDatesError = false
                showStartPicker = false
            },
            onClear = {
                relStartDate = null
                showStartPicker = false
            },
        )
    }
    if (showEndPicker) {
        RelationDatePicker(
            initialDate = relEndDate,
            onDismiss = { showEndPicker = false },
            onConfirm = { picked ->
                relEndDate = picked
                relDatesError = false
                showEndPicker = false
            },
            onClear = {
                relEndDate = null
                showEndPicker = false
            },
        )
    }
}

/** Titled group of form fields on a soft card. */
@Composable
private fun FormSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { content() }
        }
    }
}

@Composable
private fun RelationListItem(
    other: Entity?,
    via: Entity?,
    details: String?,
    startDate: LocalDate?,
    endDate: LocalDate?,
    isEditing: Boolean,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isEditing) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EntityTypeBadge(type = other?.type ?: "", size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = other?.name ?: "?", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = stringResource(R.string.via, via?.name ?: "?"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                details?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ConnectionDatesText(startDate = startDate, endDate = endDate)?.let {
                    Text(text = it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.action_edit))
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_delete))
            }
        }
    }
}

@Composable
private fun DateField(label: String, date: LocalDate?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = date?.format(dateFormatter()) ?: "",
        onValueChange = {},
        readOnly = true,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            IconButton(onClick = onClick) {
                Icon(Icons.Default.CalendarMonth, contentDescription = label)
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun ErrorText(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun RelationDatePicker(
    initialDate: LocalDate?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate?) -> Unit,
    onClear: () -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDate?.let { it.toEpochDay() * MILLIS_PER_DAY }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onConfirm(pickerState.selectedDateMillis?.let(::pickerMillisToLocalDate))
            }) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.action_clear))
            }
        },
    ) {
        DatePicker(state = pickerState)
    }
}

private fun pickerMillisToLocalDate(millis: Long): LocalDate =
    LocalDate.ofEpochDay(millis.floorDiv(MILLIS_PER_DAY))

/** Formats a connection's date range for display, or null when no dates are set. */
@Composable
fun ConnectionDatesText(startDate: LocalDate?, endDate: LocalDate?): String? {
    if (startDate == null && endDate == null) return null
    val formatter = remember { dateFormatter() }
    return when {
        startDate != null && endDate != null ->
            stringResource(R.string.date_range, startDate.format(formatter), endDate.format(formatter))
        startDate != null -> stringResource(R.string.date_known_since, startDate.format(formatter))
        else -> stringResource(R.string.date_known_until, endDate!!.format(formatter))
    }
}

private fun dateFormatter(): DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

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

/**
 * Text field that lets the user type to filter [options] and pick one entity.
 * Shows the selected entity's name when not editing.
 */
@Composable
private fun EntityPickerField(
    label: String,
    selected: Entity?,
    options: List<Entity>,
    onSelect: (Entity) -> Unit,
    errorText: String?,
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember(selected) { mutableStateOf(selected?.name ?: "") }
    val filtered = remember(options, query, selected) {
        val q = query.trim()
        val showAll = q.isEmpty() || q == selected?.name
        options
            .filter { showAll || it.name.contains(q, ignoreCase = true) || it.type.contains(q, ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                expanded = true
            },
            singleLine = true,
            label = { Text(label) },
            isError = errorText != null,
            supportingText = errorText?.let { { Text(it) } },
            leadingIcon = selected?.let { e -> { EntityTypeBadge(type = e.type, size = 28.dp) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
                // Typed text that matches nothing is not a selection.
                query = selected?.name ?: ""
            },
        ) {
            if (filtered.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.list_no_results)) },
                    onClick = {},
                    enabled = false,
                )
            }
            filtered.forEach { e ->
                DropdownMenuItem(
                    text = { Text(e.name) },
                    leadingIcon = { EntityTypeBadge(type = e.type, size = 28.dp) },
                    trailingIcon = {
                        Text(e.type, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    onClick = {
                        onSelect(e)
                        query = e.name
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * Lets the screen on top of the back stack intercept back navigation (system
 * back, predictive back) while it has unsaved changes. NavApp consults it
 * before popping.
 */
fun interface BackGuardRegistry {
    /** Installs [guard] for the calling screen, or removes it with null. */
    fun setGuard(guard: (() -> Unit)?)
}

/** Registers [onBack] as this screen's back guard while [enabled]. */
@Composable
fun UnsavedChangesBackHandler(registry: BackGuardRegistry?, enabled: Boolean, onBack: () -> Unit) {
    val currentOnBack by rememberUpdatedState(onBack)
    DisposableEffect(registry, enabled) {
        registry?.setGuard(if (enabled) ({ currentOnBack() }) else null)
        onDispose { registry?.setGuard(null) }
    }
}
