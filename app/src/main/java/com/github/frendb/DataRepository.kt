package com.github.frendb

import android.content.SharedPreferences
import androidx.room.withTransaction
import com.github.frendb.backup.Backup
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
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
 * database; the app works fully offline and never talks to a server.
 */
class DataRepository(
    private val user: User,
    private val database: AppDatabase,
    private val prefs: SharedPreferences,
    private val runTransaction: suspend (suspend () -> Unit) -> Unit = { block ->
        database.withTransaction(block)
    },
) {
    private val setupMutex = Mutex()

    private val _currentUserId = MutableStateFlow<Uuid?>(loadCurrentUserId())
    val currentUserId: StateFlow<Uuid?> = _currentUserId.asStateFlow()

    private fun loadCurrentUserId(): Uuid? =
        prefs.getString(PREF_CURRENT_USER_ID, null)?.let { runCatching { Uuid.parse(it) }.getOrNull() }

    fun setCurrentUserId(id: Uuid?) {
        _currentUserId.value = id
        prefs.edit().putString(PREF_CURRENT_USER_ID, id?.toString()).apply()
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
            database.entityDao().delete(entity)
        }
        if (_currentUserId.value == entity.id) setCurrentUserId(null)
        return removedConnections
    }

    /** Restores a previously deleted entity together with its connections. */
    suspend fun restoreEntityWithRelations(entity: Entity, connections: List<Connection>) {
        runTransaction {
            if (database.entityTypeDao().getByName(entity.type) == null) {
                database.entityTypeDao().insert(EntityType(entity.type))
            }
            database.entityDao().insert(entity)
            connections.forEach { connection ->
                val aExists = database.entityDao().getById(connection.entityA, user.id) != null
                val bExists = database.entityDao().getById(connection.entityB, user.id) != null
                val viaExists = database.entityDao().getById(connection.connectingEntity, user.id) != null
                // Only restore connections whose other participants still exist.
                if (aExists && bExists && viaExists) {
                    database.connectionDao().insert(connection)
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
            val entity = Entity(creatorId = user.id, name = name, type = type, details = details)
            database.entityDao().insert(entity)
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
            database.entityDao().update(
                entity.copy(name = name, type = type, details = details)
            )
            connectionsToRemove.forEach { connection ->
                database.connectionDao().delete(connection)
            }
            connectionsToUpdate.forEach { (connection, draft) ->
                val keepA = connection.entityA == entity.id
                database.connectionDao().update(
                    connection.copy(
                        entityA = if (keepA) connection.entityA else draft.otherEntityId,
                        entityB = if (keepA) draft.otherEntityId else connection.entityB,
                        connectingEntity = draft.connectingEntityId,
                        startDate = draft.startDate,
                        endDate = draft.endDate,
                        details = draft.details,
                    )
                )
            }
            relationsToAdd.forEach { r -> insertRelationIfNew(entity.id, r.otherEntityId, r) }
        }
        // A person turned into something else can no longer be the map focus.
        if (_currentUserId.value == entity.id && type != "Person") setCurrentUserId(null)
    }

    /** Inserts the relation unless the same pair already connected via the same context. */
    private suspend fun insertRelationIfNew(a: Uuid, b: Uuid, draft: RelationDraft) {
        if (database.connectionDao().findDuplicate(a, b, draft.connectingEntityId) != null) return
        database.connectionDao().insert(
            Connection(
                creatorId = user.id,
                entityA = a,
                entityB = b,
                connectingEntity = draft.connectingEntityId,
                startDate = draft.startDate,
                endDate = draft.endDate,
                details = draft.details,
            )
        )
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
                database.entityTypeDao().insert(EntityType(trimmed, description?.trim()?.ifBlank { null }))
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
                database.entityTypeDao().delete(type)
                deleted = true
            }
        }
        return deleted
    }

    // --- Whole-database operations ---

    /** Deletes every entity, connection and custom type. The app stays usable afterwards. */
    suspend fun deleteAllData() = setupMutex.withLock {
        runTransaction {
            wipe()
            ensureBaseRows()
        }
        setCurrentUserId(null)
    }

    /** Replaces all data with the sample dataset. */
    suspend fun loadTestData() = setupMutex.withLock {
        runTransaction {
            wipe()
            ensureBaseRows()
            insertTestData()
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
        val entities = backup.entities.distinctBy { it.id }.map { it.copy(creatorId = user.id) }
        val ids = entities.map { it.id }.toSet()
        val connections = backup.connections
            .distinctBy { it.id }
            .filter { it.entityA in ids && it.entityB in ids && it.connectingEntity in ids }
            .map { it.copy(creatorId = user.id) }
        val typeNames = (backup.entityTypes.map { it.name } + entities.map { it.type }).toSet()
        val types = typeNames.map { name ->
            backup.entityTypes.firstOrNull { it.name == name } ?: EntityType(name)
        }

        runTransaction {
            wipe()
            ensureBaseRows()
            types.forEach { database.entityTypeDao().insert(it) }
            entities.forEach { database.entityDao().insert(it) }
            connections.forEach { database.connectionDao().insert(it) }
        }
        if (_currentUserId.value != null && _currentUserId.value !in ids) setCurrentUserId(null)
        ImportSummary(entities = entities.size, connections = connections.size)
    }

    private suspend fun insertTestData() {
        suspend fun entity(name: String, type: String, details: String? = null): Entity {
            val e = Entity(creatorId = user.id, name = name, type = type, details = details)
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
            startDate = LocalDate.of(2010, 9, 1), endDate = LocalDate.of(2014, 6, 15))
        connect(alice, grace, school, "Graduated together")
        connect(bob, henry, uni, "Dorm mates")
        connect(alice, bob, uni, "Studied CS together",
            startDate = LocalDate.of(2014, 10, 1), endDate = LocalDate.of(2018, 7, 20))
        connect(alice, carol, office, "Work together on the backend team",
            startDate = LocalDate.of(2021, 3, 1))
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
