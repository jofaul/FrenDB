package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import kotlin.math.max
import kotlin.math.min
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

/** On-screen node radius (px) at which labels start being drawn; below it only shapes render. */
const val LABEL_MIN_SCREEN_RADIUS = 10f

/** Minimum on-screen node radius (px) so nodes stay visible when zoomed far out. */
const val MIN_NODE_SCREEN_RADIUS = 13f

/** World-space spacing of the background grid. */
const val GRID_SPACING = 140f

/** Grid alpha at full strength, and the zoom range over which it fades in. */
const val GRID_MAX_ALPHA = 0.05f
const val GRID_FADE_START = 0.25f
const val GRID_FADE_END = 0.7f

/** Node opacity floor: nodes with no connections render at this alpha. */
const val NODE_MIN_ALPHA = 0.2f

/** Connection count (degree) per node id; ids without connections are omitted. */
fun degreesOf(edges: List<Edge>): Map<Uuid, Int> =
    edges.flatMap { listOf(it.from, it.to) }.groupingBy { it }.eachCount()

/**
 * Force-directed layout.
 *
 * Repulsion pushes every pair of nodes apart, springs pull connected nodes
 * toward [springLength], and a cooling schedule damps the movement as
 * iterations advance so the layout settles instead of oscillating.
 *
 * All randomness is derived from [seed] and nodes are processed in id order, so the
 * result is deterministic and invariant to input order. [initialPositions] warm-starts
 * unchanged nodes from a previous layout to avoid big jumps on data edits.
 *
 * The warm start is only used when it is trustworthy: it must cover most nodes and
 * must not already be blown out (nodes scattered far beyond what the springs could
 * produce). Otherwise the layout starts cold, because iterating out of a degenerate
 * state never fully recovers at these force ratios.
 */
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
    initialPositions: Map<Uuid, Offset>? = null,
): Map<Uuid, Offset> {
    if (nodes.isEmpty()) return emptyMap()

    // Trust gate: a partial or degenerate warm start is worse than a cold one.
    val warmPositions = if (initialPositions.isNullOrEmpty()) {
        null
    } else {
        val coverage = nodes.count { initialPositions.containsKey(it.id) }.toFloat() / nodes.size
        val average = initialPositions.values.reduce { acc, o -> acc + o } / initialPositions.size.toFloat()
        val blownOut = initialPositions.values.any {
            (it - average).getDistance() > springLength * 30f
        }
        if (!blownOut && coverage >= 0.75f) initialPositions else null
    }

    val orderedNodes = nodes.sortedBy { it.id }
    val orderedEdges = edges.sortedWith(compareBy({ it.from }, { it.to }))

    val rand = Random(seed)
    val count = orderedNodes.size

    val centerX = width / 2f
    val centerY = height / 2f
    val ringRadius = min(width, height) * 0.35f

    val positions = mutableMapOf<Uuid, Offset>()
    orderedNodes.forEachIndexed { index, node ->
        val initial = warmPositions?.get(node.id)
        if (initial != null) {
            positions[node.id] = initial
        } else {
            val angle = (2.0 * Math.PI * index / count) + rand.nextDouble() * 0.5
            positions[node.id] = Offset(
                x = centerX + (ringRadius * Math.cos(angle)).toFloat(),
                y = centerY + (ringRadius * Math.sin(angle)).toFloat(),
            )
        }
    }

    val velocities = orderedNodes.associate { it.id to Offset.Zero }.toMutableMap()

    repeat(iterations) { iteration ->
        val forces = orderedNodes.associate { it.id to Offset.Zero }.toMutableMap()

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

        // Cooling: movement shrinks smoothly toward the end so positions settle.
        // Displacement is also capped per step so a bad state can never fling
        // nodes across the world faster than the springs can pull them back.
        val temperature = 1f - 0.9f * iteration / iterations
        val maxStep = springLength * 0.25f
        orderedNodes.forEach { node ->
            val id = node.id
            var velocity = (velocities[id]!! + forces[id]!!) * 0.85f
            val speed = velocity.getDistance()
            if (speed > maxStep) velocity = velocity / speed * maxStep
            velocities[id] = velocity
            positions[id] = positions[id]!! + velocity * temperature
        }
    }

    return positions
}

/**
 * Returns the node closest to [worldPoint] within [tolerance] (in world units).
 * Ties resolve to the node later in [nodes], matching the top-most draw order.
 */
fun hitTestNode(
    nodes: List<Node>,
    positions: Map<Uuid, Offset>,
    worldPoint: Offset,
    tolerance: Float,
): Node? {
    var best: Node? = null
    var bestDistanceSq = tolerance * tolerance
    var bestIndex = -1
    nodes.forEachIndexed { index, node ->
        val p = positions[node.id] ?: return@forEachIndexed
        val dx = p.x - worldPoint.x
        val dy = p.y - worldPoint.y
        val distanceSq = dx * dx + dy * dy
        if (distanceSq < bestDistanceSq || (distanceSq == bestDistanceSq && index > bestIndex)) {
            best = node
            bestDistanceSq = distanceSq
            bestIndex = index
        }
    }
    return best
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
    val degree = degreesOf(edges)
    val centerNode = degree.maxByOrNull { it.value }?.key
        ?: return nodes.first().let { setOf(it.id) }
    val cluster = edges
        .filter { it.from == centerNode || it.to == centerNode }
        .flatMap { listOf(it.from, it.to) }
        .toSet()
    return cluster.ifEmpty { setOf(centerNode) }
}

/** Offset that centers the bounding box of [positions] in the canvas at [scale]. */
fun centerCameraOn(positions: Map<Uuid, Offset>, scale: Float, canvasSize: IntSize): Offset {
    if (positions.isEmpty() || scale <= 0f) return Offset.Zero
    val centerX = (positions.values.minOf { it.x } + positions.values.maxOf { it.x }) / 2f
    val centerY = (positions.values.minOf { it.y } + positions.values.maxOf { it.y }) / 2f
    return Offset(
        x = canvasSize.width / 2f - centerX * scale,
        y = canvasSize.height / 2f - centerY * scale,
    )
}
