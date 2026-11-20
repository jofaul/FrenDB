package com.github.frendb

import androidx.room.withTransaction
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.network.FrenDbApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

class DataRepository(
    private var user: User,
    private var api: FrenDbApi,
    private var database: AppDatabase,
    private val scope: CoroutineScope,
) {

    fun getConnections(): Flow<List<Connection>> {
        scope.launch {
            if (database.connectionDao().count() < 1) {
                refreshData()
            }
        }
        return loadConnections()
    }

    fun getEntities(): Flow<List<Entity>> {
        scope.launch {
            if (database.entityDao().count() < 1) {
                refreshData()
            }
        }
        return loadEntities()
    }

    suspend fun deleteEntity(entity: Entity) {
        database.entityDao().delete(entity)
    }

    suspend fun insertEntity(entity: Entity) {
        database.entityDao().insert(entity)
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

    suspend fun refreshData() {
        database.withTransaction {
            if (database.userDao().getById(user.id) == null) {
                database.userDao().insert(user)
            }
            if (database.entityTypeDao().getByName("Person") == null) {
                database.entityTypeDao().insert(
                    EntityType(name = "Person", description = "Test Person Type")
                )
            }
            if (database.entityTypeDao().getByName("School") == null) {
                database.entityTypeDao().insert(
                    EntityType(name = "School", description = "Test School Type")
                )
            }

            val entities = mutableListOf<Entity>()

            for (i in 1..5) {
                val name = "Test Entity $i"
                if (database.entityDao().getByName(name).isEmpty()) {
                    val entity = Entity(
                        creatorId = user.id,
                        name = name,
                        type = "Person",
                        details = "Test Person Entity"
                    )
                    entities.add(entity)
                    database.entityDao().insert(entity)
                }
            }

            if (database.entityDao().getByName("School").isEmpty()) {
                database.entityDao().insert(
                    Entity(
                        creatorId = user.id,
                        name = "School",
                        type = "School",
                        details = "Test School"
                    )
                )
            }

            val school = database.entityDao().getByName("School").first()
            val first = entities.firstOrNull() ?: return@withTransaction
            for (entity in entities) {
                if (entity != first) {
                    database.connectionDao().insert(
                        Connection(
                            creatorId = user.id,
                            entityA = first.id,
                            entityB = entity.id,
                            connectingEntity = school.id,
                        )
                    )
                }
            }
        }
    }
}
