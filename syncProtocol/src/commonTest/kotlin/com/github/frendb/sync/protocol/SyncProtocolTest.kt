package com.github.frendb.sync.protocol

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class SyncProtocolTest {

    @Test
    fun rowsUseSnakeCaseAndRoundTrip() {
        val connection = ConnectionRow(
            id = Uuid.parse("00000000-0000-0000-0000-000000000001"),
            creatorId = Uuid.parse("00000000-0000-0000-0000-000000000002"),
            entityA = Uuid.parse("00000000-0000-0000-0000-000000000003"),
            entityB = Uuid.parse("00000000-0000-0000-0000-000000000004"),
            connectingEntity = Uuid.parse("00000000-0000-0000-0000-000000000005"),
            startDate = LocalDate(2020, 1, 2),
            updatedAt = 42,
        )
        val request = PushRequest(clientId = "c", upserts = RowSet(connections = listOf(connection)))

        val json = SyncJson.encodeToString(PushRequest.serializer(), request)

        assertTrue(json.contains("\"connecting_entity\":\"00000000-0000-0000-0000-000000000005\""), json)
        assertTrue(json.contains("\"start_date\":\"2020-01-02\""), json)
        assertTrue(!json.contains("end_date"), "nulls are left out: $json")
        assertEquals(request, SyncJson.decodeFromString(PushRequest.serializer(), json))
    }

    @Test
    fun unknownFieldsAreIgnored() {
        val pull = SyncJson.decodeFromString(
            PullResponse.serializer(),
            """{"cursor":"7","future_field":true,"upserts":{"entities":[]}}""",
        )
        assertEquals("7", pull.cursor)
        assertTrue(pull.upserts.isEmpty())
    }
}
