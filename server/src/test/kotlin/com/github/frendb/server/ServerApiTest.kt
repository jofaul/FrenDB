package com.github.frendb.server

import com.github.frendb.server.testing.TestDatabase
import com.github.frendb.server.testing.TestPostgres
import com.github.frendb.server.testing.frendbTestApplication
import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.EntityRow
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.RowSet
import com.github.frendb.sync.protocol.SyncJson
import com.github.frendb.sync.protocol.SyncPaths
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.options
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class ServerApiTest {
    private lateinit var database: TestDatabase
    private lateinit var aliceToken: String
    private lateinit var bobToken: String

    @BeforeTest
    fun setup() {
        database = TestPostgres.newDatabase()
        val accounts = AccountStore(database.db)
        aliceToken = accounts.create("alice").second
        bobToken = accounts.create("bob").second
    }

    @AfterTest
    fun tearDown() = database.close()

    private fun api(config: ServerConfig = ServerConfig(), block: suspend ApplicationTestBuilder.(HttpClient) -> Unit) =
        testApplication {
            frendbTestApplication(database.db, config = config)
            val client = createClient { install(ContentNegotiation) { json(SyncJson) } }
            block(client)
        }

    @Test
    fun healthNeedsNoToken() = api { client ->
        assertEquals("ok", client.get("/health").bodyAsText())
    }

    @Test
    fun theApiNeedsAValidToken() = api { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/${SyncPaths.ACCOUNT}").status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/${SyncPaths.PULL}") { bearerAuth("wrong") }.status,
        )
        val account = client.get("/${SyncPaths.ACCOUNT}") { bearerAuth(aliceToken) }
        assertEquals(AccountResponse("alice"), account.body())
    }

    @Test
    fun pushAndPullOverHttpStayWithinTheAccount() = api { client ->
        val alice = EntityRow(id = Uuid.random(), creatorId = Uuid.random(), name = "Alice", type = "Person", updatedAt = 5)

        val pushed: PushResponse = client.post("/${SyncPaths.PUSH}") {
            bearerAuth(aliceToken)
            contentType(ContentType.Application.Json)
            setBody(PushRequest(clientId = "phone", upserts = RowSet(entities = listOf(alice))))
        }.body()
        assertEquals(1, pushed.applied)

        val ownPull: PullResponse = client.get("/${SyncPaths.PULL}") { bearerAuth(aliceToken) }.body()
        assertEquals(listOf(alice), ownPull.upserts.entities)
        val nextPull: PullResponse = client.get("/${SyncPaths.PULL}?cursor=${ownPull.cursor}") { bearerAuth(aliceToken) }.body()
        assertTrue(nextPull.upserts.isEmpty())

        val otherAccount: PullResponse = client.get("/${SyncPaths.PULL}") { bearerAuth(bobToken) }.body()
        assertTrue(otherAccount.upserts.isEmpty())
    }

    @Test
    fun malformedRequestsAreRejectedWith400() = api { client ->
        val badJson = client.post("/${SyncPaths.PUSH}") {
            bearerAuth(aliceToken)
            contentType(ContentType.Application.Json)
            setBody("{ not json")
        }
        assertEquals(HttpStatusCode.BadRequest, badJson.status)

        val badTable = client.post("/${SyncPaths.PUSH}") {
            bearerAuth(aliceToken)
            contentType(ContentType.Application.Json)
            setBody("""{"client_id":"x","deletions":[{"table":"nope","key":"k","deleted_at":1}]}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badTable.status)
        assertTrue(badTable.bodyAsText().contains("Unknown table"))
    }

    @Test
    fun oversizedPushesAreRejected() = api(ServerConfig(maxBodyBytes = 100)) { client ->
        val response = client.post("/${SyncPaths.PUSH}") {
            bearerAuth(aliceToken)
            contentType(ContentType.Application.Json)
            setBody("""{"client_id":"${"x".repeat(200)}"}""")
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, response.status)
    }

    @Test
    fun corsAllowsOnlyConfiguredOrigins() = api(ServerConfig(corsOrigins = listOf("https://app.example.com"))) { client ->
        val allowed = client.options("/${SyncPaths.PULL}") {
            header(HttpHeaders.Origin, "https://app.example.com")
            header(HttpHeaders.AccessControlRequestMethod, "GET")
            header(HttpHeaders.AccessControlRequestHeaders, "authorization")
        }
        assertEquals("https://app.example.com", allowed.headers[HttpHeaders.AccessControlAllowOrigin])

        val other = client.get("/health") { header(HttpHeaders.Origin, "https://evil.example.com") }
        assertEquals(null, other.headers[HttpHeaders.AccessControlAllowOrigin])
    }

    @Test
    fun rotatingATokenLocksOutTheOldOne() = api { client ->
        val newToken = AccountStore(database.db).rotateToken("alice")!!

        assertEquals(HttpStatusCode.Unauthorized, client.get("/${SyncPaths.ACCOUNT}") { bearerAuth(aliceToken) }.status)
        assertEquals(HttpStatusCode.OK, client.get("/${SyncPaths.ACCOUNT}") { bearerAuth(newToken) }.status)
    }
}
