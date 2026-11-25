package com.github.frendb.ui.components

import kotlin.math.PI
import androidx.compose.ui.geometry.Offset

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.uuid.Uuid

/**
 * Geometry the layout works with, all in world units. World units are chosen
 * so that a camera scale of 1 shows everything at its natural size; labels are
 * drawn at a constant screen size, so at scale 1 the reserved label space below
 * a node matches the label exactly.
 */
data class LayoutStyle(
    /** Target length of an edge between two low-degree nodes. */
    val edgeLength: Float = 260f,
    /** Radius of a node with a single connection; hubs grow from this. */
    val nodeRadius: Float = 50f,
    /** Gap between the bottom of a node and the top of its label. */
    val labelGap: Float = 10f,
    /** Height of a label chip. */
    val labelHeight: Float = 48f,
    /** Minimum free space kept between any two node+label boxes. */
    val nodePadding: Float = 24f,
    /** Free space kept between separate friend groups. */
    val componentGap: Float = 220f,
    /** Width / height of the viewport, used to orient and pack groups. */
    val aspectRatio: Float = 1f,
)

/** Hubs are drawn slightly larger, so the important nodes stand out. */
fun nodeRadiusFor(degree: Int, base: Float): Float =
    base * (1f + 0.14f * (sqrt(degree.coerceAtLeast(1).toFloat()) - 1f)).coerceAtMost(1.6f)

/**
 * Readable map layout:
 *
 * 1. The graph is split into connected components (friend groups), each laid
 *    out on its own, so separate groups never interleave.
 * 2. Every component is laid out by stress majorization: nodes are placed so
 *    that their on-screen distance matches their graph-theoretic distance.
 *    Unlike a spring-electric simulation this has no tuning-sensitive force
 *    balance and reliably untangles groups, producing far fewer edge crossings.
 *    Edges touching high-degree hubs are a bit longer, so hubs get room for
 *    their spokes.
 * 3. Each component is rotated so its long axis follows the viewport, then
 *    node+label boxes are pushed apart until no label overlaps another node.
 * 4. Components are packed row by row (largest first) into a block with the
 *    viewport's aspect ratio, so the fitted map uses the screen well instead
 *    of leaving big empty gaps. Nodes without any connection are collected in
 *    a tidy grid at the end.
 *
 * The result is deterministic and independent of the input order. When
 * [initialPositions] cover most of a component, they seed it, so data edits
 * don't reshuffle the map.
 */
fun calculateMapLayout(
    nodes: List<Node>,
    edges: List<Edge>,
    style: LayoutStyle = LayoutStyle(),
    labelWidths: Map<Uuid, Float> = emptyMap(),
    initialPositions: Map<Uuid, Offset>? = null,
): Map<Uuid, Offset> {
    if (nodes.isEmpty()) return emptyMap()

    val nodeIds = nodes.map { it.id }.toHashSet()
    val neighbors = HashMap<Uuid, MutableSet<Uuid>>()
    edges.forEach { edge ->
        if (edge.from == edge.to) return@forEach
        if (edge.from !in nodeIds || edge.to !in nodeIds) return@forEach
        neighbors.getOrPut(edge.from) { HashSet() }.add(edge.to)
        neighbors.getOrPut(edge.to) { HashSet() }.add(edge.from)
    }
    val degree = { id: Uuid -> neighbors[id]?.size ?: 0 }

    val boxOf = { id: Uuid -> nodeBox(id, degree(id), style, labelWidths) }

    val components = connectedComponents(nodes, edges)
    val groups = mutableListOf<PlacedGroup>()
    val isolated = mutableListOf<Uuid>()

    components.forEach { component ->
        if (component.size == 1) {
            isolated += component[0].id
            return@forEach
        }
        val ids = component.map { it.id }.sorted()
        val positions = layoutComponent(ids, neighbors, degree, style, initialPositions)
        if (!alignTo(ids, positions, initialPositions)) {
            orient(ids, positions, degree, style.aspectRatio)
        }
        val index = ids.withIndex().associate { it.value to it.index }
        // Sorted: hash set iteration order can depend on insertion order, and the
        // edge order slightly changes the clean-up below.
        val localEdges = ids.indices.flatMap { i ->
            (neighbors[ids[i]] ?: emptySet()).mapNotNull { other -> index[other]?.takeIf { it > i } }
                .sorted()
                .map { i to it }
        }
        repeat(3) {
            clearEdgesFromNodes(ids, positions, localEdges, degree, style)
            removeOverlaps(ids, positions, boxOf, style.nodePadding)
        }
        groups += PlacedGroup.of(ids, positions, boxOf)
    }

    if (isolated.isNotEmpty()) {
        groups += isolatedGrid(isolated.sorted(), boxOf, style)
    }

    return packGroups(groups, style)
}

// --- Node boxes ---

/** Axis-aligned extent of a node including its label, relative to the node center. */
internal data class NodeBox(val left: Float, val top: Float, val right: Float, val bottom: Float)

private fun nodeBox(id: Uuid, degree: Int, style: LayoutStyle, labelWidths: Map<Uuid, Float>): NodeBox {
    val r = nodeRadiusFor(degree, style.nodeRadius)
    val labelHalf = (labelWidths[id] ?: (style.nodeRadius * 3f)) / 2f
    val halfW = max(r, labelHalf)
    return NodeBox(
        left = -halfW,
        top = -r,
        right = halfW,
        bottom = r + style.labelGap + style.labelHeight,
    )
}

// --- Stress majorization per component ---

private fun layoutComponent(
    ids: List<Uuid>,
    neighbors: Map<Uuid, Set<Uuid>>,
    degree: (Uuid) -> Int,
    style: LayoutStyle,
    initialPositions: Map<Uuid, Offset>?,
): Array<DoubleArray> {
    val n = ids.size
    val index = ids.withIndex().associate { it.value to it.index }
    val unit = style.edgeLength.toDouble()

    // Edge lengths: spokes around hubs are longer so their many neighbors
    // have room on the circle around them.
    val adjacency = Array(n) { i ->
        val id = ids[i]
        (neighbors[id] ?: emptySet()).mapNotNull { other ->
            val j = index[other] ?: return@mapNotNull null
            val stretch = 1.0 + 0.18 * (sqrt(degree(id).toDouble()) + sqrt(degree(other).toDouble()) - 2.0)
            j to unit * stretch
        }.sortedBy { it.first }
    }

    val dist = allPairsShortestPaths(adjacency)

    fun refine(start: Array<DoubleArray>, anchors: Array<DoubleArray?>? = null): Array<DoubleArray> {
        stressMajorization(start, dist, iterations = 400, tolerance = unit * 1e-4, anchors = anchors)
        // Nodes held at their previous spot must not be relocated or swapped
        // away from it, or a re-layout after an edit makes the map jump.
        reduceCrossings(adjacency, start, unit, movable = anchors?.let { a -> BooleanArray(n) { a[it] == null } })
        return start
    }

    // A previous layout is kept as the only candidate, and nodes that were
    // already on the map are gently held at their old spots, so edits change
    // the picture locally instead of reshuffling it.
    warmStart(ids, adjacency, initialPositions, unit)?.let { start ->
        val anchors = Array(n) { i -> initialPositions?.get(ids[i])?.let { doubleArrayOf(it.x.toDouble(), it.y.toDouble()) } }
        return refine(start, anchors)
    }

    // Cold start: stress has local minima, so for small groups try a few
    // deterministic starts and keep the one with the fewest crossings.
    val starts = buildList {
        add(classicalMds(dist, unit))
        if (n <= MAX_NODES_FOR_RESTARTS) {
            val random = kotlin.random.Random(n * 7919L + adjacency.sumOf { it.size })
            repeat(LAYOUT_RESTARTS) {
                add(Array(n) { doubleArrayOf(random.nextDouble() * unit * n, random.nextDouble() * unit * n) })
            }
        }
    }
    return starts
        .map { refine(it) }
        .minWith(compareBy<Array<DoubleArray>>({ countCrossings(adjacency, it) }, { stress(it, dist) }))
}

private const val MAX_NODES_FOR_RESTARTS = 40

/** How strongly warm-started nodes stick to their previous positions. */
private const val ANCHOR_STRENGTH = 2.0
private const val LAYOUT_RESTARTS = 8

private fun stress(positions: Array<DoubleArray>, dist: Array<DoubleArray>): Double {
    var total = 0.0
    for (i in positions.indices) for (j in i + 1 until positions.size) {
        val d = dist[i][j]
        if (d.isInfinite() || d <= 0.0) continue
        val dx = positions[i][0] - positions[j][0]
        val dy = positions[i][1] - positions[j][1]
        val diff = sqrt(dx * dx + dy * dy) - d
        total += diff * diff / (d * d)
    }
    return total
}

private fun countCrossings(adjacency: Array<List<Pair<Int, Double>>>, positions: Array<DoubleArray>): Int {
    val edges = mutableListOf<IntArray>()
    adjacency.forEachIndexed { u, list -> list.forEach { (v, _) -> if (u < v) edges += intArrayOf(u, v) } }
    var count = 0
    for (i in edges.indices) for (j in i + 1 until edges.size) {
        val e = edges[i]
        val f = edges[j]
        if (e[0] == f[0] || e[0] == f[1] || e[1] == f[0] || e[1] == f[1]) continue
        if (segmentsIntersect(positions[e[0]], positions[e[1]], positions[f[0]], positions[f[1]])) count++
    }
    return count
}

private fun allPairsShortestPaths(adjacency: Array<List<Pair<Int, Double>>>): Array<DoubleArray> {
    val n = adjacency.size
    return Array(n) { source ->
        val d = DoubleArray(n) { Double.POSITIVE_INFINITY }
        d[source] = 0.0
        val queue = MinHeap<Pair<Double, Int>>(compareBy({ it.first }, { it.second }))
        queue.add(0.0 to source)
        while (queue.isNotEmpty()) {
            val (du, u) = queue.poll()
            if (du > d[u]) continue
            adjacency[u].forEach { (v, w) ->
                val alt = du + w
                if (alt < d[v]) {
                    d[v] = alt
                    queue.add(alt to v)
                }
            }
        }
        d
    }
}

/**
 * Seeds a component from previous positions when they cover most of it.
 * Missing nodes start next to their already-placed neighbors.
 */
private fun warmStart(
    ids: List<Uuid>,
    adjacency: Array<List<Pair<Int, Double>>>,
    initialPositions: Map<Uuid, Offset>?,
    unit: Double,
): Array<DoubleArray>? {
    if (initialPositions.isNullOrEmpty()) return null
    val known = ids.count { initialPositions.containsKey(it) }
    if (known < 2 || known < ids.size * 0.75) return null

    val positions = Array(ids.size) { DoubleArray(2) }
    val placed = BooleanArray(ids.size)
    ids.forEachIndexed { i, id ->
        initialPositions[id]?.let {
            positions[i][0] = it.x.toDouble()
            positions[i][1] = it.y.toDouble()
            placed[i] = true
        }
    }
    // A degenerate seed (everything stacked) is worse than a cold start.
    val spread = (0 until ids.size).filter { placed[it] }.let { list ->
        list.maxOf { positions[it][0] } - list.minOf { positions[it][0] } +
            list.maxOf { positions[it][1] } - list.minOf { positions[it][1] }
    }
    if (spread < unit * 0.1) return null

    val cx = (0 until ids.size).filter { placed[it] }.map { positions[it][0] }.average()
    val cy = (0 until ids.size).filter { placed[it] }.map { positions[it][1] }.average()
    // Place missing nodes in passes so chains of new nodes still find a neighbor.
    repeat(ids.size) {
        var progress = false
        for (i in ids.indices) {
            if (placed[i]) continue
            val anchors = adjacency[i].map { it.first }.filter { placed[it] }
            if (anchors.isEmpty()) continue
            val ax = anchors.map { positions[it][0] }.average()
            val ay = anchors.map { positions[it][1] }.average()
            val angle = goldenAngle(i)
            positions[i][0] = ax + unit * 0.5 * cos(angle)
            positions[i][1] = ay + unit * 0.5 * sin(angle)
            placed[i] = true
            progress = true
        }
        if (!progress) return@repeat
    }
    for (i in ids.indices) {
        if (placed[i]) continue
        val angle = goldenAngle(i)
        positions[i][0] = cx + unit * cos(angle)
        positions[i][1] = cy + unit * sin(angle)
    }
    return positions
}

private fun goldenAngle(i: Int): Double = i * 2.399963229728653

/**
 * Classical (Torgerson) MDS: the top two eigenvectors of the double-centered
 * squared distance matrix give a globally sensible starting shape, so the
 * stress iteration only has to refine it instead of untangling a random start.
 */
private fun classicalMds(dist: Array<DoubleArray>, unit: Double): Array<DoubleArray> {
    val n = dist.size
    if (n == 2) {
        val d = dist[0][1]
        return arrayOf(doubleArrayOf(-d / 2, 0.0), doubleArrayOf(d / 2, 0.0))
    }

    val b = Array(n) { i -> DoubleArray(n) { j -> dist[i][j] * dist[i][j] } }
    val rowMean = DoubleArray(n) { i -> b[i].average() }
    val total = rowMean.average()
    for (i in 0 until n) {
        for (j in 0 until n) {
            b[i][j] = -0.5 * (b[i][j] - rowMean[i] - rowMean[j] + total)
        }
    }

    val vectors = mutableListOf<DoubleArray>()
    val values = mutableListOf<Double>()
    repeat(2) { k ->
        var v = DoubleArray(n) { i -> sin((i + 1) * (k + 1.3)) + 0.5 * cos(i * 0.7 + k) }
        var lambda = 0.0
        repeat(300) {
            // Deflate previously found eigenvectors.
            vectors.forEach { u ->
                val dot = v.indices.sumOf { v[it] * u[it] }
                for (i in 0 until n) v[i] -= dot * u[i]
            }
            val next = DoubleArray(n)
            for (i in 0 until n) {
                var s = 0.0
                val row = b[i]
                for (j in 0 until n) s += row[j] * v[j]
                next[i] = s
            }
            val norm = sqrt(next.sumOf { it * it })
            if (norm < 1e-12) return@repeat
            lambda = norm
            v = DoubleArray(n) { next[it] / norm }
        }
        vectors += v
        values += lambda
    }

    return Array(n) { i ->
        val x = vectors[0][i] * sqrt(max(values[0], 0.0))
        // A tiny deterministic second-axis nudge: if the graph is a path, the
        // MDS start is collinear and stress iteration would stay on that line.
        val y = vectors[1][i] * sqrt(max(values[1], 0.0)) + unit * 0.05 * sin(goldenAngle(i))
        doubleArrayOf(x, y)
    }
}

/**
 * Localized stress majorization (Gansner, Koren & North): each node moves to
 * the weighted average of where every other node "wants" it to be, with
 * weights 1/d² so the local structure dominates. Monotonically reduces stress.
 */
private fun stressMajorization(
    positions: Array<DoubleArray>,
    dist: Array<DoubleArray>,
    iterations: Int,
    tolerance: Double,
    anchors: Array<DoubleArray?>? = null,
) {
    val n = positions.size
    if (n < 2) return
    repeat(iterations) {
        var maxMove = 0.0
        for (i in 0 until n) {
            var sumW = 0.0
            var nx = 0.0
            var ny = 0.0
            val xi = positions[i][0]
            val yi = positions[i][1]
            for (j in 0 until n) {
                if (i == j) continue
                val d = dist[i][j]
                if (d.isInfinite() || d <= 0.0) continue
                val w = 1.0 / (d * d)
                val dx = xi - positions[j][0]
                val dy = yi - positions[j][1]
                var len = sqrt(dx * dx + dy * dy)
                val ux: Double
                val uy: Double
                if (len < 1e-9) {
                    val a = goldenAngle(i * 31 + j)
                    ux = cos(a); uy = sin(a); len = 1.0
                } else {
                    ux = dx / len; uy = dy / len
                }
                nx += w * (positions[j][0] + d * ux)
                ny += w * (positions[j][1] + d * uy)
                sumW += w
            }
            if (sumW == 0.0) continue
            val anchor = anchors?.get(i)
            if (anchor != null) {
                // Pull toward the previous position, proportional to how
                // strongly the node is tied to the rest of the layout.
                val a = sumW * ANCHOR_STRENGTH
                nx += a * anchor[0]
                ny += a * anchor[1]
                sumW += a
            }
            nx /= sumW
            ny /= sumW
            maxMove = max(maxMove, abs(nx - xi) + abs(ny - yi))
            positions[i][0] = nx
            positions[i][1] = ny
        }
        if (maxMove < tolerance) return
    }
}

// --- Crossing reduction ---

/** Above this many edges the swap search is skipped to keep layout fast. */
private const val MAX_EDGES_FOR_CROSSING_REDUCTION = 400

/**
 * Stress layouts are good globally but can leave a few avoidable crossings,
 * typically two nodes that ended up on the "wrong" side of each other. This
 * greedily swaps node positions whenever that strictly reduces the number of
 * crossings without making the attached edges much longer. Since nodes only
 * trade places, the spacing produced by the stress layout is preserved.
 */
private fun reduceCrossings(
    adjacency: Array<List<Pair<Int, Double>>>,
    positions: Array<DoubleArray>,
    unit: Double,
    movable: BooleanArray? = null,
) {
    val n = positions.size
    fun canMove(i: Int) = movable == null || movable[i]
    val edges = mutableListOf<IntArray>()
    adjacency.forEachIndexed { u, list -> list.forEach { (v, _) -> if (u < v) edges += intArrayOf(u, v) } }
    if (edges.size < 2 || edges.size > MAX_EDGES_FOR_CROSSING_REDUCTION) return
    val incident = Array(n) { mutableListOf<Int>() }
    edges.forEachIndexed { e, (u, v) -> incident[u] += e; incident[v] += e }

    fun crosses(e: IntArray, f: IntArray): Boolean {
        if (e[0] == f[0] || e[0] == f[1] || e[1] == f[0] || e[1] == f[1]) return false
        return segmentsIntersect(positions[e[0]], positions[e[1]], positions[f[0]], positions[f[1]])
    }

    // Crossings and length of all edges touching a or b.
    fun localCost(a: Int, b: Int): Pair<Int, Double> {
        val touched = (incident[a] + incident[b]).distinct()
        var crossings = 0
        var length = 0.0
        touched.forEach { ei ->
            val e = edges[ei]
            val dx = positions[e[0]][0] - positions[e[1]][0]
            val dy = positions[e[0]][1] - positions[e[1]][1]
            length += sqrt(dx * dx + dy * dy)
            edges.forEachIndexed { fi, f ->
                if (fi != ei && (fi !in touched || fi > ei) && crosses(e, f)) crossings++
            }
        }
        return crossings to length
    }

    fun swap(a: Int, b: Int) {
        val t = positions[a]
        positions[a] = positions[b]
        positions[b] = t
    }

    // Moving a node is only allowed where it keeps clear of everyone else.
    fun hasRoom(a: Int, x: Double, y: Double): Boolean = (0 until n).none { o ->
        o != a && (positions[o][0] - x).let { it * it } + (positions[o][1] - y).let { it * it } < unit * unit * 0.36
    }

    repeat(4) {
        var improved = false
        // 1. Relocate: try spots on a circle around the node's neighbors.
        for (a in 0 until n) {
            if (!canMove(a)) continue
            val (before, lenBefore) = localCost(a, a)
            if (before == 0) continue
            val nbrs = adjacency[a].map { it.first }
            val cx = nbrs.sumOf { positions[it][0] } / nbrs.size
            val cy = nbrs.sumOf { positions[it][1] } / nbrs.size
            val radius = adjacency[a].sumOf { it.second } / nbrs.size * if (nbrs.size == 1) 1.0 else 0.6
            val ox = positions[a][0]
            val oy = positions[a][1]
            var best = before
            var bestX = ox
            var bestY = oy
            for (k in 0 until 24) {
                val angle = 2 * PI * k / 24
                val x = cx + radius * cos(angle)
                val y = cy + radius * sin(angle)
                if (!hasRoom(a, x, y)) continue
                positions[a] = doubleArrayOf(x, y)
                val (after, lenAfter) = localCost(a, a)
                if (after < best && lenAfter <= lenBefore * 1.5) {
                    best = after; bestX = x; bestY = y
                }
            }
            positions[a] = doubleArrayOf(bestX, bestY)
            if (best < before) improved = true
        }
        // 2. Swap: two nodes on the "wrong" side of each other trade places.
        for (a in 0 until n) {
            if (!canMove(a)) continue
            for (b in a + 1 until n) {
                if (!canMove(b)) continue
                // Only nearby nodes: distant swaps stretch edges anyway.
                val dx = positions[a][0] - positions[b][0]
                val dy = positions[a][1] - positions[b][1]
                if (dx * dx + dy * dy > unit * unit * 4) continue
                val (before, lenBefore) = localCost(a, b)
                if (before == 0) continue
                swap(a, b)
                val (after, lenAfter) = localCost(a, b)
                if (after < before && lenAfter <= lenBefore * 1.2) {
                    improved = true
                } else {
                    swap(a, b)
                }
            }
        }
        if (!improved) return
    }
}

private fun segmentsIntersect(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray): Boolean {
    fun orient(p: DoubleArray, q: DoubleArray, r: DoubleArray): Double =
        (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
    val o1 = orient(a, b, c)
    val o2 = orient(a, b, d)
    val o3 = orient(c, d, a)
    val o4 = orient(c, d, b)
    return o1 * o2 < 0 && o3 * o4 < 0
}

// --- Orientation and overlap removal ---

/**
 * Rotates a component so its long axis follows the viewport (vertical on a
 * portrait phone), and mirrors it so the best-connected node ends up on the
 * top/left. Both make the result independent of the solver's arbitrary
 * rotation, so the same data always looks the same.
 */
private fun orient(
    ids: List<Uuid>,
    positions: Array<DoubleArray>,
    degree: (Uuid) -> Int,
    aspectRatio: Float,
) {
    val n = positions.size
    val cx = positions.sumOf { it[0] } / n
    val cy = positions.sumOf { it[1] } / n
    var sxx = 0.0; var syy = 0.0; var sxy = 0.0
    positions.forEach {
        val dx = it[0] - cx
        val dy = it[1] - cy
        sxx += dx * dx; syy += dy * dy; sxy += dx * dy
    }
    val principal = 0.5 * atan2(2 * sxy, sxx - syy)
    val target = if (aspectRatio < 1f) PI / 2 else 0.0
    val rot = target - principal
    val c = cos(rot)
    val s = sin(rot)
    positions.forEach {
        val dx = it[0] - cx
        val dy = it[1] - cy
        it[0] = dx * c - dy * s
        it[1] = dx * s + dy * c
    }

    val hub = ids.indices.maxWith(compareBy<Int> { degree(ids[it]) }.thenByDescending { ids[it] })
    if (positions[hub][0] > 1e-6) positions.forEach { it[0] = -it[0] }
    if (positions[hub][1] > 1e-6) positions.forEach { it[1] = -it[1] }
}

/**
 * Rotates (and if that fits better, mirrors) a component to match its
 * previous positions, so a re-layout after an edit keeps the familiar picture
 * instead of coming back flipped. Returns false when there is too little
 * previous data to align to.
 */
private fun alignTo(ids: List<Uuid>, positions: Array<DoubleArray>, reference: Map<Uuid, Offset>?): Boolean {
    if (reference.isNullOrEmpty()) return false
    val matched = ids.indices.filter { reference.containsKey(ids[it]) }
    if (matched.size < 2 || matched.size < ids.size * 0.75) return false

    val cx = matched.sumOf { positions[it][0] } / matched.size
    val cy = matched.sumOf { positions[it][1] } / matched.size
    val rx = matched.sumOf { reference.getValue(ids[it]).x.toDouble() } / matched.size
    val ry = matched.sumOf { reference.getValue(ids[it]).y.toDouble() } / matched.size

    // Best rotation for each handedness (2D Procrustes), keep the closer fit.
    fun fit(mirror: Double): Pair<Double, Double> {
        var dot = 0.0
        var cross = 0.0
        matched.forEach { i ->
            val x = (positions[i][0] - cx) * mirror
            val y = positions[i][1] - cy
            val ref = reference.getValue(ids[i])
            val u = ref.x - rx
            val v = ref.y - ry
            dot += x * u + y * v
            cross += x * v - y * u
        }
        val angle = atan2(cross, dot)
        return angle to sqrt(dot * dot + cross * cross)
    }
    val (angle, score) = fit(1.0)
    val (mirroredAngle, mirroredScore) = fit(-1.0)
    val mirror = if (mirroredScore > score) -1.0 else 1.0
    val rot = if (mirror < 0) mirroredAngle else angle
    val c = cos(rot)
    val s = sin(rot)
    positions.forEach {
        val x = (it[0] - cx) * mirror
        val y = it[1] - cy
        it[0] = x * c - y * s
        it[1] = x * s + y * c
    }
    return true
}

/**
 * Pushes node+label boxes apart until none overlap, moving each pair along the
 * axis that needs the smaller correction. Converges in a few passes for the
 * mild overlaps left after the stress layout.
 */
private fun removeOverlaps(
    ids: List<Uuid>,
    positions: Array<DoubleArray>,
    boxOf: (Uuid) -> NodeBox,
    padding: Float,
) {
    val n = ids.size
    val boxes = ids.map(boxOf)
    val pad = padding / 2.0
    repeat(200) {
        var moved = false
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val a = boxes[i]
                val b = boxes[j]
                val aL = positions[i][0] + a.left - pad
                val aR = positions[i][0] + a.right + pad
                val aT = positions[i][1] + a.top - pad
                val aB = positions[i][1] + a.bottom + pad
                val bL = positions[j][0] + b.left - pad
                val bR = positions[j][0] + b.right + pad
                val bT = positions[j][1] + b.top - pad
                val bB = positions[j][1] + b.bottom + pad
                val overlapX = min(aR, bR) - max(aL, bL)
                val overlapY = min(aB, bB) - max(aT, bT)
                if (overlapX <= 0 || overlapY <= 0) continue
                moved = true
                if (overlapX < overlapY) {
                    val dir = if ((aL + aR) <= (bL + bR)) -1.0 else 1.0
                    val shift = overlapX / 2 + 0.5
                    positions[i][0] += dir * shift
                    positions[j][0] -= dir * shift
                } else {
                    val dir = if ((aT + aB) <= (bT + bB)) -1.0 else 1.0
                    val shift = overlapY / 2 + 0.5
                    positions[i][1] += dir * shift
                    positions[j][1] -= dir * shift
                }
            }
        }
        if (!moved) return
    }
}

/**
 * Nudges nodes off edges they are not part of: a line running under an
 * unrelated node reads as a false connection. The node moves away from the
 * edge and the edge's endpoints give way a little in the other direction.
 */
private fun clearEdgesFromNodes(
    ids: List<Uuid>,
    positions: Array<DoubleArray>,
    edges: List<Pair<Int, Int>>,
    degree: (Uuid) -> Int,
    style: LayoutStyle,
) {
    if (edges.isEmpty()) return
    repeat(30) {
        var moved = false
        for (k in ids.indices) {
            val clearance = nodeRadiusFor(degree(ids[k]), style.nodeRadius) + style.nodePadding.toDouble()
            for ((u, v) in edges) {
                if (u == k || v == k) continue
                val ax = positions[u][0]; val ay = positions[u][1]
                val bx = positions[v][0]; val by = positions[v][1]
                val px = positions[k][0]; val py = positions[k][1]
                val ex = bx - ax; val ey = by - ay
                val len2 = ex * ex + ey * ey
                if (len2 < 1e-9) continue
                val t = ((px - ax) * ex + (py - ay) * ey) / len2
                if (t <= 0.05 || t >= 0.95) continue
                val qx = ax + t * ex
                val qy = ay + t * ey
                var dx = px - qx
                var dy = py - qy
                var d = sqrt(dx * dx + dy * dy)
                if (d >= clearance) continue
                if (d < 1e-6) {
                    // Exactly on the line: step out along the edge normal.
                    val l = sqrt(len2)
                    dx = -ey / l; dy = ex / l; d = 1.0
                } else {
                    dx /= d; dy /= d
                }
                val deficit = clearance - d
                positions[k][0] += dx * deficit * 0.6
                positions[k][1] += dy * deficit * 0.6
                positions[u][0] -= dx * deficit * 0.2
                positions[u][1] -= dy * deficit * 0.2
                positions[v][0] -= dx * deficit * 0.2
                positions[v][1] -= dy * deficit * 0.2
                moved = true
            }
        }
        if (!moved) return
    }
}

// --- Packing ---

private class PlacedGroup(
    val ids: List<Uuid>,
    /** Positions relative to the group's bounding box top-left. */
    val local: List<Offset>,
    val width: Float,
    val height: Float,
) {
    companion object {
        fun of(ids: List<Uuid>, positions: Array<DoubleArray>, boxOf: (Uuid) -> NodeBox): PlacedGroup {
            var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE
            var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            ids.forEachIndexed { i, id ->
                val box = boxOf(id)
                minX = min(minX, positions[i][0] + box.left)
                maxX = max(maxX, positions[i][0] + box.right)
                minY = min(minY, positions[i][1] + box.top)
                maxY = max(maxY, positions[i][1] + box.bottom)
            }
            return PlacedGroup(
                ids = ids,
                local = ids.indices.map {
                    Offset((positions[it][0] - minX).toFloat(), (positions[it][1] - minY).toFloat())
                },
                width = (maxX - minX).toFloat(),
                height = (maxY - minY).toFloat(),
            )
        }
    }
}

/** Unconnected nodes, in a compact grid of uniform cells. */
private fun isolatedGrid(ids: List<Uuid>, boxOf: (Uuid) -> NodeBox, style: LayoutStyle): PlacedGroup {
    val boxes = ids.map(boxOf)
    val cellW = boxes.maxOf { it.right - it.left } + style.nodePadding
    val cellH = boxes.maxOf { it.bottom - it.top } + style.nodePadding
    val columns = ceil(sqrt(ids.size * style.aspectRatio * cellH / cellW)).toInt().coerceIn(1, ids.size)
    val positions = Array(ids.size) { i ->
        val col = i % columns
        val row = i / columns
        doubleArrayOf(
            (col * cellW + cellW / 2).toDouble(),
            (row * cellH - boxes[i].top + style.nodePadding / 2).toDouble(),
        )
    }
    return PlacedGroup.of(ids, positions, boxOf)
}

/**
 * Shelf packing: groups fill rows up to a width chosen so the overall block
 * matches the viewport's aspect ratio. Rows are centered, so the map reads
 * as one balanced picture. The block is centered on the world origin.
 */
private fun packGroups(groups: List<PlacedGroup>, style: LayoutStyle): Map<Uuid, Offset> {
    val gap = style.componentGap
    val area = groups.sumOf { ((it.width + gap) * (it.height + gap)).toDouble() }
    val targetWidth = max(
        groups.maxOf { it.width },
        (sqrt(area * style.aspectRatio)).toFloat(),
    )

    data class Row(val items: MutableList<PlacedGroup> = mutableListOf(), var width: Float = 0f, var height: Float = 0f)

    val rows = mutableListOf(Row())
    groups.forEach { group ->
        val row = rows.last()
        val needed = if (row.items.isEmpty()) group.width else row.width + gap + group.width
        if (row.items.isNotEmpty() && needed > targetWidth) {
            rows += Row(mutableListOf(group), group.width, group.height)
        } else {
            row.items += group
            row.width = needed
            row.height = max(row.height, group.height)
        }
    }

    val blockWidth = rows.maxOf { it.width }
    val blockHeight = rows.sumOf { it.height.toDouble() }.toFloat() + gap * (rows.size - 1)
    val result = HashMap<Uuid, Offset>()
    var y = -blockHeight / 2f
    rows.forEach { row ->
        var x = -blockWidth / 2f + (blockWidth - row.width) / 2f
        row.items.forEach { group ->
            val top = y + (row.height - group.height) / 2f
            group.ids.forEachIndexed { i, id ->
                result[id] = Offset(x, top) + group.local[i]
            }
            x += group.width + gap
        }
        y += row.height + gap
    }
    return result
}
