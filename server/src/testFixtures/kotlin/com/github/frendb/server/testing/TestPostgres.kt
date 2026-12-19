package com.github.frendb.server.testing

import com.github.frendb.server.AccountStore
import com.github.frendb.server.Db
import com.github.frendb.server.ServerConfig
import com.github.frendb.server.SyncStore
import com.github.frendb.server.frendbModule
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.testing.ApplicationTestBuilder
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.io.Closeable
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock

/**
 * PostgreSQL for tests. Each [newDatabase] is a fresh, migrated database, so tests don't
 * see each other's data.
 *
 * By default an embedded PostgreSQL (zonky) is started once per test JVM; no Docker or local
 * installation is needed. PostgreSQL refuses to run as root, so where tests run as root (some
 * containers and CI images) point them at an existing server instead:
 * `FRENDB_TEST_DB_URL=jdbc:postgresql://localhost:5432/postgres`, plus `FRENDB_TEST_DB_USER` and
 * `FRENDB_TEST_DB_PASSWORD`. The user needs permission to create databases.
 */
object TestPostgres {
    private val counter = AtomicInteger()
    private val runId = System.currentTimeMillis().toString(36)

    private class Server(val adminUrl: String, val user: String, val password: String) {
        /** The admin URL with its database name replaced. */
        fun urlFor(database: String): String {
            val (base, query) = adminUrl.split('?', limit = 2).let { it[0] to it.getOrNull(1) }
            return base.substringBeforeLast('/') + "/" + database + (query?.let { "?$it" } ?: "")
        }
    }

    private val server: Server by lazy {
        val url = System.getenv("FRENDB_TEST_DB_URL")
        if (url != null) {
            Server(url, System.getenv("FRENDB_TEST_DB_USER") ?: "postgres", System.getenv("FRENDB_TEST_DB_PASSWORD") ?: "")
        } else {
            val embedded = EmbeddedPostgres.builder().start()
            Runtime.getRuntime().addShutdownHook(Thread { embedded.close() })
            Server(embedded.getJdbcUrl("postgres", "postgres"), "postgres", "postgres")
        }
    }

    /** A new empty database with the server schema. Close it to drop it. */
    fun newDatabase(): TestDatabase {
        val name = "frendb_test_${runId}_${counter.incrementAndGet()}"
        admin { it.createStatement().use { st -> st.execute("create database $name") } }
        val pool = HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = server.urlFor(name)
                username = server.user
                password = server.password
                maximumPoolSize = 8
                poolName = name
            }
        )
        Db.migrate(pool)
        return TestDatabase(Db(pool), name)
    }

    internal fun drop(name: String) {
        admin { it.createStatement().use { st -> st.execute("drop database if exists $name with (force)") } }
    }

    /** JDBC settings of the database, e.g. to point a real server at it. */
    fun configFor(database: TestDatabase, base: ServerConfig = ServerConfig()): ServerConfig =
        base.copy(dbUrl = server.urlFor(database.name), dbUser = server.user, dbPassword = server.password)

    private fun admin(block: (java.sql.Connection) -> Unit) {
        DriverManager.getConnection(server.adminUrl, server.user, server.password).use(block)
    }
}

class TestDatabase(val db: Db, val name: String) : Closeable {
    override fun close() {
        db.close()
        TestPostgres.drop(name)
    }
}

/** Installs the real sync API on a Ktor test application, backed by [db]. */
fun ApplicationTestBuilder.frendbTestApplication(
    db: Db,
    clock: Clock = Clock.System,
    config: ServerConfig = ServerConfig(),
) {
    application {
        frendbModule(AccountStore(db), SyncStore(db, clock), config)
    }
}
