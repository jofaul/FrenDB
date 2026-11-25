package com.github.frendb.backup

import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Everything the user entered, as written to / read from a backup file. */
@Serializable
data class Backup(
    @SerialName("format") val format: String = FORMAT,
    @SerialName("version") val version: Int = VERSION,
    @SerialName("entity_types") val entityTypes: List<EntityType> = emptyList(),
    @SerialName("entities") val entities: List<Entity> = emptyList(),
    @SerialName("connections") val connections: List<Connection> = emptyList(),
) {
    companion object {
        const val FORMAT = "frendb-backup"
        const val VERSION = 1

        val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }

        fun encode(backup: Backup): String = json.encodeToString(serializer(), backup)

        /** Parses [text], throwing [IllegalArgumentException] if it is not a FrenDB backup. */
        fun decode(text: String): Backup {
            val backup = try {
                val root = json.parseToJsonElement(text).jsonObject
                // The format marker has a default for encoding, so check it on the raw JSON.
                require((root["format"] as? JsonPrimitive)?.content == FORMAT) { "Not a FrenDB backup" }
                json.decodeFromJsonElement(serializer(), root)
            } catch (e: Exception) {
                throw IllegalArgumentException("Not a valid FrenDB backup", e)
            }
            require(backup.version <= VERSION) { "Backup was made by a newer app version" }
            return backup
        }
    }
}
