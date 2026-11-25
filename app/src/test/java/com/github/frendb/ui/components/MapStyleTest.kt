package com.github.frendb.ui.components

import com.github.frendb.model.Connection
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class MapStyleTest {
    private val user = Uuid.random()
    private fun conn(a: Uuid, b: Uuid, via: Uuid) =
        Connection(creatorId = user, entityA = a, entityB = b, connectingEntity = via)

    @Test
    fun `connected entities count each neighbor once`() {
        val alice = Uuid.random()
        val bob = Uuid.random()
        val carol = Uuid.random()
        val school = Uuid.random()
        val uni = Uuid.random()
        val connections = listOf(
            conn(alice, bob, school),
            conn(alice, bob, uni), // same pair again: Bob still counts once
            conn(carol, alice, school),
            conn(bob, carol, uni), // does not involve Alice
        )
        assertEquals(setOf(bob, carol, school, uni), connectedEntityIds(alice, connections))
        // A place counts everyone who met there.
        assertEquals(setOf(alice, bob, carol), connectedEntityIds(school, connections))
        assertEquals(emptySet<Uuid>(), connectedEntityIds(Uuid.random(), connections))
    }
}
