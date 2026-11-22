package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class MapGraphTest {

    private fun person(name: String): Entity =
        Entity(creatorId = Uuid.random(), name = name, type = "Person")

    private fun place(name: String, type: String): Entity =
        Entity(creatorId = Uuid.random(), name = name, type = type)

    private fun conn(a: Entity, b: Entity, via: Entity): Connection =
        Connection(
            creatorId = a.creatorId,
            entityA = a.id,
            entityB = b.id,
            connectingEntity = via.id,
        )

    // --- toNodes ---

    @Test
    fun `toNodes WhoKnowsWho returns only Person entities`() {
        val alice = person("Alice")
        val school = place("School", "School")
        val entities = listOf(alice, school)

        val nodes = toNodes(entities, GraphViewMode.WhoKnowsWho)

        assertEquals(1, nodes.size)
        assertEquals("Alice", nodes[0].label)
        assertEquals("Person", nodes[0].type)
    }

    @Test
    fun `toNodes Full returns all entities`() {
        val alice = person("Alice")
        val school = place("School", "School")
        val entities = listOf(alice, school)

        val nodes = toNodes(entities, GraphViewMode.Full)

        assertEquals(2, nodes.size)
    }

    // --- toEdges ---

    @Test
    fun `toEdges WhoKnowsWho only connects person-to-person`() {
        val alice = person("Alice")
        val bob = person("Bob")
        val school = place("School", "School")
        val entities = listOf(alice, bob, school)
        val connections = listOf(
            conn(alice, bob, school),       // person-person via school → included
            conn(alice, school, bob),        // person-place → excluded
        )

        val edges = toEdges(entities, connections, GraphViewMode.WhoKnowsWho)

        assertEquals(1, edges.size)
        assertEquals(alice.id, edges[0].from)
        assertEquals(bob.id, edges[0].to)
    }

    @Test
    fun `toEdges Full creates two edges per connection via connecting entity`() {
        val alice = person("Alice")
        val bob = person("Bob")
        val school = place("School", "School")
        val entities = listOf(alice, bob, school)
        val connections = listOf(conn(alice, bob, school))

        val edges = toEdges(entities, connections, GraphViewMode.Full)

        assertEquals(2, edges.size)
        assertTrue(edges.any { it.from == alice.id && it.to == school.id })
        assertTrue(edges.any { it.from == school.id && it.to == bob.id })
    }

    @Test
    fun `toEdges empty connections returns empty`() {
        val alice = person("Alice")
        val edges = toEdges(listOf(alice), emptyList(), GraphViewMode.Full)
        assertTrue(edges.isEmpty())
    }

    // --- degreesOf ---

    @Test
    fun `degreesOf counts both endpoints of every edge`() {
        val a = Uuid.random()
        val b = Uuid.random()

        val degrees = degreesOf(listOf(Edge(a, b), Edge(a, b)))

        assertEquals(2, degrees[a])
        assertEquals(2, degrees[b])
    }

    @Test
    fun `degreesOf omits nodes without connections`() {
        val a = Uuid.random()
        val lonely = Uuid.random()

        val degrees = degreesOf(listOf(Edge(a, a)))

        assertFalse(degrees.containsKey(lonely))
        assertEquals(2, degrees[a])
    }

    @Test
    fun `degreesOf on empty edges returns empty map`() {
        assertTrue(degreesOf(emptyList()).isEmpty())
    }

    // --- fitToNodes ---

    @Test
    fun `fitToNodes empty positions returns identity`() {
        val (scale, offset) = fitToNodes(emptyMap(), IntSize(1000, 1000))
        assertEquals(1f, scale)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `fitToNodes zero canvas returns identity`() {
        val positions = mapOf(Uuid.random() to Offset(100f, 100f))
        val (scale, offset) = fitToNodes(positions, IntSize.Zero)
        assertEquals(1f, scale)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `fitToNodes centers bounding box in canvas`() {
        val id1 = Uuid.random()
        val id2 = Uuid.random()
        val positions = mapOf(
            id1 to Offset(0f, 0f),
            id2 to Offset(200f, 200f),
        )
        val canvas = IntSize(1000, 1000)

        val (scale, offset) = fitToNodes(positions, canvas)

        // bbox is 200x200, canvas 1000x1000 → scale = min(1000/200, 1000/200) * 0.85 = 4.25
        assertEquals(4.25f, scale, 0.01f)
        // center of bbox is (100,100), scaled = (425, 425), offset = (500-425, 500-425) = (75, 75)
        assertEquals(75f, offset.x, 0.01f)
        assertEquals(75f, offset.y, 0.01f)
    }

    @Test
    fun `fitToNodes with nodeRadius keeps nodes fully on screen`() {
        val positions = mapOf(
            Uuid.random() to Offset(0f, 0f),
            Uuid.random() to Offset(200f, 200f),
        )
        val canvas = IntSize(500, 500)
        val radius = 10f

        val (scale, offset) = fitToNodes(positions, canvas, nodeRadius = radius)

        positions.values.forEach { pos ->
            val left = pos.x * scale + offset.x - radius * scale
            val right = pos.x * scale + offset.x + radius * scale
            val top = pos.y * scale + offset.y - radius * scale
            val bottom = pos.y * scale + offset.y + radius * scale
            assertTrue("Node extends past left edge: $left", left >= 0f)
            assertTrue("Node extends past right edge: $right <= ${canvas.width}", right <= canvas.width)
            assertTrue("Node extends past top edge: $top", top >= 0f)
            assertTrue("Node extends past bottom edge: $bottom <= ${canvas.height}", bottom <= canvas.height)
        }
    }

    @Test
    fun `fitToNodes single node centers it`() {
        val id = Uuid.random()
        val positions = mapOf(id to Offset(500f, 300f))
        val canvas = IntSize(1000, 800)

        val (scale, offset) = fitToNodes(positions, canvas)

        // bbox is 0x0 → clamped to 1x1, scale = min(1000, 800) * 0.85 = 680
        // center = (500, 300), offset = (500 - 500*680, 400 - 300*680) — just verify offset centers it
        val screenX = 500f * scale + offset.x
        val screenY = 300f * scale + offset.y
        assertEquals(500f, screenX, 0.1f) // canvas center x
        assertEquals(400f, screenY, 0.1f) // canvas center y
    }

    // --- findDensestCluster ---

    @Test
    fun `findDensestCluster empty nodes returns empty set`() {
        assertTrue(findDensestCluster(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun `findDensestCluster picks highest degree node and neighbors`() {
        val a = Uuid.random()
        val b = Uuid.random()
        val c = Uuid.random()
        val d = Uuid.random()
        val nodes = listOf(
            Node(a, "A"), Node(b, "B"), Node(c, "C"), Node(d, "D")
        )
        // A has degree 3 (connected to B, C, D), others have degree 1
        val edges = listOf(
            Edge(a, b), Edge(a, c), Edge(a, d)
        )

        val cluster = findDensestCluster(nodes, edges)

        assertEquals(setOf(a, b, c, d), cluster)
    }

    @Test
    fun `findDensestCluster no edges returns first node`() {
        val a = Uuid.random()
        val nodes = listOf(Node(a, "A"))
        val cluster = findDensestCluster(nodes, emptyList())
        assertEquals(setOf(a), cluster)
    }

    // --- calculateForceDirectedLayout ---

    @Test
    fun `calculateForceDirectedLayout returns position for every node`() {
        val nodes = (1..5).map { Node(Uuid.random(), "N$it") }
        val edges = listOf(Edge(nodes[0].id, nodes[1].id), Edge(nodes[1].id, nodes[2].id))

        val positions = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 42L)

        assertEquals(5, positions.size)
        nodes.forEach { node ->
            assertTrue("Position exists for ${node.label}", positions.containsKey(node.id))
        }
    }

    @Test
    fun `calculateForceDirectedLayout is deterministic with seed`() {
        val nodes = (1..3).map { Node(Uuid.random(), "N$it") }
        val edges = listOf(Edge(nodes[0].id, nodes[1].id))

        val p1 = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 99L)
        val p2 = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 99L)

        assertEquals(p1, p2)
    }

    @Test
    fun `calculateForceDirectedLayout is invariant to input order`() {
        val nodes = listOf(
            Node(Uuid.random(), "A"),
            Node(Uuid.random(), "B"),
            Node(Uuid.random(), "C"),
            Node(Uuid.random(), "D"),
        )
        val edges = listOf(
            Edge(nodes[0].id, nodes[1].id),
            Edge(nodes[2].id, nodes[3].id),
            Edge(nodes[1].id, nodes[3].id),
        )

        val p1 = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 42L)
        val p2 = calculateForceDirectedLayout(
            nodes.shuffled(), edges.shuffled(), iterations = 10, seed = 42L,
        )

        assertEquals(p1, p2)
    }

    @Test
    fun `calculateForceDirectedLayout connected nodes end up closer than unconnected`() {
        val a = Node(Uuid.random(), "A")
        val b = Node(Uuid.random(), "B")
        val c = Node(Uuid.random(), "C")
        val nodes = listOf(a, b, c)
        val edges = listOf(Edge(a.id, b.id))

        val positions = calculateForceDirectedLayout(
            nodes, edges, iterations = 200, seed = 42L,
            width = 2000f, height = 2000f, springLength = 100f
        )

        val distAB = (positions[a.id]!! - positions[b.id]!!).getDistance()
        val distAC = (positions[a.id]!! - positions[c.id]!!).getDistance()
        // A and B are connected by a spring, so should be closer than A and C (only repulsion)
        assertTrue("Connected nodes should be closer: AB=$distAB, AC=$distAC", distAB < distAC)
    }

    @Test
    fun `calculateForceDirectedLayout is deterministic with warm start`() {
        val nodes = listOf(
            Node(Uuid.random(), "A"),
            Node(Uuid.random(), "B"),
            Node(Uuid.random(), "C"),
        )
        val edges = listOf(Edge(nodes[0].id, nodes[1].id))
        val warmStart = mapOf(
            nodes[0].id to Offset(120f, 340f),
            nodes[1].id to Offset(500f, 260f),
        )

        val p1 = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 42L, initialPositions = warmStart)
        val p2 = calculateForceDirectedLayout(nodes, edges, iterations = 10, seed = 42L, initialPositions = warmStart)

        assertEquals(p1, p2)
    }

    // --- hitTestNode ---

    @Test
    fun `hitTestNode picks the nearest node within tolerance`() {
        val a = Uuid.random()
        val b = Uuid.random()
        val nodes = listOf(Node(a, "A"), Node(b, "B"))
        val positions = mapOf(a to Offset(100f, 100f), b to Offset(300f, 100f))

        // Tap closer to B; list order must not matter.
        val hit = hitTestNode(nodes, positions, Offset(280f, 100f), tolerance = 40f)

        assertEquals("B", hit?.label)
    }

    @Test
    fun `hitTestNode returns null beyond tolerance`() {
        val a = Uuid.random()
        val nodes = listOf(Node(a, "A"))
        val positions = mapOf(a to Offset(100f, 100f))

        assertEquals(null, hitTestNode(nodes, positions, Offset(300f, 100f), tolerance = 50f))
    }

    @Test
    fun `hitTestNode accepts a larger tolerance for small zoom scales`() {
        val a = Uuid.random()
        val nodes = listOf(Node(a, "A"))
        val positions = mapOf(a to Offset(100f, 100f))

        val hit = hitTestNode(nodes, positions, Offset(160f, 100f), tolerance = 80f)

        assertEquals("A", hit?.label)
    }

    @Test
    fun `hitTestNode prefers the topmost node on an exact tie`() {
        val a = Uuid.random()
        val b = Uuid.random()
        val nodes = listOf(Node(a, "A"), Node(b, "B"))
        val positions = mapOf(a to Offset(100f, 100f), b to Offset(100f, 100f))

        val hit = hitTestNode(nodes, positions, Offset(100f, 100f), tolerance = 50f)

        assertEquals("B", hit?.label)
    }

    @Test
    fun `hitTestNode skips nodes without a position`() {
        val a = Uuid.random()
        val nodes = listOf(Node(a, "A"))

        assertEquals(null, hitTestNode(nodes, emptyMap(), Offset(0f, 0f), tolerance = 50f))
    }

    // --- centerCameraOn ---

    @Test
    fun `centerCameraOn centers the bounding box midpoint in the canvas`() {
        val positions = mapOf(
            Uuid.random() to Offset(0f, 0f),
            Uuid.random() to Offset(200f, 200f),
        )

        val offset = centerCameraOn(positions, scale = 2f, canvasSize = IntSize(1000, 800))

        // bbox center (100,100); canvas center (500,400) -> offset = (500-100*2, 400-100*2)
        assertEquals(300f, offset.x, 0.01f)
        assertEquals(200f, offset.y, 0.01f)
    }

    @Test
    fun `centerCameraOn empty positions returns zero`() {
        assertEquals(Offset.Zero, centerCameraOn(emptyMap(), 1f, IntSize(1000, 800)))
    }
}
