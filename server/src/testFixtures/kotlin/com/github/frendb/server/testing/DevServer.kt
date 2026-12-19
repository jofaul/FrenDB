package com.github.frendb.server.testing

import com.github.frendb.server.AccountStore
import com.github.frendb.server.Db
import com.github.frendb.server.ServerConfig
import com.github.frendb.server.createServer
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.io.File

/**
 * `./gradlew :server:runDev`: the sync server for local development, without Docker.
 *
 * Starts an embedded PostgreSQL that keeps its data in `server/build/dev-postgres`, or uses
 * `FRENDB_DB_URL` if set. Creates an account named "dev" (or gives it a new token) and prints
 * what to enter in the app. CORS is open so the web app's dev server can connect.
 */
fun main() {
    val env = ServerConfig.fromEnv()
    val base = env.copy(corsOrigins = env.corsOrigins.ifEmpty { listOf("*") })
    val config = if (System.getenv("FRENDB_DB_URL") != null) {
        base
    } else {
        val dataDir = File("build/dev-postgres").absoluteFile
        val postgres = EmbeddedPostgres.builder()
            .setDataDirectory(dataDir)
            .setCleanDataDirectory(false)
            .start()
        Runtime.getRuntime().addShutdownHook(Thread { postgres.close() })
        base.copy(dbUrl = postgres.getJdbcUrl("postgres", "postgres"), dbUser = "postgres", dbPassword = "postgres")
    }

    val db = Db.connect(config)
    val accounts = AccountStore(db)
    val token = accounts.rotateToken(DEV_ACCOUNT) ?: accounts.create(DEV_ACCOUNT).second

    println(
        """

        FrenDB dev sync server
          Database:  ${config.dbUrl}
          Server:    http://localhost:${config.port}
                     (Android emulator: http://10.0.2.2:${config.port})
          Account:   $DEV_ACCOUNT
          Token:     $token

        """.trimIndent()
    )
    createServer(config, db).start(wait = true)
}

private const val DEV_ACCOUNT = "dev"
