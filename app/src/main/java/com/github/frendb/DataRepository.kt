package com.github.frendb

import android.content.SharedPreferences
import androidx.room.withTransaction
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.network.FrenDbApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

/** A draft relation to be created alongside a new entity. */
data class RelationDraft(
    val otherEntityId: Uuid,
    val connectingEntityId: Uuid,
    val details: String?,
)

private const val PREF_CURRENT_USER_ID = "current_user_id"

class DataRepository(
    private val user: User,
    private val api: FrenDbApi,
    private val database: AppDatabase,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
) {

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

    fun getConnections(): Flow<List<Connection>> {
        scope.launch {
            if (database.connectionDao().count() < 1 && database.entityDao().count() < 1) {
                seedTestData()
            }
        }
        return loadConnections()
    }

    fun getEntities(): Flow<List<Entity>> {
        scope.launch {
            if (database.entityDao().count() < 1) {
                seedTestData()
            }
        }
        return loadEntities()
    }

    fun getEntityTypes(): Flow<List<EntityType>> {
        scope.launch {
            if (database.entityTypeDao().getAllAsFlow().let { true } && database.entityDao().count() < 1) {
                seedTestData()
            }
        }
        return database.entityTypeDao().getAllAsFlow()
    }

    suspend fun deleteEntity(entity: Entity) {
        database.entityDao().delete(entity)
    }

    suspend fun insertEntity(entity: Entity) {
        database.entityDao().insert(entity)
    }

    suspend fun updateEntity(entity: Entity) {
        database.entityDao().update(entity)
    }

    suspend fun insertEntityByName(name: String, type: String, details: String?): Entity {
        val entity = Entity(creatorId = user.id, name = name, type = type, details = details)
        database.entityDao().insert(entity)
        return entity
    }

    /** Creates a new entity and all its relation drafts in one transaction. */
    suspend fun addEntityWithRelations(
        name: String,
        type: String,
        details: String?,
        relations: List<RelationDraft>,
    ) {
        database.withTransaction {
            val entity = Entity(creatorId = user.id, name = name, type = type, details = details)
            database.entityDao().insert(entity)
            for (r in relations) {
                database.connectionDao().insert(
                    Connection(
                        creatorId = user.id,
                        entityA = entity.id,
                        entityB = r.otherEntityId,
                        connectingEntity = r.connectingEntityId,
                        details = r.details,
                    )
                )
            }
        }
    }

    /** Updates entity fields and adds/removes relations in one transaction. */
    suspend fun updateEntityWithRelations(
        entity: Entity,
        name: String,
        type: String,
        details: String?,
        relationsToAdd: List<RelationDraft>,
        connectionsToRemove: List<Connection>,
    ) {
        database.withTransaction {
            database.entityDao().update(
                entity.copy(name = name, type = type, details = details)
            )
            for (c in connectionsToRemove) {
                database.connectionDao().delete(c)
            }
            for (r in relationsToAdd) {
                database.connectionDao().insert(
                    Connection(
                        creatorId = user.id,
                        entityA = entity.id,
                        entityB = r.otherEntityId,
                        connectingEntity = r.connectingEntityId,
                        details = r.details,
                    )
                )
            }
        }
    }

    suspend fun deleteConnection(connection: Connection) {
        database.connectionDao().delete(connection)
    }

    suspend fun getEntity(id: Uuid): Entity? = database.entityDao().getById(id, user.id)

    fun loadConnections(): Flow<List<Connection>> = database.connectionDao().getAllAsFlow()
    fun loadEntities(): Flow<List<Entity>> = database.entityDao().getAllAsFlow()

    suspend fun deleteData() {
        database.debugDao().deleteAllDuplicates()
        database.debugDao().deleteAllConnections()
        database.debugDao().deleteAllEntities()
        database.debugDao().deleteAllEntityTypes()
        database.debugDao().deleteAllUsers()
    }

    /** Wipes all data and re-seeds the test dataset. For development use only. */
    suspend fun resetTestData() {
        deleteData()
        seedTestData()
    }

    private suspend fun seedTestData() {
        database.withTransaction {
            if (database.userDao().getById(user.id) == null) {
                database.userDao().insert(user)
            }

            val types = listOf(
                EntityType("Person", "A person"),
                EntityType("School", "A school or university"),
                EntityType("Work", "A workplace"),
                EntityType("Party", "A party or event"),
                EntityType("Place", "A place or location"),
            )
            for (t in types) {
                if (database.entityTypeDao().getByName(t.name) == null) {
                    database.entityTypeDao().insert(t)
                }
            }

            suspend fun entity(name: String, type: String, details: String? = null): Entity {
                val existing = database.entityDao().getByName(name)
                if (existing.isNotEmpty()) return existing.first()
                val e = Entity(creatorId = user.id, name = name, type = type, details = details)
                database.entityDao().insert(e)
                return e
            }

            // --- People ---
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

            suspend fun connect(a: Entity, b: Entity, via: Entity, details: String? = null) {
                database.connectionDao().insert(
                    Connection(
                        creatorId = user.id,
                        entityA = a.id,
                        entityB = b.id,
                        connectingEntity = via.id,
                        details = details,
                    )
                )
            }

            connect(alice, bob, school, "Sat together in class")
            connect(alice, grace, school, "Graduated together")
            connect(bob, henry, uni, "Dorm mates")
            connect(alice, bob, uni, "Studied CS together")
            connect(alice, carol, office, "Work together on the backend team")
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
        }
    }
}

/** Combined data for the details screen. */
data class EntityDetails(
    val entity: Entity?,
    val connections: List<Connection>,
    val allEntities: List<Entity>,
)
