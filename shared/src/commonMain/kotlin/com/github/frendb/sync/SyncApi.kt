package com.github.frendb.sync

import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse

/**
 * The FrenDB sync server's API (see `:syncProtocol` for the wire format and `:server` for the
 * server). [KtorSyncApi] is the HTTP implementation.
 */
interface SyncApi {
    /** The account the token belongs to; used to check a server URL and token. */
    suspend fun account(): AccountResponse

    /** Sends local changes. */
    suspend fun push(request: PushRequest): PushResponse

    /** Fetches what changed on the server since [cursor] (null = everything). */
    suspend fun pull(cursor: String?): PullResponse
}

/** The server did not accept the access token (HTTP 401). */
class SyncUnauthorizedException : Exception("The server did not accept the access token")

/** The server answered with an error status. */
class SyncServerException(val status: Int, message: String?) :
    Exception("Server error (HTTP $status)" + (message?.let { ": $it" } ?: ""))
