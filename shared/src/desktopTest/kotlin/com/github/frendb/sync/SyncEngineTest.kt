package com.github.frendb.sync

import com.github.frendb.DataRepository
import com.github.frendb.RelationDraft
import com.github.frendb.TestClock
import com.github.frendb.db.AppDatabase
import com.github.frendb.inMemoryDatabase
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.ConnectionRow
import com.github.frendb.sync.protocol.DeletionDto
import com.github.frendb.sync.protocol.EntityRow
import com.github.frendb.sync.protocol.EntityTypeRow
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.RowSet
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import com.github.frendb.sync.protocol.SyncJson as ProtocolJson

class SyncEngineTest {

    private lateinit var database: AppDatabase
    private lateinit var clock: TestClock
    private lateinit var repository: DataRepository
    private val user = User(name = "test", id = Uuid.random())

    /** Records pushes and serves scripted pulls. */
    private class FakeApi(var pullResponse: PullResponse = PullResponse(cursor = "c1")) : SyncApi {
        val pushes = mutableListOf<PushRequest>()
        val pullCursors = mutableListOf<String?>()
        var accept = true
        var accountName = "alice"
        var failAccount: Exception? = null

        /** Runs while the push is "on the wire", e.g. to make local changes meanwhile. */
        var duringPush: suspend () -> Unit = {}

        override suspend fun account(): AccountResponse {
            failAccount?.let { throw it }
            return AccountResponse(accountName)
        }

        override suspend fun push(request: PushRequest): PushResponse {
            pushes += request
            duringPush()
            return PushResponse(accepted = accept)
        }

        override suspend fun pull(cursor: String?): PullResponse {
            pullCursors += cursor
            return pullResponse
        }
    }

    @BeforeTest
    fun setup() = runTest {
        database = inMemoryDatabase()
        clock = TestClock()
        repository = DataRepository(user, database, MapSettings(), clock)
        repository.ensureReady()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private fun engine() = SyncEngine(database, clientId = "client-1", clock = clock)

    private suspend fun add(name: String, type: String = "Person"): Entity {
        repository.addEntityWithRelations(name, type, null, emptyList())
        clock.advance()
        return database.entityDao().getByName(name).single()
    }

    /** An engine that already did its first sync (so pushes contain only the outbox). */
    private suspend fun syncedEngine(api: FakeApi = FakeApi()): SyncEngine {
        val engine = engine()
        assertIs<SyncResult.Success>(engine.syncNow(api))
        api.pushes.clear()
        api.pullCursors.clear()
        return engine
    }

    private suspend fun outbox() = database.syncOutboxDao().getAll()

    // --- First sync ---

    @Test
    fun theFirstSyncMergesAllLocalRowsIncludingOnesNeverRecorded() = runTest {
        // A row from before the outbox existed (schema 1), and one recorded normally.
        val old = Entity(creatorId = user.id, name = "From v1", type = "Person")
        database.entityDao().insert(old)
        val recorded = add("Recorded")
        val api = FakeApi()

        val result = engine().syncNow(api)

        assertIs<SyncResult.Success>(result)
        val push = api.pushes.single()
        assertEquals("client-1", push.clientId)
        assertNull(push.snapshot, "connecting never replaces the account's data")
        assertEquals(setOf(old.toRow(), recorded.toRow()), push.upserts.entities.toSet())
        assertTrue(push.upserts.entityTypes.any { it.name == "Person" })
        assertEquals(listOf<String?>(null), api.pullCursors)
        assertEquals("true", database.syncStateDao().get(SyncStateKeys.INITIAL_UPLOAD_DONE))
        assertEquals("c1", database.syncStateDao().get(SyncStateKeys.LAST_PULL_CURSOR))
        assertTrue(outbox().isEmpty())
        assertEquals(clock.millis, engine().lastSyncAt.first())
    }

    @Test
    fun theFirstSyncMergesEvenIfAllDataWasReplacedBefore() = runTest {
        repository.loadTestData()
        val api = FakeApi()

        engine().syncNow(api)

        val push = api.pushes.single()
        assertNull(push.snapshot)
        assertTrue(push.upserts.entities.any { it.name == "Alice" })
        assertTrue(outbox().isEmpty())
    }

    @Test
    fun theFirstSyncSendsPendingDeletes() = runTest {
        val gone = add("Gone")
        repository.deleteEntityWithRelations(gone)
        val api = FakeApi()

        engine().syncNow(api)

        val push = api.pushes.single()
        assertEquals(listOf(SyncTable.ENTITY to gone.id.toString()), push.deletions.map { it.table to it.key })
        assertTrue(push.upserts.entities.none { it.id == gone.id })
    }

    // --- Pushing changes ---

    @Test
    fun laterSyncsSendTheLastStateOfEachChangedRowOnce() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        val alice = add("Alice")
        repository.updateEntityWithRelations(alice, "Alice B.", "Person", "d", emptyList(), emptyList(), emptyList())
        val bob = add("Bob")
        repository.deleteEntityWithRelations(bob)
        val deletedAt = outbox().last().createdAt
        assertEquals(4, engine.pendingChanges.first())

        val result = engine.syncNow(api)

        assertEquals(SyncResult.Success(pushed = 4, pulled = 0), result)
        val push = api.pushes.single()
        assertEquals(listOf(database.entityDao().getById(alice.id, user.id)!!.toRow()), push.upserts.entities)
        assertEquals("Alice B.", push.upserts.entities.single().name)
        assertEquals(listOf(DeletionDto(SyncTable.ENTITY, bob.id.toString(), deletedAt)), push.deletions)
        assertEquals(0, engine.pendingChanges.first())
    }

    @Test
    fun aFullReplaceIsPushedAsASnapshot() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        repository.loadTestData()
        val replacedAt = outbox().single().createdAt
        clock.advance()
        add("Extra")

        engine.syncNow(api)

        val push = api.pushes.single()
        val snapshot = assertNotNull(push.snapshot)
        assertEquals(replacedAt, push.snapshotAt)
        assertTrue(snapshot.entities.any { it.name == "Alice" })
        assertTrue(snapshot.entities.any { it.name == "Extra" })
        assertTrue(push.upserts.isEmpty())
    }

    @Test
    fun aRejectedPushKeepsTheOutbox() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        add("Alice")
        api.accept = false

        assertIs<SyncResult.Failed>(engine.syncNow(api))
        assertEquals(1, outbox().size)
        assertTrue(api.pullCursors.isEmpty(), "no pull after a failed push")
    }

    @Test
    fun changesMadeWhilePushingStayQueued() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        add("Alice")
        api.duringPush = { api.duringPush = {}; add("Bob") }

        engine.syncNow(api)

        assertEquals(listOf("Bob"), outbox().map { entityName(it.payload) })
    }

    // --- Applying pulled changes ---

    @Test
    fun pulledRowsReplaceLocalOnesTheServerHasResolved() = runTest {
        val alice = add("Alice")
        val api = FakeApi()
        val engine = syncedEngine(api)
        // Even an older version wins: the server already compared it with everything else.
        api.pullResponse = PullResponse(
            cursor = "c2",
            upserts = RowSet(entities = listOf(alice.toRow().copy(name = "Server's Alice", updatedAt = alice.updatedAt - 10))),
        )

        val result = engine.syncNow(api)

        assertEquals(SyncResult.Success(pushed = 0, pulled = 1), result)
        assertEquals("Server's Alice", database.entityDao().getById(alice.id, user.id)?.name)
        assertTrue(outbox().isEmpty(), "applying remote rows records nothing")
        assertEquals(listOf<String?>("c1"), api.pullCursors)
    }

    @Test
    fun rowsChangedLocallyDuringTheSyncAreNotOverwritten() = runTest {
        val alice = add("Alice")
        val bob = add("Bob")
        val api = FakeApi()
        val engine = syncedEngine(api)
        add("Carol") // something to push
        api.duringPush = {
            repository.updateEntityWithRelations(bob, "Bob (edited meanwhile)", "Person", null, emptyList(), emptyList(), emptyList())
        }
        api.pullResponse = PullResponse(
            cursor = "c2",
            upserts = RowSet(
                entities = listOf(
                    alice.toRow().copy(name = "Alice from server", updatedAt = clock.millis + 5),
                    bob.toRow().copy(name = "Bob from server", updatedAt = clock.millis + 5),
                )
            ),
        )

        engine.syncNow(api)

        assertEquals("Alice from server", database.entityDao().getById(alice.id, user.id)?.name)
        assertEquals("Bob (edited meanwhile)", database.entityDao().getById(bob.id, user.id)?.name)
        assertEquals(1, outbox().size, "the local edit is pushed next time")
    }

    @Test
    fun pulledRowsBringTheirTypeAndCreator() = runTest {
        val remoteUser = Uuid.random()
        val remote = EntityRow(Uuid.random(), remoteUser, "From server", "Club", updatedAt = 5)
        val api = FakeApi(PullResponse(cursor = "c1", upserts = RowSet(entities = listOf(remote))))

        engine().syncNow(api)

        assertEquals("From server", database.entityDao().getById(remote.id, remoteUser)?.name)
        assertNotNull(database.entityTypeDao().getByName("Club"))
        assertNotNull(database.userDao().getById(remoteUser))
    }

    @Test
    fun aPulledConnectionToAMissingEntryIsSkippedWithoutFailing() = runTest {
        val alice = add("Alice")
        val bob = add("Bob")
        val orphan = ConnectionRow(Uuid.random(), user.id, alice.id, Uuid.random(), bob.id, updatedAt = 5)
        val fine = ConnectionRow(Uuid.random(), user.id, alice.id, bob.id, bob.id, updatedAt = 5)
        val api = FakeApi(PullResponse(cursor = "c1", upserts = RowSet(connections = listOf(orphan, fine))))

        val result = engine().syncNow(api)

        assertIs<SyncResult.Success>(result)
        assertEquals(listOf(fine.id), database.connectionDao().getAll().map { it.id })
        assertEquals("c1", database.syncStateDao().get(SyncStateKeys.LAST_PULL_CURSOR))
    }

    @Test
    fun pulledDeletionsAreApplied() = runTest {
        val alice = add("Alice")
        val bob = add("Bob")
        repository.updateEntityWithRelations(
            alice, "Alice", "Person", null,
            listOf(RelationDraft(otherEntityId = bob.id, connectingEntityId = bob.id, details = null)),
            emptyList(), emptyList(),
        )
        repository.addEntityType("Hobby", null)
        repository.addEntityType("Club", null)
        add("Chess", "Club")
        val connection = database.connectionDao().getAll().single()
        val api = FakeApi()
        val engine = syncedEngine(api)
        api.pullResponse = PullResponse(
            cursor = "c2",
            deletions = listOf(
                DeletionDto(SyncTable.CONNECTION, connection.id.toString(), 1),
                DeletionDto(SyncTable.ENTITY, bob.id.toString(), 1),
                DeletionDto(SyncTable.ENTITY_TYPE, "Hobby", 1),
                // Still used here: deleting it would delete "Chess".
                DeletionDto(SyncTable.ENTITY_TYPE, "Club", 1),
            ),
        )

        engine.syncNow(api)

        assertTrue(database.connectionDao().getAll().isEmpty())
        assertNull(database.entityDao().getById(bob.id, user.id))
        assertNotNull(database.entityDao().getById(alice.id, user.id))
        assertNull(database.entityTypeDao().getByName("Hobby"))
        assertNotNull(database.entityTypeDao().getByName("Club"))
    }

    @Test
    fun pulledTypesAreApplied() = runTest {
        val api = FakeApi(PullResponse(cursor = "c1", upserts = RowSet(entityTypes = listOf(EntityTypeRow("Club", "A club", 9)))))

        engine().syncNow(api)

        assertEquals(EntityType("Club", "A club", 9), database.entityTypeDao().getByName("Club"))
    }

    @Test
    fun aFullReplaceDuringTheSyncPostponesThePull() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        add("Alice")
        api.duringPush = { api.duringPush = {}; repository.deleteAllData() }
        api.pullResponse = PullResponse(cursor = "c2", upserts = RowSet(entities = listOf(EntityRow(Uuid.random(), user.id, "Old", "Person"))))

        engine.syncNow(api)

        assertTrue(api.pullCursors.isEmpty())
        assertEquals(0, database.entityDao().count())
        assertEquals("c1", database.syncStateDao().get(SyncStateKeys.LAST_PULL_CURSOR))
        assertEquals(listOf(SyncOperation.FULL_REPLACE), outbox().map { it.operation })
    }

    @Test
    fun resetForgetsTheAccountSoTheNextSyncMergesAgain() = runTest {
        val api = FakeApi()
        val engine = syncedEngine(api)
        add("Alice")

        engine.reset()
        engine.syncNow(api)

        assertNull(api.pushes.single().snapshot)
        assertTrue(api.pushes.single().upserts.entities.any { it.name == "Alice" })
        assertEquals(listOf<String?>(null), api.pullCursors)
    }

    // --- Scheduler: connecting ---

    @Test
    fun connectingChecksTheTokenAndRemembersTheAccount() = runTest {
        val api = FakeApi()
        val settings = SyncSettings(MapSettings())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = SyncScheduler(engine(), settings, scope, apiFactory = { _, _ -> api })

        api.failAccount = SyncUnauthorizedException()
        assertEquals(ConnectResult.Failed(SyncError.Unauthorized), scheduler.connect("example.com", "bad"))
        assertNull(settings.connection.value)

        api.failAccount = null
        assertEquals(ConnectResult.Connected("alice"), scheduler.connect(" example.com ", " token "))
        assertEquals(SyncConnection("https://example.com/", "token", "alice"), settings.connection.value)

        scheduler.disconnect()
        assertNull(settings.connection.value)
        scope.cancel()
    }

    @Test
    fun errorsAreClassifiedForTheUser() {
        assertEquals(SyncError.Unauthorized, SyncUnauthorizedException().toSyncError())
        assertEquals(SyncError.NotAServer, SyncServerException(404, null).toSyncError())
        assertEquals(SyncError.Server(500), SyncServerException(500, "boom").toSyncError())
        assertEquals(SyncError.Unreachable, java.net.ConnectException("refused").toSyncError())
    }

    // --- HTTP ---

    @Test
    fun ktorApiUsesTheV1PathsBelowTheServerUrl() = runTest {
        val requests = mutableListOf<Pair<HttpMethod, String>>()
        val authHeaders = mutableListOf<String?>()
        var pushedBody = ""
        val mock = MockEngine { request ->
            requests += request.method to request.url.encodedPathAndQuery
            authHeaders += request.headers[HttpHeaders.Authorization]
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when {
                request.method == HttpMethod.Post -> {
                    pushedBody = request.body.toByteArray().decodeToString()
                    respond("""{"accepted": true}""", HttpStatusCode.OK, json)
                }
                request.url.encodedPath.endsWith("account") -> respond("""{"name": "alice"}""", HttpStatusCode.OK, json)
                else -> respond("""{"cursor": "next", "upserts": {}, "unknown_field": 1}""", HttpStatusCode.OK, json)
            }
        }
        val client = HttpClient(mock) {
            install(ContentNegotiation) { json(ProtocolJson) }
            defaultRequest {
                url(normalizeServerUrl("https://example.invalid/frendb"))
                bearerAuth("secret")
            }
        }
        val api = KtorSyncApi(client)

        assertEquals("alice", api.account().name)
        assertTrue(api.push(PushRequest(clientId = "client-1")).accepted)
        assertEquals("next", api.pull("abc").cursor)

        assertEquals(
            listOf(
                HttpMethod.Get to "/frendb/api/v1/account",
                HttpMethod.Post to "/frendb/api/v1/sync/push",
                HttpMethod.Get to "/frendb/api/v1/sync/pull?cursor=abc",
            ),
            requests,
        )
        assertTrue(authHeaders.all { it == "Bearer secret" })
        assertTrue(pushedBody.contains("\"client_id\":\"client-1\""))
    }

    @Test
    fun ktorApiReportsAuthAndServerErrors() = runTest {
        var status = HttpStatusCode.Unauthorized
        val mock = MockEngine {
            respond("""{"error": "nope"}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val api = KtorSyncApi(HttpClient(mock) { install(ContentNegotiation) { json(ProtocolJson) } })

        assertFailsWith<SyncUnauthorizedException> { api.pull(null) }
        status = HttpStatusCode.InternalServerError
        val error = assertFailsWith<SyncServerException> { api.pull(null) }
        assertEquals(500, error.status)
    }

    @Test
    fun serverUrlsAreNormalized() {
        assertEquals("https://example.com/", normalizeServerUrl(" example.com "))
        assertEquals("http://10.0.2.2:8080/", normalizeServerUrl("http://10.0.2.2:8080"))
        assertEquals("https://example.com/frendb/", normalizeServerUrl("https://example.com/frendb/"))
    }

    /** The entity name in an outbox payload. */
    private fun entityName(payload: String) = ProtocolJson.decodeFromString(Entity.serializer(), payload).name
}
