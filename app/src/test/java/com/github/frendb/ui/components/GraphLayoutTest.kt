package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.uuid.Uuid

class GraphLayoutTest {

    private val style = LayoutStyle(
        edgeLength = 110f,
        nodeRadius = 18f,
        labelGap = 4f,
        labelHeight = 22f,
        nodePadding = 8f,
        componentGap = 56f,
        aspectRatio = 0.5f,
    )

    private fun person(name: String) = Node(Uuid.random(), name)
    private fun context(name: String, type: String = "Place") = Node(Uuid.random(), name, type)

    /**
     * The seeded test data shape (Full mode): a main friend group with eight
     * contexts, a group bridged in through one person, and an isolated trio.
     */
    private fun testData(): Pair<List<Node>, List<Edge>> {
        val p = listOf("Alice", "Bob", "Carol", "Dave", "Emma", "Frank", "Grace", "Henry")
            .associateWith { person(it) }
        val c = listOf("School", "Uni", "Office", "Gym", "Cafe", "Park", "Party", "Wedding")
            .associateWith { context(it) }
        val nodes = p.values.toMutableList<Node>().apply { addAll(c.values) }
        val links = mutableListOf<Triple<Node, Node, Node>>()
        fun link(a: String, b: String, via: String) {
            links += Triple(p.getValue(a), p.getValue(b), c.getValue(via))
        }
        link("Alice", "Bob", "School"); link("Alice", "Grace", "School"); link("Bob", "Henry", "Uni")
        link("Alice", "Bob", "Uni"); link("Alice", "Carol", "Office"); link("Carol", "Frank", "Office")
        link("Alice", "Dave", "Party"); link("Bob", "Dave", "Party"); link("Alice", "Emma", "Wedding")
        link("Emma", "Henry", "Wedding"); link("Frank", "Dave", "Gym"); link("Grace", "Alice", "Cafe")
        link("Carol", "Grace", "Cafe"); link("Bob", "Carol", "Park"); link("Dave", "Henry", "Park")

        val ivy = person("Ivy"); val jack = person("Jack"); val kelly = person("Kelly")
        val airport = context("Airport"); val photo = context("Photo")
        nodes += listOf(ivy, jack, kelly, airport, photo)
        links += Triple(p.getValue("Alice"), ivy, airport)
        links += Triple(ivy, jack, photo); links += Triple(ivy, kelly, photo); links += Triple(jack, kelly, photo)

        val liam = person("Liam"); val mia = person("Mia"); val noah = person("Noah"); val chess = context("Chess")
        nodes += listOf(liam, mia, noah, chess)
        links += Triple(liam, mia, chess); links += Triple(liam, noah, chess); links += Triple(mia, noah, chess)

        nodes += person("Loner")

        val edges = links.flatMap { (a, b, via) -> listOf(Edge(a.id, via.id), Edge(via.id, b.id)) }
            .distinctBy { setOf(it.from, it.to) }
        return nodes to edges
    }

    private fun crossings(edges: List<Edge>, positions: Map<Uuid, Offset>): Int {
        fun orient(p: Offset, q: Offset, r: Offset) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
        var count = 0
        for (i in edges.indices) for (j in i + 1 until edges.size) {
            val e = edges[i]
            val f = edges[j]
            if (setOf(e.from, e.to).intersect(setOf(f.from, f.to)).isNotEmpty()) continue
            val a = positions.getValue(e.from); val b = positions.getValue(e.to)
            val c = positions.getValue(f.from); val d = positions.getValue(f.to)
            if (orient(a, b, c) * orient(a, b, d) < 0 && orient(c, d, a) * orient(c, d, b) < 0) count++
        }
        return count
    }

    @Test
    fun `empty graph has no positions`() {
        assertTrue(calculateMapLayout(emptyList(), emptyList(), style).isEmpty())
    }

    @Test
    fun `every node gets a finite position`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        assertEquals(nodes.map { it.id }.toSet(), positions.keys)
        positions.values.forEach { assertTrue("non-finite $it", it.x.isFinite() && it.y.isFinite()) }
    }

    @Test
    fun `layout is deterministic and independent of input order`() {
        val (nodes, edges) = testData()
        val first = calculateMapLayout(nodes, edges, style)
        val second = calculateMapLayout(nodes.shuffled(), edges.shuffled(), style)
        assertEquals(first, second)
    }

    @Test
    fun `node and label boxes never overlap`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        val degree = degreesOf(edges)
        val labelWidth = style.nodeRadius * 3f // default estimate used by the layout

        data class Box(val l: Float, val t: Float, val r: Float, val b: Float)
        val boxes = nodes.map { node ->
            val p = positions.getValue(node.id)
            val radius = nodeRadiusFor(degree[node.id] ?: 0, style.nodeRadius)
            val half = max(radius, labelWidth / 2f)
            Box(p.x - half, p.y - radius, p.x + half, p.y + radius + style.labelGap + style.labelHeight)
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]
            val b = boxes[j]
            val overlapX = min(a.r, b.r) - max(a.l, b.l)
            val overlapY = min(a.b, b.b) - max(a.t, b.t)
            assertTrue(
                "${nodes[i].label} overlaps ${nodes[j].label}",
                overlapX <= 1f || overlapY <= 1f,
            )
        }
    }

    @Test
    fun `friend groups are kept apart`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        val components = connectedComponents(nodes, edges)
        for (i in components.indices) for (j in i + 1 until components.size) {
            components[i].forEach { a ->
                components[j].forEach { b ->
                    val d = (positions.getValue(a.id) - positions.getValue(b.id)).getDistance()
                    assertTrue("${a.label} and ${b.label} too close: $d", d >= style.componentGap)
                }
            }
        }
    }

    @Test
    fun `connected nodes sit about one edge length apart`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        val mean = edges.map { (positions.getValue(it.from) - positions.getValue(it.to)).getDistance() }.average()
        assertTrue("mean edge length $mean", mean > style.edgeLength * 0.6 && mean < style.edgeLength * 2.5)
    }

    @Test
    fun `test data lays out with few crossings`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        // The old spring layout produced well over a dozen crossings here.
        val count = crossings(edges, positions)
        assertTrue("too many crossings: $count", count <= 8)
    }

    @Test
    fun `a planar ring of hubs is drawn without crossings`() {
        // Six persons in a cycle, each pair linked through its own context.
        val persons = (1..6).map { person("P$it") }
        val contexts = (1..6).map { context("C$it") }
        val edges = (0 until 6).flatMap { i ->
            listOf(Edge(persons[i].id, contexts[i].id), Edge(contexts[i].id, persons[(i + 1) % 6].id))
        }
        val positions = calculateMapLayout(persons + contexts, edges, style)
        assertEquals(0, crossings(edges, positions))
    }

    @Test
    fun `layout fits a portrait viewport`() {
        val (nodes, edges) = testData()
        val positions = calculateMapLayout(nodes, edges, style)
        val width = positions.values.maxOf { it.x } - positions.values.minOf { it.x }
        val height = positions.values.maxOf { it.y } - positions.values.minOf { it.y }
        assertTrue("expected a tall layout: $width x $height", height > width)
    }

    @Test
    fun `warm start from its own result keeps nodes in place`() {
        val (nodes, edges) = testData()
        val first = calculateMapLayout(nodes, edges, style)
        val second = calculateMapLayout(nodes, edges, style, initialPositions = first)
        val maxShift = nodes.maxOf { (first.getValue(it.id) - second.getValue(it.id)).getDistance() }
        assertTrue("warm re-run moved nodes by $maxShift", maxShift < style.edgeLength * 0.5f)
    }

    @Test
    fun `adding a node keeps the rest of the map stable`() {
        val (nodes, edges) = testData()
        val first = calculateMapLayout(nodes, edges, style)
        val alice = nodes.first { it.label == "Alice" }
        val newcomer = person("Newcomer")
        val cafe = nodes.first { it.label == "Cafe" }
        val second = calculateMapLayout(
            nodes + newcomer,
            edges + Edge(newcomer.id, cafe.id),
            style,
            initialPositions = first,
        )
        // Positions are compared relative to Alice, since packing may shift whole groups.
        val mainGroup = connectedComponents(nodes, edges)[0]
        val drift = mainGroup.map {
            ((first.getValue(it.id) - first.getValue(alice.id)) -
                (second.getValue(it.id) - second.getValue(alice.id))).getDistance()
        }.average()
        assertTrue("main group reshuffled: mean drift $drift", drift < style.edgeLength)
    }

    @Test
    fun `hubs are drawn larger than leaves`() {
        assertTrue(nodeRadiusFor(9, 18f) > nodeRadiusFor(1, 18f))
        assertTrue(nodeRadiusFor(1000, 18f) <= 18f * 1.6f + 0.001f)
    }
}
