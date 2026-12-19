package com.github.frendb.server

import com.github.frendb.sync.protocol.ConnectionRow
import com.github.frendb.sync.protocol.DeletionDto
import com.github.frendb.sync.protocol.EntityRow
import com.github.frendb.sync.protocol.EntityTypeRow
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.RowSet
import com.github.frendb.sync.protocol.SyncTables
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

/** The request breaks the sync protocol (answered with HTTP 400). */
class ProtocolException(message: String) : Exception(message)

/**
 * Stores pushed changes and answers pulls. All conflict rules live here:
 *
 * - **Last-write-wins per row** on `updated_at`. A change is stored only if it is newer than
 *   the server's version; on a tie a delete beats an upsert, and the stored version beats an
 *   incoming upsert.
 * - **A losing change re-stamps the winner** with the push's change number, so the device
 *   that sent it downloads the winner on its next pull.
 * - **Deleted rows stay as tombstones** (`deleted = true`) so every device learns about them.
 * - **Timestamps far in the future** (a wrong device clock) are clamped to the server's time.
 * - **Integrity** after every push: connections whose entries are gone are deleted, and
 *   deleted types that live entries still use come back.
 * - **A snapshot** (full replace) deletes every row it does not contain, unless that row was
 *   changed after the snapshot was taken.
 *
 * Every push runs in one transaction holding the account's row lock, so pushes to one
 * account happen one after another and each gets the next change number (`seq`). A pull
 * returns all rows with a higher `seq` than the device's cursor, read from one consistent
 * snapshot, so no change can be missed whatever the device clocks say.
 */
class SyncStore(
    private val db: Db,
    private val clock: Clock = Clock.System,
) {
    suspend fun push(account: Account, request: PushRequest): PushResponse = db.transaction { c ->
        val seq = nextSeq(c, account.id)
        PushTransaction(c, account.id, seq, clock.now().toEpochMilliseconds()).apply(request)
    }

    suspend fun pull(account: Account, cursor: String?): PullResponse =
        db.transaction(isolation = Connection.TRANSACTION_REPEATABLE_READ, readOnly = true) { c ->
            val lastSeq = c.prepareStatement("select last_seq from account where id = ?").use { st ->
                st.setObject(1, account.id)
                st.executeQuery().use { rs -> rs.next(); rs.getLong(1) }
            }
            // An unknown cursor, or one from the future (the database was restored from a
            // backup), means: send everything.
            val since = cursor?.toLongOrNull()?.takeIf { it in 0..lastSeq } ?: 0L
            val deletions = mutableListOf<DeletionDto>()

            val types = c.query(
                "select name, description, updated_at, deleted from entity_types " +
                    "where account_id = ? and seq > ? order by seq, name",
                account.id, since,
            ) { rs ->
                if (rs.getBoolean("deleted")) {
                    deletions += DeletionDto(SyncTables.ENTITY_TYPE, rs.getString("name"), rs.getLong("updated_at"))
                    null
                } else {
                    EntityTypeRow(rs.getString("name"), rs.getString("description"), rs.getLong("updated_at"))
                }
            }
            val entities = c.query(
                "select id, creator_id, name, type, details, updated_at, deleted from entities " +
                    "where account_id = ? and seq > ? order by seq, id",
                account.id, since,
            ) { rs ->
                if (rs.getBoolean("deleted")) {
                    deletions += DeletionDto(SyncTables.ENTITY, rs.uuid("id").toString(), rs.getLong("updated_at"))
                    null
                } else {
                    EntityRow(
                        id = rs.uuid("id"),
                        creatorId = rs.uuid("creator_id"),
                        name = rs.getString("name"),
                        type = rs.getString("type"),
                        details = rs.getString("details"),
                        updatedAt = rs.getLong("updated_at"),
                    )
                }
            }
            val connections = c.query(
                "select id, creator_id, entity_a, entity_b, connecting_entity, start_date, end_date, details, " +
                    "updated_at, deleted from connections where account_id = ? and seq > ? order by seq, id",
                account.id, since,
            ) { rs ->
                if (rs.getBoolean("deleted")) {
                    deletions += DeletionDto(SyncTables.CONNECTION, rs.uuid("id").toString(), rs.getLong("updated_at"))
                    null
                } else {
                    ConnectionRow(
                        id = rs.uuid("id"),
                        creatorId = rs.uuid("creator_id"),
                        entityA = rs.uuid("entity_a"),
                        entityB = rs.uuid("entity_b"),
                        connectingEntity = rs.uuid("connecting_entity"),
                        startDate = rs.getObject("start_date", LocalDate::class.java)?.toKotlinLocalDate(),
                        endDate = rs.getObject("end_date", LocalDate::class.java)?.toKotlinLocalDate(),
                        details = rs.getString("details"),
                        updatedAt = rs.getLong("updated_at"),
                    )
                }
            }
            PullResponse(
                cursor = lastSeq.toString(),
                serverTime = clock.now().toEpochMilliseconds(),
                upserts = RowSet(entityTypes = types, entities = entities, connections = connections),
                deletions = deletions,
            )
        }

    /** Locks the account row (serializing pushes) and hands out its next change number. */
    private fun nextSeq(c: Connection, accountId: UUID): Long {
        val last = c.prepareStatement("select last_seq from account where id = ? for update").use { st ->
            st.setObject(1, accountId)
            st.executeQuery().use { rs ->
                if (!rs.next()) throw ProtocolException("Unknown account")
                rs.getLong(1)
            }
        }
        val next = last + 1
        c.prepareStatement("update account set last_seq = ? where id = ?").use { st ->
            st.setLong(1, next)
            st.setObject(2, accountId)
            st.executeUpdate()
        }
        return next
    }

    companion object {
        /** Timestamps further ahead of the server's clock than this are clamped to it. */
        const val MAX_CLOCK_AHEAD_MS = 60_000L
    }
}

/** Applies one push inside its transaction. Every row it writes gets [seq]. */
private class PushTransaction(
    private val c: Connection,
    private val accountId: UUID,
    private val seq: Long,
    private val now: Long,
) {
    private var applied = 0
    private var rejected = 0

    fun apply(request: PushRequest): PushResponse {
        request.snapshot?.let { replaceWith(it, request.snapshotAt ?: now) }
        upsertAll(request.upserts)
        request.deletions.forEach(::delete)
        enforceIntegrity()
        return PushResponse(accepted = true, applied = applied, rejected = rejected)
    }

    private fun clamp(timestamp: Long) = if (timestamp > now + SyncStore.MAX_CLOCK_AHEAD_MS) now else timestamp

    private fun upsertAll(rows: RowSet) {
        rows.entityTypes.forEach(::upsert)
        rows.entities.forEach(::upsert)
        rows.connections.forEach(::upsert)
    }

    // --- Upserts: stored only if newer than the server's version ---

    private fun upsert(row: EntityTypeRow) {
        val updatedAt = clamp(row.updatedAt)
        val stored = c.update(
            """
            insert into entity_types (account_id, name, description, updated_at, deleted, seq)
            values (?, ?, ?, ?, false, ?)
            on conflict (account_id, name) do update set
                description = excluded.description, updated_at = excluded.updated_at,
                deleted = false, seq = excluded.seq
            where entity_types.updated_at < excluded.updated_at
            """,
            accountId, row.name, row.description, updatedAt, seq,
        )
        if (stored == 1) {
            applied++
        } else {
            lost(
                "update entity_types set seq = ? where account_id = ? and name = ? " +
                    "and (deleted, updated_at, description) is distinct from (false, ?, ?)",
                seq, accountId, row.name, updatedAt, row.description,
            )
        }
    }

    private fun upsert(row: EntityRow) {
        val updatedAt = clamp(row.updatedAt)
        val id = row.id.toJavaUuid()
        val stored = c.update(
            """
            insert into entities (account_id, id, creator_id, name, type, details, updated_at, deleted, seq)
            values (?, ?, ?, ?, ?, ?, ?, false, ?)
            on conflict (account_id, id) do update set
                creator_id = excluded.creator_id, name = excluded.name, type = excluded.type,
                details = excluded.details, updated_at = excluded.updated_at, deleted = false, seq = excluded.seq
            where entities.updated_at < excluded.updated_at
            """,
            accountId, id, row.creatorId.toJavaUuid(), row.name, row.type, row.details, updatedAt, seq,
        )
        if (stored == 1) {
            applied++
        } else {
            lost(
                "update entities set seq = ? where account_id = ? and id = ? " +
                    "and (deleted, updated_at, creator_id, name, type, details) is distinct from (false, ?, ?, ?, ?, ?)",
                seq, accountId, id, updatedAt, row.creatorId.toJavaUuid(), row.name, row.type, row.details,
            )
        }
    }

    private fun upsert(row: ConnectionRow) {
        val updatedAt = clamp(row.updatedAt)
        val id = row.id.toJavaUuid()
        val start = row.startDate?.toJavaLocalDate()
        val end = row.endDate?.toJavaLocalDate()
        val stored = c.update(
            """
            insert into connections (account_id, id, creator_id, entity_a, entity_b, connecting_entity,
                                     start_date, end_date, details, updated_at, deleted, seq)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, false, ?)
            on conflict (account_id, id) do update set
                creator_id = excluded.creator_id, entity_a = excluded.entity_a, entity_b = excluded.entity_b,
                connecting_entity = excluded.connecting_entity, start_date = excluded.start_date,
                end_date = excluded.end_date, details = excluded.details, updated_at = excluded.updated_at,
                deleted = false, seq = excluded.seq
            where connections.updated_at < excluded.updated_at
            """,
            accountId, id, row.creatorId.toJavaUuid(), row.entityA.toJavaUuid(), row.entityB.toJavaUuid(),
            row.connectingEntity.toJavaUuid(), start, end, row.details, updatedAt, seq,
        )
        if (stored == 1) {
            applied++
        } else {
            lost(
                "update connections set seq = ? where account_id = ? and id = ? and " +
                    "(deleted, updated_at, creator_id, entity_a, entity_b, connecting_entity, start_date, end_date, details) " +
                    "is distinct from (false, ?, ?, ?, ?, ?, ?::date, ?::date, ?)",
                seq, accountId, id, updatedAt, row.creatorId.toJavaUuid(), row.entityA.toJavaUuid(),
                row.entityB.toJavaUuid(), row.connectingEntity.toJavaUuid(), start, end, row.details,
            )
        }
    }

    /**
     * The incoming change lost. If the device's version differs from the stored winner,
     * re-stamp the winner so the device downloads it on its next pull. (An identical replay
     * of an earlier push changes nothing.)
     */
    private fun lost(sql: String, vararg params: Any?) {
        if (c.update(sql, *params) > 0) rejected++
    }

    // --- Deletions: stored if at least as new as the server's version ---

    private fun delete(deletion: DeletionDto) {
        val deletedAt = clamp(deletion.deletedAt)
        val (table, keyColumn, key) = keyOf(deletion)
        val stored = c.update(
            "update $table set deleted = true, updated_at = ?, seq = ? " +
                "where account_id = ? and $keyColumn = ? and updated_at <= ? and not (deleted and updated_at = ?)",
            deletedAt, seq, accountId, key, deletedAt, deletedAt,
        )
        if (stored == 1) {
            applied++
        } else {
            // Edited after the delete elsewhere: the edit wins; send it back to the deleting device.
            // (Unknown rows and identical replays are ignored.)
            lost(
                "update $table set seq = ? where account_id = ? and $keyColumn = ? and updated_at > ?",
                seq, accountId, key, deletedAt,
            )
        }
    }

    private fun keyOf(deletion: DeletionDto): Triple<String, String, Any> = when (deletion.table) {
        SyncTables.ENTITY_TYPE -> Triple("entity_types", "name", deletion.key)
        SyncTables.ENTITY -> Triple("entities", "id", parseUuid(deletion.key))
        SyncTables.CONNECTION -> Triple("connections", "id", parseUuid(deletion.key))
        else -> throw ProtocolException("Unknown table \"${deletion.table}\"")
    }

    private fun parseUuid(key: String): UUID =
        try {
            UUID.fromString(key)
        } catch (e: IllegalArgumentException) {
            throw ProtocolException("Invalid id \"$key\"")
        }

    // --- Full replace ---

    /**
     * Makes the account's data equal to [snapshot]: its rows are upserted (last-write-wins as
     * usual) and every other live row is deleted, unless it was changed after [snapshotAt].
     */
    private fun replaceWith(snapshot: RowSet, snapshotAt: Long) {
        val at = clamp(snapshotAt)
        upsertAll(snapshot)
        deleteAllExcept("entity_types", "name", "text", snapshot.entityTypes.map { it.name }.toTypedArray(), at)
        deleteAllExcept("entities", "id", "uuid", snapshot.entities.map { it.id.toJavaUuid() }.toTypedArray(), at)
        deleteAllExcept("connections", "id", "uuid", snapshot.connections.map { it.id.toJavaUuid() }.toTypedArray(), at)
    }

    private fun deleteAllExcept(table: String, keyColumn: String, sqlType: String, keep: Array<out Any>, at: Long) {
        val keys = c.createArrayOf(sqlType, keep)
        applied += c.update(
            "update $table set deleted = true, updated_at = ?, seq = ? " +
                "where account_id = ? and not deleted and updated_at <= ? and not ($keyColumn = any(?))",
            at, seq, accountId, at, keys,
        )
    }

    // --- Integrity ---

    private fun enforceIntegrity() {
        // A connection needs both people and the connecting entry. Deleting one of them
        // deletes the connection (as the app's database does), also when the connection was
        // added on another device that did not know about the delete yet.
        c.update(
            """
            update connections c set deleted = true, seq = ?,
                updated_at = greatest(c.updated_at, (
                    select max(e.updated_at) from entities e
                    where e.account_id = c.account_id and e.deleted
                      and e.id in (c.entity_a, c.entity_b, c.connecting_entity)))
            where c.account_id = ? and not c.deleted and (
                not exists (select 1 from entities e where e.account_id = c.account_id and e.id = c.entity_a and not e.deleted)
                or not exists (select 1 from entities e where e.account_id = c.account_id and e.id = c.entity_b and not e.deleted)
                or not exists (select 1 from entities e where e.account_id = c.account_id and e.id = c.connecting_entity and not e.deleted))
            """,
            seq, accountId,
        )
        // A type that live entries use cannot be deleted: bring it back.
        c.update(
            """
            update entity_types t set deleted = false, updated_at = t.updated_at + 1, seq = ?
            where t.account_id = ? and t.deleted
              and exists (select 1 from entities e where e.account_id = t.account_id and e.type = t.name and not e.deleted)
            """,
            seq, accountId,
        )
    }
}

// --- Small JDBC helpers ---

private fun PreparedStatement.bind(params: Array<out Any?>) {
    params.forEachIndexed { index, value ->
        val i = index + 1
        when (value) {
            null -> setObject(i, null)
            is String -> setString(i, value)
            is Long -> setLong(i, value)
            is Int -> setInt(i, value)
            else -> setObject(i, value)
        }
    }
}

internal fun Connection.update(sql: String, vararg params: Any?): Int =
    prepareStatement(sql.trimIndent()).use { st ->
        st.bind(params)
        st.executeUpdate()
    }

internal fun <T : Any> Connection.query(sql: String, vararg params: Any?, map: (ResultSet) -> T?): List<T> =
    prepareStatement(sql.trimIndent()).use { st ->
        st.bind(params)
        st.executeQuery().use { rs ->
            buildList { while (rs.next()) map(rs)?.let(::add) }
        }
    }

private fun ResultSet.uuid(column: String): Uuid = getObject(column, UUID::class.java).toKotlinUuid()
