package com.github.frendb

import androidx.room.coroutines.createFlow
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.network.FrenDbApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class DataRepository(
    private var user: User,
    private var api: FrenDbApi,
    private var database: AppDatabase,
    private val scope: CoroutineScope,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
//    val cartDetails: Flow<List<CartItemDetails>>
//        get() = cartDataStore.cart.mapLatest {
//            val ids = it.items.map { it.id }
//            val fruitties = database.fruittieDao().loadMapped(ids)
//            it.items.mapNotNull {
//                fruitties[it.id]?.let { fruittie ->
//                    CartItemDetails(fruittie, it.count)
//                }
//            }
//        }
//
//    suspend fun addToCart(fruittie: Fruittie) {
//        cartDataStore.add(fruittie)
//    }
//
//    suspend fun removeFromCart(fruittie: Fruittie) {
//        cartDataStore.remove(fruittie)
//    }

    fun getConnections(): Flow<List<Connection>> {
        scope.launch {
            if (database.connectionDao().count() < 1) {
                // TODO make refresh pull data from server
                // maybe do refresh in another funtion, on start or on sync button
                refreshData()
            }
        }
        return loadConnections()
    }

    fun getEntities(): Flow<List<Entity>> {
        scope.launch {
            deleteData()
            if (database.entityDao().count() < 1) {
                // TODO make refresh pull data from server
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

//    fun fruittieInCart(id: Long): Flow<Int> =
//        cartDataStore.cart.map { cart ->
//            cart.items.find { it.id == id }?.count ?: 0
//        }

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
        // TODO make refresh pull data from server
//        val response = api.getData()
//        database.friendDao().insert(response.feed)

        if (database.userDao().getById(user.id) == null) {
            database.userDao().insert(user)
        }
        if (database.entityTypeDao().getByName("Person") == null) {
            database.entityTypeDao().insert(
                EntityType(
                    name = "Person",
                    description = "Test Person Type",
                )
            )
        }

        if (database.entityTypeDao().getByName("School") == null) {
            database.entityTypeDao().insert(
                EntityType(
                    name = "School",
                    description = "Test Person Type",
                )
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
                database.entityDao().insert(
                    entity
                )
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

        for (entity in entities) {
            val first = entities.first()
            val school = database.entityDao().getByName("School").first()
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