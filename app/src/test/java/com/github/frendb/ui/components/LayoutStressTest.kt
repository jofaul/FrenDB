package com.github.frendb.ui.components

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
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
        // Warm-start exists to avoid teleporting the whole map on edits; a small
        // settle (a couple of spring lengths) is fine and expected.
        assertTrue("converged layout drifted too much on re-run: $maxShift", maxShift < spring * 2f)
    }
}
