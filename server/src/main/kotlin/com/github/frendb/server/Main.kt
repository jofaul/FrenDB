package com.github.frendb.server

import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import kotlin.system.exitProcess

private const val USAGE = """FrenDB sync server

Usage: frendb-server [command]

Commands:
  serve                  Start the server (default).
  create-account NAME    Create an account and print its access token.
  rotate-token NAME      Replace an account's token (devices must reconnect) and print it.
  list-accounts          List all accounts.
  delete-account NAME    Delete an account and all of its data.

Configuration comes from environment variables: FRENDB_DB_URL, FRENDB_DB_USER,
FRENDB_DB_PASSWORD, PORT, FRENDB_CORS_ORIGINS, FRENDB_MAX_BODY_MB (see .env.example)."""

fun main(args: Array<String>) {
    val command = args.firstOrNull() ?: "serve"
    val config = ServerConfig.fromEnv()
    when (command) {
        "serve" -> {
            val db = Db.connect(config)
            createServer(config, db).start(wait = true)
        }
        "create-account" -> withAccounts(config) { accounts ->
            val (account, token) = accounts.create(argument(args))
            printToken("Created account \"${account.name}\".", token)
        }
        "rotate-token" -> withAccounts(config) { accounts ->
            val name = argument(args)
            val token = accounts.rotateToken(name) ?: fail("No account named \"$name\".")
            printToken("New token for \"$name\". The old token no longer works.", token)
        }
        "list-accounts" -> withAccounts(config) { accounts ->
            val all = accounts.list()
            if (all.isEmpty()) println("No accounts yet. Create one with: frendb-server create-account NAME")
            all.forEach { println("${it.name}\tcreated ${it.createdAt.toLocalDate()}\t${it.lastSeq} pushes") }
        }
        "delete-account" -> withAccounts(config) { accounts ->
            val name = argument(args)
            if (!accounts.delete(name)) fail("No account named \"$name\".")
            println("Deleted account \"$name\" and all of its data.")
        }
        "help", "-h", "--help" -> println(USAGE)
        else -> {
            System.err.println(USAGE)
            exitProcess(2)
        }
    }
}

/** The HTTP server for [config]; [main] starts it, `DevServer` too. */
fun createServer(config: ServerConfig, db: Db): EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration> =
    embeddedServer(Netty, port = config.port, host = config.host) {
        frendbModule(AccountStore(db), SyncStore(db), config)
    }

private fun withAccounts(config: ServerConfig, block: (AccountStore) -> Unit) {
    Db.connect(config).use { db ->
        try {
            block(AccountStore(db))
        } catch (e: IllegalArgumentException) {
            fail(e.message ?: "Invalid input")
        }
    }
}

private fun argument(args: Array<String>): String =
    args.drop(1).joinToString(" ").trim().ifEmpty { fail("Missing account name.\n\n$USAGE") }

private fun printToken(headline: String, token: String) {
    println(headline)
    println()
    println("  Token: $token")
    println()
    println("It is shown only this once. In the app, open Settings -> Sync and enter the")
    println("server URL and this token. Every device using it shares the same data.")
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
