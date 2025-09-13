package com.github.frendb

import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Friend
import com.github.frendb.network.FrenDbApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

class DataRepository(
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

    fun getData(): Flow<List<Friend>> {
        scope.launch {
            if (database.friendDao().count() < 1) {
                refreshData()
            }
        }
        return loadData()
    }

    suspend fun getFriend(id: Long): Friend? = database.friendDao().getbyId(id)

//    fun fruittieInCart(id: Long): Flow<Int> =
//        cartDataStore.cart.map { cart ->
//            cart.items.find { it.id == id }?.count ?: 0
//        }

    fun loadData(): Flow<List<Friend>> = database.friendDao().getAllAsFlow()

    suspend fun refreshData() {
        val response = api.getData()
        database.friendDao().insert(response.feed)
    }
}