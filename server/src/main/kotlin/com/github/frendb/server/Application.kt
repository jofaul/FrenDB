package com.github.frendb.server

import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.ErrorResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.SyncJson
import com.github.frendb.sync.protocol.SyncPaths
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import org.slf4j.event.Level

private const val AUTH_TOKEN = "token"

/** The sync API. Used by [main] and by tests (with a test database). */
fun Application.frendbModule(
    accounts: AccountStore,
    sync: SyncStore,
    config: ServerConfig,
) {
    install(CallLogging) {
        level = Level.INFO
        filter { it.request.path() != "/${SyncPaths.HEALTH}" }
    }
    install(ContentNegotiation) { json(SyncJson) }
    install(RequestBodyLimit) { bodyLimit { config.maxBodyBytes } }
    if (config.corsOrigins.isNotEmpty()) {
        install(CORS) {
            if ("*" in config.corsOrigins) {
                anyHost()
            } else {
                val allowed = config.corsOrigins.toSet()
                allowOrigins { it in allowed }
            }
            allowHeader(HttpHeaders.Authorization)
            allowHeader(HttpHeaders.ContentType)
            allowMethod(HttpMethod.Get)
            allowMethod(HttpMethod.Post)
        }
    }
    install(StatusPages) {
        exception<ProtocolException> { call, e -> call.error(HttpStatusCode.BadRequest, e.message) }
        exception<BadRequestException> { call, e -> call.error(HttpStatusCode.BadRequest, e.message) }
        exception<PayloadTooLargeException> { call, _ ->
            call.error(HttpStatusCode.PayloadTooLarge, "Request too large (limit: ${config.maxBodyBytes} bytes)")
        }
        exception<Throwable> { call, e ->
            call.application.environment.log.error("Request failed: ${call.request.path()}", e)
            call.error(HttpStatusCode.InternalServerError, "Internal server error")
        }
    }
    install(Authentication) {
        bearer(AUTH_TOKEN) {
            realm = "frendb"
            authenticate { credential -> accounts.findByToken(credential.token) }
        }
    }

    routing {
        get("/${SyncPaths.HEALTH}") { call.respondText("ok") }

        authenticate(AUTH_TOKEN) {
            get("/${SyncPaths.ACCOUNT}") {
                call.respond(AccountResponse(name = call.account().name))
            }
            post("/${SyncPaths.PUSH}") {
                val request = call.receive<PushRequest>()
                call.respond(sync.push(call.account(), request))
            }
            get("/${SyncPaths.PULL}") {
                call.respond(sync.pull(call.account(), call.request.queryParameters["cursor"]))
            }
        }
    }
}

private fun ApplicationCall.account(): Account = requireNotNull(principal<Account>())

private suspend fun ApplicationCall.error(status: HttpStatusCode, message: String?) {
    respond(status, ErrorResponse(message ?: status.description))
}
