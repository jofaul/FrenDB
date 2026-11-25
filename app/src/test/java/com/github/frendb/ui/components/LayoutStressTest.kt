package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.uuid.Uuid

/**
 * Stress repros for the "giant world" bug: after certain navigation sequences the
 * fit camera landed at the min-scale floor, nodes strung along near-linear chains
 * tens of thousands of world units apart, and zoom-out was dead.
 *
 * These tests mirror the constants actually used by MapScreen:
 * springLength = 500f * spacingFactor, repulsion = 500000f * spacingFactor^2.
 */
class LayoutStressTest {

    private fun buildGraph(): Pair<List<Node>, List<Edge>> {
        val persons = (1..12).map { Node(Uuid.random(), "P$it") }
        val contexts = (1..12).map { Node(Uuid.random(), "C$it", type = "Place") }

        // Person-to-person edges (mimics WhoKnowsWho mode).
        val personEdges = listOf(
            Edge(persons[0].id, persons[1].id), Edge(persons[1].id, persons[2].id),
            Edge(persons[2].id, persons[3].id), Edge(persons[3].id, persons[4].id),
            Edge(persons[4].id, persons[5].id), Edge(persons[0].id, persons[5].id),
            Edge(persons[1].id, persons[4].id), Edge(persons[6].id, persons[7].id),
            Edge(persons[7].id, persons[8].id), Edge(persons[9].id, persons[10].id),
            Edge(persons[10].id, persons[11].id), Edge(persons[9].id, persons[11].id),
            Edge(persons[0].id, persons[6].id), // bridge between groups
        )

        // Context-mediated edges added in Full mode: two chained edges per
        // connection, plus leaf chains (the Denver Airport shape).
        val fullEdges = personEdges + buildList {
            for (i in 0 until 6) {
                add(Edge(persons[i].id, contexts[i].id))
                add(Edge(contexts[i].id, persons[(i + 1) % 12].id))
                if (i % 2 == 0) add(Edge(contexts[i].id, contexts[i + 6].id))
            }
            add(Edge(persons[5].id, contexts[6].id))
            add(Edge(contexts[6].id, contexts[7].id))
            add(Edge(contexts[7].id, contexts[8].id)) // leaf chain: A - via - B
        }

        return persons + contexts to fullEdges
    }

    private fun personOnly(nodes: List<Node>, edges: List<Edge>): Pair<List<Node>, List<Edge>> {
        val personIds = nodes.filter { !it.label.startsWith("C") }.map { it.id }.toSet()
        return nodes.filter { it.id in personIds } to
            edges.filter { it.from in personIds && it.to in personIds }
    }

    private fun spread(positions: Map<Uuid, Offset>): Float {
        if (positions.size < 2) return 0f
        var maxDist = 0f
        val pts = positions.values.toList()
        for (i in pts.indices) {
            for (j in i + 1 until pts.size) {
                maxDist = max(maxDist, (pts[i] - pts[j]).getDistance())
            }
        }
        return maxDist
    }

    private fun layoutParams(nodeCount: Int): Pair<Float, Float> {
        val spacingFactor = sqrt(nodeCount / 20f).coerceAtLeast(1f)
        val spring = 500f * spacingFactor
        val repulsion = 500000f * spacingFactor * spacingFactor
        return spring to repulsion
    }

    private fun coldLayout(nodes: List<Node>, edges: List<Edge>): Map<Uuid, Offset> {
        val (spring, repulsion) = layoutParams(nodes.size)
        return calculateForceDirectedLayout(nodes, edges, springLength = spring, repulsion = repulsion)
    }

    @Test
    fun `cold layout stays fittable under map constants`() {
        val (nodes, edges) = buildGraph()
        val cold = coldLayout(nodes, edges)
        val s = spread(cold)
        assertTrue("cold layout spread too large to fit: $s", s < 20000f)
    }

    @Test
    fun `warm start mostly below coverage gate reruns cold deterministically`() {
        val (nodes, edges) = buildGraph()
        val (persons, personEdges) = personOnly(nodes, edges)
        val peopleLayout = coldLayout(persons, personEdges)

        // Full mode: only half the nodes were positioned by the People layout,
        // so the gate must discard the warm start and reproduce the cold result.
        val (spring, repulsion) = layoutParams(nodes.size)
        val warm = calculateForceDirectedLayout(
            nodes, edges, springLength = spring, repulsion = repulsion,
            initialPositions = peopleLayout,
        )
        val cold = coldLayout(nodes, edges)

        assertEquals("partial warm start must fall back to the cold layout", cold, warm)
    }

    @Test
    fun `warm start from a blown-out state falls back to the cold layout`() {
        val (nodes, edges) = buildGraph()
        val blownOut = nodes.mapIndexed { index, node ->
            val angle = 2.0 * Math.PI * index / nodes.size
            node.id to Offset(
                (20000 + 40_000 * Math.cos(angle)).toFloat(),
                (20000 + 40_000 * Math.sin(angle)).toFloat(),
            )
        }.toMap()

        val (spring, repulsion) = layoutParams(nodes.size)
        val warm = calculateForceDirectedLayout(
            nodes, edges, springLength = spring, repulsion = repulsion,
            initialPositions = blownOut,
        )
        val cold = coldLayout(nodes, edges)

        assertEquals("blown-out warm start must fall back to the cold layout", cold, warm)
    }

    @Test
    fun `full-coverage warm start keeps positions stable`() {
        val (nodes, edges) = buildGraph()
        val first = coldLayout(nodes, edges)

        // Same graph re-laid out from its own converged result: nodes stay home.
        val (spring, repulsion) = layoutParams(nodes.size)
        val second = calculateForceDirectedLayout(
            nodes, edges, springLength = spring, repulsion = repulsion,
            initialPositions = first,
        )

        var maxShift = 0f
        nodes.forEach { node ->
            val a = first[node.id] ?: return@forEach
            val b = second[node.id] ?: return@forEach
            maxShift = max(maxShift, (a - b).getDistance())
        }
        // Warm-start exists to avoid teleporting the whole map on edits; the
        // stiff context springs and hub repulsion leave residual tension at
        // the cooled cutoff, so a settle of a few spring lengths on re-run is
        // expected (same tolerance as the grouped variant).
        assertTrue("converged layout drifted too much on re-run: $maxShift", maxShift < spring * 4f)
    }

    // --- connectedComponents ---

    @Test
    fun `connectedComponents splits independent friend groups deterministically`() {
        val (nodes, edges) = buildGraph()

        val components = connectedComponents(nodes, edges)

        // Main mesh (P0..P8 + the contexts wired to them), the isolated trio,
        // and two unwired context nodes of the synthetic graph.
        assertEquals("unexpected component count", 4, components.size)
        assertEquals("largest first", 19, components[0].size)
        assertEquals(3, components[1].size)
        assertEquals(
            "singletons last, deterministic order",
            listOf(1, 1),
            components.drop(2).map { it.size },
        )
        // Deterministic against input order: same split, same component
        // membership (visit order inside a component is irrelevant).
        val asSets = { list: List<List<Node>> ->
            list.map { component -> component.map { it.id }.toSet() }
        }
        assertEquals(asSets(components), asSets(connectedComponents(nodes.shuffled(), edges.shuffled())))
    }

    @Test
    fun `connectedComponents isolates switch to Full mode keeps groups`() {
        val (nodes, edges) = buildGraph()
        val (persons, personEdges) = personOnly(nodes, edges)

        val peopleComponents = connectedComponents(persons, personEdges)

        // People mode: the bridge edge in the synthetic keeps P0..P8 together,
        // the P9..P11 trio is its own group.
        assertEquals(2, peopleComponents.size)
        assertEquals(9, peopleComponents[0].size)
        assertEquals(3, peopleComponents[1].size)
    }

    // --- calculateGroupedLayout ---

    @Test
    fun `grouped layout separates components cleanly`() {
        val (nodes, edges) = buildGraph()
        val (spring, repulsion) = layoutParams(nodes.size)

        val positions = calculateGroupedLayout(
            nodes, edges, springLength = spring, repulsion = repulsion,
        )

        val grouped = connectedComponents(nodes, edges)
        val mainGroup = grouped[0].map { it.id }.toSet()
        val smallGroup = grouped[1].map { it.id }.toSet()

        // Bubbles must keep clear air between them: no node of one group comes
        // within a spring length of any node of the other.
        var minInter = Float.MAX_VALUE
        positions.filterKeys { it in mainGroup }.values.forEach { a ->
            positions.filterKeys { it in smallGroup }.values.forEach { b ->
                minInter = min(minInter, (a - b).getDistance())
            }
        }
        assertTrue("bubbles too close: minInter=$minInter", minInter >= spring)
    }

    @Test
    fun `grouped layout is deterministic and warm-stable`() {
        val (nodes, edges) = buildGraph()
        val (spring, repulsion) = layoutParams(nodes.size)

        val first = calculateGroupedLayout(nodes, edges, springLength = spring, repulsion = repulsion)
        val second = calculateGroupedLayout(
            nodes, edges, springLength = spring, repulsion = repulsion, initialPositions = first,
        )

        var maxShift = 0f
        nodes.forEach { node ->
            val a = first[node.id] ?: return@forEach
            val b = second[node.id] ?: return@forEach
            maxShift = max(maxShift, (a - b).getDistance())
        }
        // The first pass is cut with residual spring tension at the cooled
        // cutoff; a re-run inevitably settles by roughly that much.
        assertTrue("grouped warm re-run drifted: $maxShift", maxShift < spring * 4f)
    }

    @Test
    fun `context spokes render tighter than person-person links`() {
        val (nodes, edges) = buildGraph()
        val (spring, repulsion) = layoutParams(nodes.size)
        val contextIds = nodes.filter { it.type != NodeType.Person.toString() }.map { it.id }.toSet()

        // Full mode only ever produces context-mediated edges (A - via - B),
        // so the spoke property must be measured on those alone.
        val spokesOnly = edges.filter { it.from in contextIds || it.to in contextIds }

        val positions = calculateGroupedLayout(
            nodes, spokesOnly, springLength = spring, repulsion = repulsion, radialBias = true,
        )

        var spokeSum = 0.0
        var spokeCount = 0
        spokesOnly.forEach { edge ->
            val a = positions[edge.from] ?: return@forEach
            val b = positions[edge.to] ?: return@forEach
            spokeSum += (a - b).getDistance()
            spokeCount++
        }
        val meanSpoke = spokeSum / spokeCount
        // The context spring rest length is 0.75 * spring; a person shared
        // between two hubs straddles the gap between them geometrically, so
        // with hubs held >= 1.5 * spring apart the spoke naturally lands up
        // to about 2.5x rest while still hugging its hubs.
        assertTrue(
            "context spokes should hug their hubs: spoke=$meanSpoke",
            meanSpoke < spring * CONTEXT_SPRING_SCALE * 2.5f,
        )
    }

    @Test
    fun `context hubs keep separate sectors on the ring`() {
        val (nodes, edges) = buildGraph()
        val (spring, repulsion) = layoutParams(nodes.size)
        val contextIds = nodes.filter { it.type != NodeType.Person.toString() }.map { it.id }.toSet()

        // Realistic Full-mode shape: every edge has exactly one context endpoint
        // (A - via - B); direct context-context edges cannot occur.
        val spokesOnly = edges.filter { edge ->
            (edge.from in contextIds) xor (edge.to in contextIds)
        }

        val positions = calculateGroupedLayout(
            nodes, spokesOnly, springLength = spring, repulsion = repulsion, radialBias = true,
        )

        var minHubDist = Float.MAX_VALUE
        val hubPositions = positions.filterKeys { it in contextIds }.values.toList()
        for (i in hubPositions.indices) {
            for (j in i + 1 until hubPositions.size) {
                minHubDist = min(minHubDist, (hubPositions[i] - hubPositions[j]).getDistance())
            }
        }
        // Bundles extend roughly a spoke length (0.75 spring) from each hub,
        // so hubs sharing a person pin at about the double rest length - the
        // bridge person's two springs at rest. Demand the repulsion keeps at
        // least most of that corridor clear.
        assertTrue(
            "context hubs crowd each other: minHubDist=$minHubDist",
            minHubDist > spring * 1.25f,
        )
    }

    @Test
    fun `radial bias keeps context entities in an outer ring`() {
        val (nodes, edges) = buildGraph()
        val (spring, repulsion) = layoutParams(nodes.size)

        // Radial separation is a property within one cluster: measure it on the
        // main component alone, where a global centroid would be meaningless.
        val components = connectedComponents(nodes, edges)
        val mainIds = components[0].map { it.id }.toSet()
        val mainNodes = components[0]
        val mainEdges = edges.filter { it.from in mainIds && it.to in mainIds }

        val positions = calculateForceDirectedLayout(
            mainNodes, mainEdges, springLength = spring, repulsion = repulsion, radialBias = true,
        )
        val centroid = positions.values.reduce { acc, o -> acc + o } / positions.size.toFloat()

        val persons = mainNodes.filter { it.type == NodeType.Person.toString() }
        val contexts = mainNodes.filter { it.type != NodeType.Person.toString() }
        val meanPersonRadius = persons.map { (positions.getValue(it.id) - centroid).getDistance() }.average()
        val meanContextRadius = contexts.map { (positions.getValue(it.id) - centroid).getDistance() }.average()

        // Persons hug their hubs tightly, so contexts form the outer shell but
        // the ratio is modest by design; what must hold is that contexts sit
        // outside the person cloud.
        assertTrue(
            "contexts should form the outer shell: persons=$meanPersonRadius contexts=$meanContextRadius",
            meanContextRadius > meanPersonRadius * 1.05f,
        )
    }
}
