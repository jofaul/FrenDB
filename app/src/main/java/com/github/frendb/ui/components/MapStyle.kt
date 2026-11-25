package com.github.frendb.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.github.frendb.model.Connection
import kotlin.uuid.Uuid

/**
 * Fixed hue per context type, so "where people met" reads at a glance and is
 * consistent between both map modes. Each type has a lighter tone for dark
 * themes and a deeper one for light themes. Persons use the theme's primary
 * color instead (see MapScreen). Custom types get a stable color from a
 * spare palette.
 */
fun entityTypeColor(type: String, darkTheme: Boolean): Color {
    val (dark, light) = when (type) {
        NodeType.School.toString() -> 0xFF7FD1AE to 0xFF2E7D5B
        NodeType.Work.toString() -> 0xFFF0B86E to 0xFFA86400
        NodeType.Place.toString() -> 0xFF7CC4F2 to 0xFF1F6FB2
        NodeType.Party.toString() -> 0xFFF29AC0 to 0xFFB4386F
        else -> SPARE_TYPE_COLORS[Math.floorMod(type.hashCode(), SPARE_TYPE_COLORS.size)]
    }
    return Color(if (darkTheme) dark else light)
}

private val SPARE_TYPE_COLORS = listOf(
    0xFFC9A6F5 to 0xFF7048B6, // violet
    0xFFE6D36A to 0xFF7D6B00, // olive
    0xFF8FD8D2 to 0xFF00796E, // teal
    0xFFF5A38B to 0xFFB2472A, // coral
)

/** Black or white, whichever reads better on [background]. */
fun contentColorOn(background: Color): Color =
    if (background.luminance() > 0.4f) Color(0xFF1B1B1F) else Color.White

/**
 * What to emphasize when [selected] is picked on the map: every entity that
 * shares a connection with it, and the edges those connections are drawn
 * with in the given [mode]. For a person that is everyone they know and
 * where they met; for a place, everyone who met there.
 */
data class MapHighlight(val nodes: Set<Uuid>, val edges: Set<Pair<Uuid, Uuid>>) {
    fun containsEdge(a: Uuid, b: Uuid): Boolean = (a to b) in edges || (b to a) in edges
}

fun highlightFor(selected: Uuid, connections: List<Connection>, mode: GraphViewMode): MapHighlight {
    val nodes = mutableSetOf(selected)
    val edges = mutableSetOf<Pair<Uuid, Uuid>>()
    connections.forEach { c ->
        if (selected != c.entityA && selected != c.entityB && selected != c.connectingEntity) return@forEach
        nodes += c.entityA
        nodes += c.entityB
        nodes += c.connectingEntity
        if (mode == GraphViewMode.Full) {
            edges += c.entityA to c.connectingEntity
            edges += c.connectingEntity to c.entityB
        } else {
            edges += c.entityA to c.entityB
        }
    }
    return MapHighlight(nodes, edges)
}

/**
 * Every entity that shares a connection with [id]: the other person and the
 * place they met for a person, everyone who met there for a place. Each
 * entity counts once, however many connections link it.
 */
fun connectedEntityIds(id: Uuid, connections: List<Connection>): Set<Uuid> {
    val result = HashSet<Uuid>()
    connections.forEach { c ->
        if (id != c.entityA && id != c.entityB && id != c.connectingEntity) return@forEach
        result += c.entityA
        result += c.entityB
        result += c.connectingEntity
    }
    result -= id
    return result
}
