package com.github.frendb

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.github.frendb.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlin.time.Clock
import kotlin.time.Instant

/** A fresh in-memory database with the real schema, constraints and generated DAOs. */
fun inMemoryDatabase(): AppDatabase =
    Room.inMemoryDatabaseBuilder<AppDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

/** A clock the test moves by hand. */
class TestClock(var millis: Long = 1_000_000L) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
    fun advance(by: Long = 1_000L) { millis += by }
}
