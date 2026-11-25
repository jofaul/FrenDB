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

    @Test
    fun `toEdges merges repeated pairs into one weighted edge`() {
        val alice = person("Alice")
        val bob = person("Bob")
        val school = place("School", "School")
        val uni = place("Uni", "School")
        val entities = listOf(alice, bob, school, uni)
        // Met at school and at university, plus a reversed duplicate via school.
        val connections = listOf(conn(alice, bob, school), conn(alice, bob, uni), conn(bob, alice, school))

        val people = toEdges(entities, connections, GraphViewMode.WhoKnowsWho)
        assertEquals(1, people.size)
        assertEquals(3, people[0].weight)

        val full = toEdges(entities, connections, GraphViewMode.Full)
        // alice-school, school-bob, alice-uni, uni-bob
        assertEquals(4, full.size)
        assertEquals(2, full.single { setOf(it.from, it.to) == setOf(alice.id, school.id) }.weight)
    }

    // --- highlightFor ---

    @Test
    fun `highlightFor a person covers everyone they know and where`() {
        val alice = person("Alice")
        val bob = person("Bob")
        val carol = person("Carol")
        val school = place("School", "School")
        val park = place("Park", "Place")
        val connections = listOf(conn(alice, bob, school), conn(bob, carol, park))

        val full = highlightFor(alice.id, connections, GraphViewMode.Full)
        assertEquals(setOf(alice.id, bob.id, school.id), full.nodes)
        assertTrue(full.containsEdge(school.id, alice.id))
        assertTrue(full.containsEdge(school.id, bob.id))
        assertFalse(full.containsEdge(bob.id, park.id))

        val people = highlightFor(alice.id, connections, GraphViewMode.WhoKnowsWho)
        assertTrue(people.containsEdge(bob.id, alice.id))
        assertFalse(people.containsEdge(bob.id, carol.id))
    }

    @Test
    fun `highlightFor a place covers everyone who met there`() {
        val alice = person("Alice")
        val bob = person("Bob")
        val carol = person("Carol")
        val school = place("School", "School")
        val park = place("Park", "Place")
        val connections = listOf(conn(alice, bob, school), conn(bob, carol, park))

        val highlight = highlightFor(park.id, connections, GraphViewMode.Full)
        assertEquals(setOf(park.id, bob.id, carol.id), highlight.nodes)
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
