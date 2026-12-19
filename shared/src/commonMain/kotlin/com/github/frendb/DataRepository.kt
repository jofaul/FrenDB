package com.github.frendb

import androidx.room3.withWriteTransaction
import com.russhwolf.settings.Settings
import com.github.frendb.backup.Backup
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.sync.SyncRecorder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * A draft relation to be created alongside a new or edited entity.
 * A relation with an id is applied in place (see [ConnectionUpdate]); without an id it inserts a new connection.
 */
data class RelationDraft(
    val otherEntityId: Uuid,
    val connectingEntityId: Uuid,
    val details: String?,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
)

/** Applies the fields of [draft] to an existing [connection] (update in place). */
data class ConnectionUpdate(
    val connection: Connection,
    val draft: RelationDraft,
)

/** Result of adding a custom entity type. */
enum class AddTypeResult { Added, Blank, AlreadyExists }

/** Counts of what a backup import brought in. */
data class ImportSummary(val entities: Int, val connections: Int)

private const val PREF_CURRENT_USER_ID = "current_user_id"

/** The types every installation starts with. Custom types can be added in the settings. */
val DEFAULT_ENTITY_TYPES = listOf(
    EntityType("Person", "A person"),
    EntityType("School", "A school or university"),
    EntityType("Work", "A workplace"),
    EntityType("Party", "A party or event"),
    EntityType("Place", "A place or location"),
)

/**
 * Single source of truth for the app's data. Everything lives in the local Room
 * database and the app works fully offline (offline-first).
 *
 * For syncing with a server, every write stamps `updated_at` and records the change in the
 * sync outbox ([SyncRecorder]) inside the same transaction. The
 * [com.github.frendb.sync.SyncEngine] sends the outbox once a server is connected.
 *
 * Timestamps only move forward per row: an edit or delete is stamped at least one
 * millisecond after the version it replaces (see [stamp]), so it wins last-write-wins
 * against that version even if this device's clock is behind.
 */
class DataRepository(
    private val user: User,
    private val database: AppDatabase,
    private val settings: Settings,
    private val clock: Clock = Clock.System,
    private val runTransaction: suspend (suspend () -> Unit) -> Unit = { block ->
        database.withWriteTransaction { block() }
    },
) {
    private val setupMutex = Mutex()
    private val sync = SyncRecorder(database.syncOutboxDao())

    private fun now(): Long = clock.now().toEpochMilliseconds()

    /** The time for a change to a row last changed at [previous]: now, but always after [previous]. */
    private fun stamp(previous: Long = 0): Long = maxOf(now(), previous + 1)

    /** The time for replacing all data: after every row currently stored. */
    private suspend fun replaceStamp(): Long = stamp(
        listOf(
            database.entityTypeDao().getAll().maxOfOrNull { it.updatedAt },
            database.entityDao().getAll().maxOfOrNull { it.updatedAt },
            database.connectionDao().getAll().maxOfOrNull { it.updatedAt },
        ).maxOf { it ?: 0L }
    )

    private val _currentUserId = MutableStateFlow<Uuid?>(loadCurrentUserId())
    val currentUserId: StateFlow<Uuid?> = _currentUserId.asStateFlow()

    private fun loadCurrentUserId(): Uuid? =
        settings.getStringOrNull(PREF_CURRENT_USER_ID)?.let { runCatching { Uuid.parse(it) }.getOrNull() }

    fun setCurrentUserId(id: Uuid?) {
        _currentUserId.value = id
        if (id == null) settings.remove(PREF_CURRENT_USER_ID) else settings.putString(PREF_CURRENT_USER_ID, id.toString())
    }

    /** All Person entities, for the user picker. */
    fun getPersonEntities(): Flow<List<Entity>> =
        loadEntities().map { entities -> entities.filter { it.type == "Person" } }

    fun getConnections(): Flow<List<Connection>> = loadConnections()

    fun getEntities(): Flow<List<Entity>> = loadEntities()

    fun getEntityTypes(): Flow<List<EntityType>> = database.entityTypeDao().getAllAsFlow()

    suspend fun getEntity(id: Uuid): Entity? = database.entityDao().getById(id, user.id)

    fun loadConnections(): Flow<List<Connection>> = database.connectionDao().getAllAsFlow()
    fun loadEntities(): Flow<List<Entity>> = database.entityDao().getAllAsFlow()

    /**
     * Makes sure the database is usable: the local user row exists (every row
     * references it) and the default entity types are present. Safe to call
     * repeatedly and concurrently. Does not add any sample data.
     */
    suspend fun ensureReady() = setupMutex.withLock {
        runTransaction { ensureBaseRows() }
    }

    private suspend fun ensureBaseRows() {
        if (database.userDao().getById(user.id) == null) {
            database.userDao().insert(user)
        }
        // Default types exist on every device, so they are not recorded for sync.
        for (t in DEFAULT_ENTITY_TYPES) {
            if (database.entityTypeDao().getByName(t.name) == null) {
                database.entityTypeDao().insert(t)
            }
        }
    }

    /** Deletes the entity and returns every connection removed with it (cascade). */
    suspend fun deleteEntityWithRelations(entity: Entity): List<Connection> {
        var removedConnections: List<Connection> = emptyList()
        runTransaction {
            removedConnections = database.connectionDao().getAllReferencingEntity(entity.id)
            val current = database.entityDao().getById(entity.id, entity.creatorId) ?: entity
            database.entityDao().delete(entity)
            removedConnections.forEach { sync.deleted(it, at = stamp(it.updatedAt)) }
            sync.deleted(current, at = stamp(current.updatedAt))
        }
        if (_currentUserId.value == entity.id) setCurrentUserId(null)
        return removedConnections
    }

    /**
     * Restores a previously deleted entity together with its connections. They are stamped
     * after their deletion (which was stamped after their last edit), so the restore wins.
     */
    suspend fun restoreEntityWithRelations(entity: Entity, connections: List<Connection>) {
        runTransaction {
            if (database.entityTypeDao().getByName(entity.type) == null) {
                val type = EntityType(entity.type, updatedAt = stamp())
                database.entityTypeDao().insert(type)
                sync.upserted(type)
            }
            val restored = entity.copy(updatedAt = stamp(entity.updatedAt + 1))
            database.entityDao().insert(restored)
            sync.upserted(restored)
            connections.forEach { connection ->
                val aExists = database.entityDao().getById(connection.entityA, user.id) != null
                val bExists = database.entityDao().getById(connection.entityB, user.id) != null
                val viaExists = database.entityDao().getById(connection.connectingEntity, user.id) != null
                // Only restore connections whose other participants still exist.
                if (aExists && bExists && viaExists) {
                    val restoredConnection = connection.copy(updatedAt = stamp(connection.updatedAt + 1))
                    database.connectionDao().insert(restoredConnection)
                    sync.upserted(restoredConnection)
                }
            }
        }
    }

    /** Creates a new entity and all its relation drafts in one transaction. */
    suspend fun addEntityWithRelations(
        name: String,
        type: String,
        details: String?,
        relations: List<RelationDraft>,
    ) {
        runTransaction {
            val entity = Entity(creatorId = user.id, name = name, type = type, details = details, updatedAt = stamp())
            database.entityDao().insert(entity)
            sync.upserted(entity)
            relations.forEach { r -> insertRelationIfNew(entity.id, r.otherEntityId, r) }
        }
    }

    /** Updates entity fields and applies relation changes in one transaction. */
    suspend fun updateEntityWithRelations(
        entity: Entity,
        name: String,
        type: String,
        details: String?,
        relationsToAdd: List<RelationDraft>,
        connectionsToUpdate: List<ConnectionUpdate>,
        connectionsToRemove: List<Connection>,
    ) {
        runTransaction {
            // The stored row may be newer than the edited copy (e.g. a sync ran meanwhile).
            val previous = maxOf(entity.updatedAt, database.entityDao().getById(entity.id, entity.creatorId)?.updatedAt ?: 0)
            val updated = entity.copy(name = name, type = type, details = details, updatedAt = stamp(previous))
            database.entityDao().update(updated)
            sync.upserted(updated)
            connectionsToRemove.forEach { connection ->
                database.connectionDao().delete(connection)
                sync.deleted(connection, at = stamp(lastChange(connection)))
            }
            connectionsToUpdate.forEach { (connection, draft) ->
                val keepA = connection.entityA == entity.id
                val updatedConnection = connection.copy(
                    entityA = if (keepA) connection.entityA else draft.otherEntityId,
                    entityB = if (keepA) draft.otherEntityId else connection.entityB,
                    connectingEntity = draft.connectingEntityId,
                    startDate = draft.startDate,
                    endDate = draft.endDate,
                    details = draft.details,
                    updatedAt = stamp(lastChange(connection)),
                )
                database.connectionDao().update(updatedConnection)
                sync.upserted(updatedConnection)
            }
            relationsToAdd.forEach { r -> insertRelationIfNew(entity.id, r.otherEntityId, r) }
        }
        // A person turned into something else can no longer be the map focus.
        if (_currentUserId.value == entity.id && type != "Person") setCurrentUserId(null)
    }

    /** When [connection] last changed, as stored (it may be newer than the given copy). */
    private suspend fun lastChange(connection: Connection): Long =
        maxOf(connection.updatedAt, database.connectionDao().getById(connection.id)?.updatedAt ?: 0)

    /** Inserts the relation unless the same pair already connected via the same context. */
    private suspend fun insertRelationIfNew(a: Uuid, b: Uuid, draft: RelationDraft) {
        if (database.connectionDao().findDuplicate(a, b, draft.connectingEntityId) != null) return
        val connection = Connection(
            creatorId = user.id,
            entityA = a,
            entityB = b,
            connectingEntity = draft.connectingEntityId,
            startDate = draft.startDate,
            endDate = draft.endDate,
            details = draft.details,
            updatedAt = stamp(),
        )
        database.connectionDao().insert(connection)
        sync.upserted(connection)
    }

    // --- Entity types ---

    /** Adds a custom entity type. */
    suspend fun addEntityType(name: String, description: String?): AddTypeResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return AddTypeResult.Blank
        var result = AddTypeResult.Added
        runTransaction {
            val exists = database.entityTypeDao().getAll().any { it.name.equals(trimmed, ignoreCase = true) }
            if (exists) {
                result = AddTypeResult.AlreadyExists
            } else {
                val type = EntityType(trimmed, description?.trim()?.ifBlank { null }, updatedAt = stamp())
                database.entityTypeDao().insert(type)
                sync.upserted(type)
            }
        }
        return result
    }

    /**
     * Deletes [type] if no entity uses it. Returns false (and deletes nothing)
     * otherwise, because the foreign key would cascade and wipe those entities.
     */
    suspend fun deleteEntityType(type: EntityType): Boolean {
        if (type.name == "Person") return false
        var deleted = false
        runTransaction {
            if (database.entityTypeDao().usageCount(type.name) == 0) {
                val current = database.entityTypeDao().getByName(type.name) ?: type
                database.entityTypeDao().delete(type)
                sync.deleted(current, at = stamp(current.updatedAt))
                deleted = true
            }
        }
        return deleted
    }

    // --- Whole-database operations ---

    /**
     * Deletes every entity, connection and custom type. The app stays usable afterwards.
     * When synced, this applies to every synced device (a full replace).
     */
    suspend fun deleteAllData() = setupMutex.withLock {
        runTransaction {
            val at = replaceStamp()
            wipe()
            ensureBaseRows()
            sync.fullReplace(at)
        }
        setCurrentUserId(null)
    }

    /** Replaces all data with the sample dataset. */
    suspend fun loadTestData() = setupMutex.withLock {
        runTransaction {
            val at = replaceStamp()
            wipe()
            ensureBaseRows()
            insertTestData(at)
            sync.fullReplace(at)
        }
        setCurrentUserId(null)
    }

    private suspend fun wipe() {
        database.debugDao().deleteAllDuplicates()
        database.debugDao().deleteAllConnections()
        database.debugDao().deleteAllEntities()
        database.debugDao().deleteAllEntityTypes()
    }

    /** Serializes all data into a backup file's contents. */
    suspend fun exportBackup(): String {
        var backup = Backup()
        runTransaction {
            backup = Backup(
                entityTypes = database.entityTypeDao().getAll(),
                entities = database.entityDao().getAll(),
                connections = database.connectionDao().getAll(),
            )
        }
        return Backup.encode(backup)
    }

    /**
     * Replaces all data with the contents of a backup. Throws
     * [IllegalArgumentException] (leaving the data untouched) if [text] is not a valid backup.
     */
    suspend fun importBackup(text: String): ImportSummary = setupMutex.withLock {
        val backup = Backup.decode(text)
        // Rows belong to whoever made the backup; adopt them as our own.
        val stamp = replaceStamp()
        val entities = backup.entities.distinctBy { it.id }.map { it.copy(creatorId = user.id, updatedAt = stamp) }
        val ids = entities.map { it.id }.toSet()
        val connections = backup.connections
            .distinctBy { it.id }
            .filter { it.entityA in ids && it.entityB in ids && it.connectingEntity in ids }
            .map { it.copy(creatorId = user.id, updatedAt = stamp) }
        val typeNames = (backup.entityTypes.map { it.name } + entities.map { it.type }).toSet()
        val types = typeNames.map { name ->
            (backup.entityTypes.firstOrNull { it.name == name } ?: EntityType(name)).copy(updatedAt = stamp)
        }

        runTransaction {
            wipe()
            ensureBaseRows()
            types.forEach { database.entityTypeDao().insert(it) }
            entities.forEach { database.entityDao().insert(it) }
            connections.forEach { database.connectionDao().insert(it) }
            sync.fullReplace(stamp)
        }
        if (_currentUserId.value != null && _currentUserId.value !in ids) setCurrentUserId(null)
        ImportSummary(entities = entities.size, connections = connections.size)
    }

    private suspend fun insertTestData(at: Long) {
        suspend fun entity(name: String, type: String, details: String? = null): Entity {
            val e = Entity(creatorId = user.id, name = name, type = type, details = details, updatedAt = at)
            database.entityDao().insert(e)
            return e
        }

        suspend fun connect(
            a: Entity,
            b: Entity,
            via: Entity,
            details: String? = null,
            startDate: LocalDate? = null,
            endDate: LocalDate? = null,
        ) {
            if (database.connectionDao().findDuplicate(a.id, b.id, via.id) != null) return
            database.connectionDao().insert(
                Connection(
                    creatorId = user.id,
                    entityA = a.id,
                    entityB = b.id,
                    connectingEntity = via.id,
                    startDate = startDate,
                    endDate = endDate,
                    details = details,
                    updatedAt = at,
                )
            )
        }

        // --- Main friend group ---
        val alice = entity("Alice", "Person", "Best friend from school")
        val bob = entity("Bob", "Person", "College roommate")
        val carol = entity("Carol", "Person", "Coworker")
        val dave = entity("Dave", "Person", "Neighbor")
        val emma = entity("Emma", "Person", "Sister")
        val frank = entity("Frank", "Person", "Gym buddy")
        val grace = entity("Grace", "Person", "Book club")
        val henry = entity("Henry", "Person", "Cousin")

        // --- Places / Orgs ---
        val school = entity("Riverside High", "School", "Local high school")
        val uni = entity("State University", "School", "Where Alice and Bob studied")
        val office = entity("TechCorp", "Work", "Software company downtown")
        val gym = entity("Iron Works Gym", "Place", "Local gym")
        val cafe = entity("Bean There Cafe", "Place", "Coffee shop on Main St")
        val park = entity("Central Park", "Place", "Big park in the city")
        val party = entity("New Year Bash", "Party", "Party at Dave's place")
        val wedding = entity("Emma's Wedding", "Party", "Family wedding in June")

        connect(alice, bob, school, "Sat together in class",
            startDate = LocalDate(2010, 9, 1), endDate = LocalDate(2014, 6, 15))
        connect(alice, grace, school, "Graduated together")
        connect(bob, henry, uni, "Dorm mates")
        connect(alice, bob, uni, "Studied CS together",
            startDate = LocalDate(2014, 10, 1), endDate = LocalDate(2018, 7, 20))
        connect(alice, carol, office, "Work together on the backend team",
            startDate = LocalDate(2021, 3, 1))
        connect(carol, frank, office, "Same department")
        connect(alice, dave, party, "Met at the New Year party")
        connect(bob, dave, party, "Brought Dave along")
        connect(alice, emma, wedding, "Family event")
        connect(emma, henry, wedding, "Cousins at the wedding")
        connect(frank, dave, gym, "Spotting each other")
        connect(grace, alice, cafe, "Weekly coffee meetup")
        connect(carol, grace, cafe, "Introduced by Alice")
        connect(bob, carol, park, "Ran into each other at the park")
        connect(dave, henry, park, "Both walk dogs there")

        // --- Bridge group: linked to the main group through Ivy only ---
        val ivy = entity("Ivy", "Person", "Met on a flight")
        val jack = entity("Jack", "Person", "Ivy's photography friend")
        val kelly = entity("Kelly", "Person", "Ivy's photography friend")
        val airport = entity("Denver Airport", "Place", "Layover in Denver")
        val photoClub = entity("Photography Club", "Place", "Weekend photo walks")

        connect(alice, ivy, airport, "Missed the same connecting flight")
        connect(ivy, jack, photoClub)
        connect(ivy, kelly, photoClub)
        connect(jack, kelly, photoClub, "Meet on the photo walks")

        // --- Fully isolated group: no link to anyone else ---
        val liam = entity("Liam", "Person", "Chess buddy")
        val mia = entity("Mia", "Person", "Chess buddy")
        val noah = entity("Noah", "Person", "Chess buddy")
        val chessClub = entity("Chess Club", "Place", "Weekly games at the community center")

        connect(liam, mia, chessClub)
        connect(liam, noah, chessClub)
        connect(mia, noah, chessClub)
    }
}
