package com.github.frendb.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import java.io.Closeable
import java.sql.Connection
import javax.sql.DataSource

/** The server's PostgreSQL database: a connection pool plus transaction helpers. */
class Db(val dataSource: DataSource) : Closeable {

    /** Runs [block] in a transaction on the IO dispatcher; commits on success, rolls back on error. */
    suspend fun <T> transaction(
        isolation: Int = Connection.TRANSACTION_READ_COMMITTED,
        readOnly: Boolean = false,
        block: (Connection) -> T,
    ): T = withContext(Dispatchers.IO) { transactionBlocking(isolation, readOnly, block) }

    fun <T> transactionBlocking(
        isolation: Int = Connection.TRANSACTION_READ_COMMITTED,
        readOnly: Boolean = false,
        block: (Connection) -> T,
    ): T = dataSource.connection.use { connection ->
        connection.autoCommit = false
        connection.transactionIsolation = isolation
        connection.isReadOnly = readOnly
        try {
            block(connection).also { connection.commit() }
        } catch (e: Throwable) {
            connection.rollback()
            throw e
        }
    }

    override fun close() {
        (dataSource as? Closeable)?.close()
    }

    companion object {
        /** Connects to the configured database and brings its schema up to date. */
        fun connect(config: ServerConfig): Db {
            val pool = HikariDataSource(
                HikariConfig().apply {
                    jdbcUrl = config.dbUrl
                    username = config.dbUser
                    password = config.dbPassword
                    maximumPoolSize = 10
                    poolName = "frendb"
                }
            )
            migrate(pool)
            return Db(pool)
        }

        /** Applies the migrations in `resources/db/migration`. */
        fun migrate(dataSource: DataSource) {
            Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate()
        }
    }
}
