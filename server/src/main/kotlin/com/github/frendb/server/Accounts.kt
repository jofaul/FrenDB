package com.github.frendb.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

/** An account: one dataset shared by every device that uses its token. */
data class Account(val id: UUID, val name: String)

data class AccountInfo(val name: String, val createdAt: OffsetDateTime, val lastSeq: Long)

/**
 * Accounts and their access tokens. Tokens are random and shown once; only their SHA-256
 * hash is stored, so a database leak does not reveal usable tokens.
 */
class AccountStore(private val db: Db) {

    /** Looks up the account a bearer token belongs to. */
    suspend fun findByToken(token: String): Account? = db.transaction(readOnly = true) { c ->
        c.prepareStatement("select id, name from account where token_hash = ?").use { st ->
            st.setString(1, hashToken(token))
            st.executeQuery().use { rs ->
                if (rs.next()) Account(rs.getObject("id", UUID::class.java), rs.getString("name")) else null
            }
        }
    }

    /** Creates an account and returns it with its token. Fails if the name is taken. */
    fun create(name: String): Pair<Account, String> {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "The account name must not be empty" }
        val token = newToken()
        val account = Account(UUID.randomUUID(), trimmed)
        db.transactionBlocking { c ->
            require(find(c, trimmed) == null) { "An account named \"$trimmed\" already exists" }
            c.prepareStatement("insert into account (id, name, token_hash) values (?, ?, ?)").use { st ->
                st.setObject(1, account.id)
                st.setString(2, account.name)
                st.setString(3, hashToken(token))
                st.executeUpdate()
            }
        }
        return account to token
    }

    /** Replaces the token of [name]; devices using the old token must reconnect. Null if not found. */
    fun rotateToken(name: String): String? {
        val token = newToken()
        val updated = db.transactionBlocking { c ->
            c.prepareStatement("update account set token_hash = ? where name = ?").use { st ->
                st.setString(1, hashToken(token))
                st.setString(2, name.trim())
                st.executeUpdate()
            }
        }
        return token.takeIf { updated == 1 }
    }

    /** Deletes [name] and all of its data. Returns false if there is no such account. */
    fun delete(name: String): Boolean = db.transactionBlocking { c ->
        c.prepareStatement("delete from account where name = ?").use { st ->
            st.setString(1, name.trim())
            st.executeUpdate() == 1
        }
    }

    fun list(): List<AccountInfo> = db.transactionBlocking(readOnly = true) { c ->
        c.prepareStatement("select name, created_at, last_seq from account order by name").use { st ->
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            AccountInfo(
                                name = rs.getString("name"),
                                createdAt = rs.getObject("created_at", OffsetDateTime::class.java),
                                lastSeq = rs.getLong("last_seq"),
                            )
                        )
                    }
                }
            }
        }
    }

    private fun find(c: Connection, name: String): UUID? =
        c.prepareStatement("select id from account where name = ?").use { st ->
            st.setString(1, name)
            st.executeQuery().use { rs -> if (rs.next()) rs.getObject(1, UUID::class.java) else null }
        }

    companion object {
        private val random = SecureRandom()

        /** 32 random bytes, URL-safe Base64 without padding (43 characters). */
        fun newToken(): String {
            val bytes = ByteArray(32).also(random::nextBytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun hashToken(token: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(token.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
