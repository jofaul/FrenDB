package com.github.frendb.sync

import com.github.frendb.DataRepository
import com.github.frendb.RelationDraft
import com.github.frendb.TestClock
import com.github.frendb.db.AppDatabase
import com.github.frendb.di.AppContainer
import com.github.frendb.inMemoryDatabase
import com.github.frendb.model.Entity
import com.github.frendb.server.AccountStore
import com.github.frendb.server.testing.TestDatabase
import com.github.frendb.server.testing.TestPostgres
import com.github.frendb.server.testing.frendbTestApplication
import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.RowSet
import com.github.frendb.sync.protocol.SyncJson
import com.russhwolf.settings.MapSettings
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * End to end: devices (each a real Room database with the app's repository and sync engine)
 * sync through the real server routes and a real PostgreSQL. After every scenario all devices
 * and the server must hold exactly the same data.
 */
class ClientServerSyncTest {
    private lateinit var serverDatabase: TestDatabase
    private lateinit var token: String
    private val serverClock = TestClock(millis = 50_000_000L)
    private val devices = mutableListOf<Device>()

    @BeforeTest
    fun setup() {
        serverDatabase = TestPostgres.newDatabase()
        token = AccountStore(serverDatabase.db).create("alice").second
    }

    @AfterTest
    fun tearDown() {
        devices.forEach { it.database.close() }
        serverDatabase.close()
    }

    /** A device with its own database and clock, all users' rows owned by the local user as in the app. */
    private inner class Device(val name: String, val clock: TestClock = TestClock(millis = serverClock.millis)) {
        val database: AppDatabase = inMemoryDatabase()
        val repository = DataRepository(AppContainer.LOCAL_USER, database, MapSettings(), clock)
        val engine = SyncEngine(database, clientId = name, clock = clock)

        suspend fun entity(name: String): Entity? = database.entityDao().getByName(name).singleOrNull()

        suspend fun add(name: String, type: String = "Person"): Entity {
            repository.addEntityWithRelations(name, type, null, emptyList())
            clock.advance()
            return entity(name)!!
        }

        suspend fun connect(a: String, b: String, via: String) {
            val entity = entity(a)!!
            repository.updateEntityWithRelations(
                entity, entity.name, entity.type, entity.details,
                listOf(RelationDraft(otherEntityId = entity(b)!!.id, connectingEntityId = entity(via)!!.id, details = null)),
                emptyList(), emptyList(),
            )
            clock.advance()
        }

        suspend fun rename(from: String, to: String) {
            val entity = entity(from)!!
            repository.updateEntityWithRelations(entity, to, entity.type, entity.details, emptyList(), emptyList(), emptyList())
            clock.advance()
        }

        suspend fun delete(name: String) {
            repository.deleteEntityWithRelations(entity(name)!!)
            clock.advance()
        }

        suspend fun rows() = RowSet(
            entityTypes = database.entityTypeDao().getAll().map { it.toRow() }.sortedBy { it.name },
            entities = database.entityDao().getAll().map { it.toRow() }.sortedBy { it.id.toString() },
            connections = database.connectionDao().getAll().map { it.toRow() }.sortedBy { it.id.toString() },
        )
    }

    /** Runs [block] against the real server; [sync] syncs one device and expects success. */
    private fun scenario(block: suspend Scenario.() -> Unit) = testApplication {
        frendbTestApplication(serverDatabase.db, clock = serverClock)
        Scenario(this).block()
    }

    private inner class Scenario(builder: ApplicationTestBuilder) {
        private val http = builder.createClient {
            install(ContentNegotiation) { json(SyncJson) }
            defaultRequest {
                url("http://localhost/")
                bearerAuth(token)
            }
        }
        val api = KtorSyncApi(http)

        /** Lets a test switch the network off. */
        var online = true
        private val flakyApi = object : SyncApi {
            override suspend fun account(): AccountResponse = check().account()
            override suspend fun push(request: PushRequest): PushResponse = check().push(request)
            override suspend fun pull(cursor: String?): PullResponse = check().pull(cursor)
            private fun check(): SyncApi = if (online) api else throw kotlinx.io.IOException("offline")
        }

        suspend fun device(name: String, clock: TestClock = TestClock(millis = serverClock.millis)): Device =
            Device(name, clock).also {
                it.repository.ensureReady()
                devices += it
            }

        suspend fun sync(vararg devices: Device) {
            for (device in devices) assertIs<SyncResult.Success>(device.engine.syncNow(flakyApi), device.name)
        }

        suspend fun trySync(device: Device): SyncResult = device.engine.syncNow(flakyApi)

        /** Syncs every device twice (so all have seen everything) and checks they match the server. */
        suspend fun assertConverged(vararg devices: Device) {
            repeat(2) { sync(*devices) }
            val server = api.pull(null).upserts.let {
                RowSet(
                    entityTypes = it.entityTypes.sortedBy { t -> t.name },
                    entities = it.entities.sortedBy { e -> e.id.toString() },
                    connections = it.connections.sortedBy { c -> c.id.toString() },
                )
            }
            for (device in devices) {
                assertEquals(server, device.rows(), "${device.name} differs from the server")
                assertEquals(0, device.database.syncOutboxDao().getAll().size, "${device.name} has unsynced changes")
            }
        }
    }

    @Test
    fun changesTravelBetweenDevices() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        phone.add("Bob")
        phone.add("Riverside High", "School")
        phone.connect("Alice", "Bob", "Riverside High")

        sync(phone, laptop)
        assertNotNull(laptop.entity("Bob"))
        assertEquals(1, laptop.database.connectionDao().getAll().size)

        laptop.rename("Bob", "Robert")
        sync(laptop, phone)
        assertNotNull(phone.entity("Robert"))
        assertConverged(phone, laptop)
    }

    @Test
    fun concurrentEditsKeepTheNewestWhoeverSyncsFirst() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        sync(phone, laptop)

        // Both edit offline; the laptop edits later but syncs first.
        phone.rename("Alice", "Alice (phone)")
        laptop.clock.advance(5_000)
        laptop.rename("Alice", "Alice (laptop)")
        sync(laptop, phone)

        assertNotNull(phone.entity("Alice (laptop)"))
        assertConverged(phone, laptop)
        assertNull(laptop.entity("Alice (phone)"))
    }

    @Test
    fun anEditAfterADeleteBringsTheEntryBack() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        phone.add("Bob")
        sync(phone, laptop)

        phone.delete("Bob")
        laptop.clock.advance(5_000)
        laptop.rename("Bob", "Bob (fixed typo)")
        sync(phone, laptop)

        assertConverged(phone, laptop)
        assertNotNull(phone.entity("Bob (fixed typo)"))
    }

    @Test
    fun aDeleteAfterAnEditRemovesTheEntryEverywhere() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        phone.add("Bob")
        phone.connect("Alice", "Bob", "Bob")
        sync(phone, laptop)

        laptop.rename("Bob", "Bob (edited)")
        phone.clock.advance(5_000)
        phone.delete("Bob")
        sync(laptop, phone)

        assertConverged(phone, laptop)
        assertNull(laptop.entity("Bob (edited)"))
        assertTrue(laptop.database.connectionDao().getAll().isEmpty())
    }

    @Test
    fun aConnectionToAnEntryDeletedElsewhereDisappears() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        phone.add("Carol")
        phone.add("Gym", "Place")
        sync(phone, laptop)

        phone.delete("Carol")
        laptop.connect("Alice", "Carol", "Gym") // offline, before hearing about the delete
        sync(phone, laptop)

        assertConverged(phone, laptop)
        assertNull(laptop.entity("Carol"))
        assertTrue(laptop.database.connectionDao().getAll().isEmpty())
    }

    @Test
    fun aTypeDeletedWhileUsedElsewhereComesBack() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.repository.addEntityType("Club", "A club")
        sync(phone, laptop)

        laptop.add("Chess club", "Club")
        phone.repository.deleteEntityType(phone.database.entityTypeDao().getByName("Club")!!)
        sync(phone, laptop)

        assertConverged(phone, laptop)
        assertNotNull(phone.database.entityTypeDao().getByName("Club"))
        assertNotNull(phone.entity("Chess club"))
    }

    @Test
    fun importingOnOneDeviceReplacesTheDataOnAll() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        phone.add("Bob")
        sync(phone, laptop)

        val other = device("other")
        other.add("Zoe")
        other.add("Yann")
        other.connect("Zoe", "Yann", "Yann")
        val backup = other.repository.exportBackup()
        devices.remove(other)
        other.database.close()

        phone.repository.importBackup(backup)
        sync(phone, laptop)

        assertConverged(phone, laptop)
        assertEquals(setOf("Zoe", "Yann"), laptop.database.entityDao().getAll().map { it.name }.toSet())
        assertEquals(1, laptop.database.connectionDao().getAll().size)
    }

    @Test
    fun anEditMadeAfterAnImportElsewhereSurvivesIt() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        phone.add("Alice")
        sync(phone, laptop)

        phone.repository.deleteAllData()
        sync(phone)
        laptop.clock.advance(5_000)
        laptop.add("Added on the laptop afterwards")
        sync(laptop, phone)

        assertConverged(phone, laptop)
        assertEquals(listOf("Added on the laptop afterwards"), phone.database.entityDao().getAll().map { it.name })
    }

    @Test
    fun aDeviceWithExistingDataMergesWhenItConnects() = scenario {
        val phone = device("phone")
        phone.add("Alice")
        sync(phone)

        // The laptop has data from before sync existed (no outbox entries) and from the app.
        val laptop = device("laptop")
        laptop.database.entityDao().insert(Entity(creatorId = AppContainer.LOCAL_USER.id, name = "Old friend", type = "Person"))
        laptop.repository.loadTestData()
        laptop.database.entityDao().insert(Entity(creatorId = AppContainer.LOCAL_USER.id, name = "Unrecorded", type = "Person"))
        sync(laptop, phone)

        assertConverged(phone, laptop)
        val names = phone.database.entityDao().getAll().map { it.name }
        assertTrue("Alice" in names && "Chess Club" in names && "Unrecorded" in names, names.toString())
    }

    @Test
    fun changesMadeOfflineAreSentWhenTheServerIsBack() = scenario {
        val phone = device("phone")
        val laptop = device("laptop")
        sync(phone, laptop)

        online = false
        phone.add("Met on the train")
        assertIs<SyncResult.Failed>(trySync(phone))
        assertEquals(1, phone.database.syncOutboxDao().getAll().size)

        online = true
        sync(phone, laptop)
        assertNotNull(laptop.entity("Met on the train"))
        assertConverged(phone, laptop)
    }

    @Test
    fun aDeviceWithASlowClockStillWinsWithItsNewerEdit() = scenario {
        val phone = device("phone")
        val laptop = device("laptop", TestClock(millis = serverClock.millis - 3_600_000)) // an hour behind
        phone.add("Alice")
        sync(phone, laptop)

        // Edited on the laptop after it got the phone's version: its edit is newer.
        laptop.rename("Alice", "Alice (laptop)")
        sync(laptop, phone)

        assertConverged(phone, laptop)
        assertNotNull(phone.entity("Alice (laptop)"))
    }

    @Test
    fun aDeviceWithAClockFarAheadCannotWinForever() = scenario {
        val phone = device("phone", TestClock(millis = serverClock.millis + 24 * 3_600_000L)) // a day ahead
        val laptop = device("laptop")
        phone.add("Alice")
        sync(phone, laptop)
        // The server clamped the phone's timestamp to its own time.
        assertEquals(serverClock.millis, phone.entity("Alice")!!.updatedAt)

        serverClock.advance(5_000)
        laptop.clock.advance(5_000)
        laptop.rename("Alice", "Alice (laptop)")
        sync(laptop, phone)

        assertConverged(phone, laptop)
        assertNotNull(phone.entity("Alice (laptop)"))
    }
}
