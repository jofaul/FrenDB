package com.github.frendb.server

/** Server settings, read from environment variables (see server/.env.example). */
data class ServerConfig(
    /** JDBC URL of the PostgreSQL database. */
    val dbUrl: String = "jdbc:postgresql://localhost:5432/frendb",
    val dbUser: String = "frendb",
    val dbPassword: String = "",
    val host: String = "0.0.0.0",
    val port: Int = 8080,
    /**
     * Origins allowed to call the API from a browser (the web app), e.g.
     * `https://frendb.example.com`. `*` allows any origin. Empty: no CORS headers.
     */
    val corsOrigins: List<String> = emptyList(),
    /** Largest accepted request body. A full-replace push carries all of an account's data. */
    val maxBodyBytes: Long = 32L * 1024 * 1024,
) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): ServerConfig {
            val defaults = ServerConfig()
            return ServerConfig(
                dbUrl = env["FRENDB_DB_URL"] ?: defaults.dbUrl,
                dbUser = env["FRENDB_DB_USER"] ?: defaults.dbUser,
                dbPassword = env["FRENDB_DB_PASSWORD"] ?: defaults.dbPassword,
                host = env["FRENDB_HOST"] ?: defaults.host,
                port = env["PORT"]?.toIntOrNull() ?: env["FRENDB_PORT"]?.toIntOrNull() ?: defaults.port,
                corsOrigins = env["FRENDB_CORS_ORIGINS"]
                    ?.split(',')
                    ?.map { it.trim().trimEnd('/') }
                    ?.filter { it.isNotEmpty() }
                    ?: defaults.corsOrigins,
                maxBodyBytes = env["FRENDB_MAX_BODY_MB"]?.toLongOrNull()?.let { it * 1024 * 1024 }
                    ?: defaults.maxBodyBytes,
            )
        }
    }
}
