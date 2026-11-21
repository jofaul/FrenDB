package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import kotlin.math.max
import kotlin.random.Random
import kotlin.uuid.Uuid

enum class GraphViewMode {
    WhoKnowsWho, Full
}

enum class NodeType {
    Person, School, Work, Place, Party
}

enum class EdgeType {
    NORMAL, LIGHT
}

data class Node(val id: Uuid, val label: String, val type: String = NodeType.Person.toString())
data class Edge(
    val from: Uuid,
    val to: Uuid,
    val annotation: String? = null,
    val type: EdgeType = EdgeType.NORMAL
)

fun toNodes(entities: List<Entity>, mode: GraphViewMode): List<Node> {
    return when (mode) {
        GraphViewMode.WhoKnowsWho -> entities.filter { it.type == NodeType.Person.toString() }.map {
            Node(id = it.id, label = getLabel(it), type = it.type)
        }
        GraphViewMode.Full -> entities.map {
            Node(id = it.id, label = getLabel(it), type = it.type)
        }
    }
}

fun toEdges(
    entities: List<Entity>, connections: List<Connection>, mode: GraphViewMode
): List<Edge> {
    if (mode == GraphViewMode.Full) {
        return connections.flatMap {
            listOf(
                Edge(it.entityA, it.connectingEntity),
                Edge(it.connectingEntity, it.entityB),
            )
        }
    }

    val idToEntity = entities.associateBy { it.id }

    return connections.mapNotNull {
        val aIsPerson = idToEntity[it.entityA]?.type == NodeType.Person.toString()
        val bIsPerson = idToEntity[it.entityB]?.type == NodeType.Person.toString()
        if (aIsPerson && bIsPerson) {
            Edge(it.entityA, it.entityB)
        } else null
    }
}

fun getLabel(entity: Entity): String = entity.name

fun calculateForceDirectedLayout(
    nodes: List<Node>,
    edges: List<Edge>,
    width: Float = 2000f,
    height: Float = 2000f,
    iterations: Int = 100,
    repulsion: Float = 50000f,
    springLength: Float = 300f,
    springStrength: Float = 0.01f,
    seed: Long = 42L,
): Map<Uuid, Offset> {
    val orderedNodes = nodes.sortedBy { it.id }
    val orderedEdges = edges.sortedWith(compareBy({ it.from }, { it.to }))

    val rand = Random(seed)

    val positions =
        orderedNodes.associate { it.id to Offset(rand.nextFloat() * width, rand.nextFloat() * height) }
            .toMutableMap()

    val velocities = orderedNodes.associate { it.id to Offset.Zero }.toMutableMap()

    repeat(iterations) {
        val forces = mutableMapOf<Uuid, Offset>()
        orderedNodes.forEach { node -> forces[node.id] = Offset.Zero }

        for (i in orderedNodes.indices) {
            for (j in i + 1 until orderedNodes.size) {
                val nodeA = orderedNodes[i]
                val nodeB = orderedNodes[j]
                val posA = positions[nodeA.id]!!
                val posB = positions[nodeB.id]!!
                val delta = posA - posB
                val distance = max(delta.getDistance(), 0.01f)
                val forceMagnitude = repulsion / (distance * distance)
                val direction = delta / distance
                val force = direction * forceMagnitude

                forces[nodeA.id] = forces[nodeA.id]!! + force
                forces[nodeB.id] = forces[nodeB.id]!! - force
            }
        }

        for (edge in orderedEdges) {
            val fromPos = positions[edge.from]!!
            val toPos = positions[edge.to]!!
            val delta = toPos - fromPos
            val distance = max(delta.getDistance(), 0.01f)
            val forceMagnitude = springStrength * (distance - springLength)
            val direction = delta / distance
            val force = direction * forceMagnitude

            forces[edge.from] = forces[edge.from]!! + force
            forces[edge.to] = forces[edge.to]!! - force
        }

        orderedNodes.forEach { node ->
            val id = node.id
            val force = forces[id]!!
            val velocity = (velocities[id]!! + force) * 0.85f
            velocities[id] = velocity
            positions[id] = positions[id]!! + velocity
        }
    }

    return positions
}

// --- Camera fitting helpers ---

/** Minimum scale at which fitting the whole map is still readable. */
const val MIN_FIT_SCALE = 0.15f

/** Maximum node count for which we always try to fit the whole map. */
const val MAX_FIT_NODES = 40

/** Computes scale + offset to fit all given positions into the canvas. */
fun fitToNodes(
    positions: Map<Uuid, Offset>,
    canvasSize: IntSize,
    nodeRadius: Float = 0f,
): Pair<Float, Offset> {
    if (positions.isEmpty() || canvasSize == IntSize.Zero) return Pair(1f, Offset.Zero)

    val minX = positions.values.minOf { it.x } - nodeRadius
    val maxX = positions.values.maxOf { it.x } + nodeRadius
    val minY = positions.values.minOf { it.y } - nodeRadius
    val maxY = positions.values.maxOf { it.y } + nodeRadius

    val bboxW = max(maxX - minX, 1f)
    val bboxH = max(maxY - minY, 1f)
    val scale = minOf(canvasSize.width / bboxW, canvasSize.height / bboxH) * 0.85f
    val centerX = (minX + maxX) / 2f
    val centerY = (minY + maxY) / 2f
    val offset = Offset(
        x = canvasSize.width / 2f - centerX * scale,
        y = canvasSize.height / 2f - centerY * scale,
    )
    return Pair(scale, offset)
}

/** Finds the densest friend group: the node with the highest degree plus its neighbors. */
fun findDensestCluster(nodes: List<Node>, edges: List<Edge>): Set<Uuid> {
    if (nodes.isEmpty()) return emptySet()
    val degree = edges.flatMap { listOf(it.from, it.to) }.groupingBy { it }.eachCount()
    val centerNode = degree.maxByOrNull { it.value }?.key
        ?: return nodes.first().let { setOf(it.id) }
    val cluster = edges
        .filter { it.from == centerNode || it.to == centerNode }
        .flatMap { listOf(it.from, it.to) }
        .toSet()
    return cluster.ifEmpty { setOf(centerNode) }
}
