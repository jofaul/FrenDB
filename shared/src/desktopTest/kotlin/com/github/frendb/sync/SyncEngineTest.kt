package com.github.frendb.sync

import com.github.frendb.DataRepository
import com.github.frendb.RelationDraft
import com.github.frendb.TestClock
import com.github.frendb.db.AppDatabase
import com.github.frendb.inMemoryDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class SyncEngineTest {

    private lateinit var database: AppDatabase
    private lateinit var clock: TestClock
    private lateinit var repository: DataRepository
    private val user = User(name = "test", id = Uuid.random())
    private val enabled = SyncConfig(enabled = true, baseUrl = "https://example.invalid", clientId = "client-1")

    /** Records pushes and serves a scripted pull. */
    private class FakeApi(var pullResponse: PullResponse = PullResponse(cursor = "c1")) : SyncApi {
        val pushes = mutableListOf<PushRequest>()
        val pullCursors = mutableListOf<String?>()
        var accept = true

        override suspend fun push(request: PushRequest): PushResponse {
            pushes += request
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

    private fun engine(api: SyncApi, config: SyncConfig = enabled) = SyncEngine(database, api, config, clock)

    @Test
    fun disabledSyncDoesNothing() = runTest {
        repository.addEntityWithRelations("Alice", "Person", null, emptyList())
        val api = FakeApi()

        assertEquals(SyncResult.Disabled, engine(api, SyncConfig.Disabled).syncNow())
        assertTrue(api.pushes.isEmpty())
        assertEquals(1, database.syncOutboxDao().getAll().size)
    }

    @Test
    fun pushSendsPendingChangesAndClearsTheOutbox() = runTest {
        repository.addEntityWithRelations("Alice", "Person", "details", emptyList())
        val alice = database.entityDao().getByName("Alice").single()
        val api = FakeApi()
        val engine = engine(api)
        assertEquals(1, engine.pendingChanges.first())

        val result = engine.syncNow()

        assertEquals(SyncResult.Success(pushed = 1, pulled = 0), result)
        val change = api.pushes.single().changes.single()
        assertEquals(SyncTable.ENTITY, change.table)
        assertEquals(alice.id.toString(), change.key)
        assertEquals(SyncOperation.UPSERT, change.op)
        assertEquals(alice, SyncJson.decodeFromJsonElement(Entity.serializer(), change.row!!))
        assertNull(api.pushes.single().snapshot)
        assertEquals("client-1", api.pushes.single().clientId)
        assertEquals(0, engine.pendingChanges.first())
        assertEquals("c1", database.syncStateDao().get(SyncStateKeys.LAST_PULL_CURSOR))
    }

    @Test
    fun aFullReplaceIsPushedAsASnapshot() = runTest {
        repository.loadTestData()
        repository.addEntityWithRelations("Extra", "Person", null, emptyList())
        val api = FakeApi()

        engine(api).syncNow()

        val push = api.pushes.single()
        val snapshot = assertNotNull(push.snapshot)
        assertTrue(snapshot.entities.any { it.name == "Alice" })
        assertTrue(snapshot.entities.any { it.name == "Extra" })
        // Only the change after the replace is sent individually.
        assertEquals(1, push.changes.size)
    }

    @Test
    fun aRejectedPushKeepsTheOutbox() = runTest {
        repository.addEntityWithRelations("Alice", "Person", null, emptyList())
        val api = FakeApi().apply { accept = false }

        val result = engine(api).syncNow()

        assertIs<SyncResult.Failed>(result)
        assertEquals(1, database.syncOutboxDao().getAll().size)
    }

    @Test
    fun pullAppliesNewerRemoteRowsAndKeepsNewerLocalOnes() = runTest {
        repository.addEntityWithRelations("Local newer", "Person", null, emptyList())
        repository.addEntityWithRelations("Local older", "Person", null, emptyList())
        val newer = database.entityDao().getByName("Local newer").single()
        val older = database.entityDao().getByName("Local older").single()
        val remoteUser = Uuid.random()
        val brandNew = Entity(creatorId = remoteUser, name = "From server", type = "Club", updatedAt = clock.millis)
        val api = FakeApi(
            PullResponse(
                cursor = "c2",
                entityTypes = listOf(EntityType("Club", updatedAt = clock.millis)),
                entities = listOf(
                    newer.copy(name = "Stale remote", updatedAt = newer.updatedAt - 10),
                    older.copy(name = "Remote wins", updatedAt = older.updatedAt + 10),
                    brandNew,
                ),
            )
        )

        val result = engine(api).syncNow()

        assertIs<SyncResult.Success>(result)
        assertEquals("Local newer", database.entityDao().getById(newer.id, user.id)?.name)
        assertEquals("Remote wins", database.entityDao().getById(older.id, user.id)?.name)
        assertEquals("From server", database.entityDao().getById(brandNew.id, remoteUser)?.name)
        assertNotNull(database.userDao().getById(remoteUser), "a placeholder creator row is created")
        assertTrue(database.syncOutboxDao().getAll().isEmpty(), "applying remote rows records nothing")
    }

    @Test
    fun pullAppliesDeletions() = runTest {
        repository.addEntityWithRelations("Alice", "Person", null, emptyList())
        repository.addEntityWithRelations("Bob", "Person", null, emptyList())
        val alice = database.entityDao().getByName("Alice").single()
        val bob = database.entityDao().getByName("Bob").single()
        repository.updateEntityWithRelations(
            alice, "Alice", "Person", null,
            listOf(RelationDraft(otherEntityId = bob.id, connectingEntityId = bob.id, details = null)),
            emptyList(), emptyList(),
        )
        val connection: Connection = database.connectionDao().getAll().single()
        val api = FakeApi(
            PullResponse(
                deletions = listOf(
                    DeletionDto(SyncTable.CONNECTION, connection.id.toString(), deletedAt = clock.millis + 1),
                    // Older than the local edit: ignored.
                    DeletionDto(SyncTable.ENTITY, bob.id.toString(), deletedAt = bob.updatedAt - 1),
                ),
            )
        )

        engine(api).syncNow()

        assertTrue(database.connectionDao().getAll().isEmpty())
        assertNotNull(database.entityDao().getById(bob.id, user.id))
    }

    @Test
    fun ktorApiTalksJsonToTheConfiguredServer() = runTest {
        val requests = mutableListOf<Pair<HttpMethod, String>>()
        var pushedBody = ""
        val mock = MockEngine { request ->
            requests += request.method to request.url.encodedPathAndQuery
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            if (request.method == HttpMethod.Post) {
                pushedBody = request.body.toByteArray().decodeToString()
                respond("""{"accepted": true}""", HttpStatusCode.OK, json)
            } else {
                respond("""{"cursor": "next", "entities": [], "unknown_field": 1}""", HttpStatusCode.OK, json)
            }
        }
        val client = HttpClient(mock) {
            install(ContentNegotiation) { json(SyncJson) }
            defaultRequest { url("https://example.invalid/api/") }
        }
        val api = KtorSyncApi(enabled, client)

        val push = api.push(PushRequest(clientId = "client-1"))
        val pull = api.pull("abc")

        assertTrue(push.accepted)
        assertEquals("next", pull.cursor)
        assertEquals(
            listOf(HttpMethod.Post to "/api/sync/push", HttpMethod.Get to "/api/sync/pull?cursor=abc"),
            requests,
        )
        assertTrue(pushedBody.contains("\"client_id\":\"client-1\""))
    }
}
