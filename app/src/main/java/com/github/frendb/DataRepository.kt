package com.github.frendb

import com.github.frendb.db.AppDatabase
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

    fun getData(): Flow<List<Entity>> {
        scope.launch {
            if (database.entityDao().count() < 1) {
                refreshData()
            }
        }
        return loadData()
    }

    suspend fun getEntity(id: Uuid): Entity? = database.entityDao().getById(id, user.id)

//    fun fruittieInCart(id: Long): Flow<Int> =
//        cartDataStore.cart.map { cart ->
//            cart.items.find { it.id == id }?.count ?: 0
//        }

    fun loadData(): Flow<List<Entity>> = database.entityDao().getAllAsFlow()

    suspend fun refreshData() {
//        val response = api.getData()
//        database.friendDao().insert(response.feed)

        // fill with test data during development:
        deleteAll()
        database.userDao().insert(user)
        database.entityTypeDao().insert(EntityType(
            name = "Human",
            description = "test type",
        ))
        database.entityDao().insert(Entity(
            creatorId = user.id,
            name = "Test Entity 1",
            type = "Human",
        ))
        database.entityDao().insert(Entity(
            creatorId = user.id,
            name = "Test Entity 2",
            type = "Human",
        ))
        database.entityDao().insert(Entity(
            creatorId = user.id,
            name = "Test Entity 3",
            type = "Human",
        ))
    }

    suspend fun deleteAll() {
        val debugDao = database.debugDao()
        debugDao.deleteAllConnections()
        debugDao.deleteAllDuplicates()
        debugDao.deleteAllEntities()
        debugDao.deleteAllEntityTypes()
        debugDao.deleteAllUsers()
    }
}