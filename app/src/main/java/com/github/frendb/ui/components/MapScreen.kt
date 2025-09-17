package com.github.frendb.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel
import kotlin.math.max
import kotlin.random.Random
import kotlin.uuid.Uuid


@Composable
fun MapScreen(
    onMapClick: () -> Unit,
    onListClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAddClick: () -> Unit,
    onEntityClick: (Entity) -> Unit,
    onEditClick: (Entity) -> Unit,
    modifier: Modifier = Modifier,
    ne: Pair<List<Node>, List<Edge>> = generateRandomGraph(30, 20),
    userId: Uuid? = null,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val uiState by viewModel.homeUiState.collectAsState()

    val nodes by remember { mutableStateOf(ne.first) }
    val edges by remember { mutableStateOf(ne.second) }

    var scale by remember { mutableFloatStateOf(1f) }

    val nodeRadius = 80f
    val nodePositions = remember(nodes) { calculateForceDirectedLayout(nodes, edges) }
    val nodeColor = MaterialTheme.colorScheme.primary
    val edgeColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    val labelColor = MaterialTheme.colorScheme.onPrimary

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val focusNodeId = "Node A" // userId.toString()
    val focusPos = nodePositions[focusNodeId]
    val screenCenter = Offset(canvasSize.width / 2f, canvasSize.height / 2f)


    // Offset state
    var offset by remember { mutableStateOf(Offset.Zero) }
    var hasCentered by remember { mutableStateOf(false) } // Prevent re-centering on recomposition

    LaunchedEffect(key1 = hasCentered, key2 = focusPos, key3 = canvasSize) {
        if (!hasCentered && focusPos != null && canvasSize != IntSize.Zero) {
            // Don't multiply by scale here
            offset = Offset(
                x = canvasSize.width / 2f - focusPos.x * scale,
                y = canvasSize.height / 2f - focusPos.y * scale
            )
            hasCentered = true
        }
    }


    // Gesture detection
    val pointerModifier = Modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            scale *= zoom
            offset += pan
        }
    }

    val gestureModifier = Modifier.pointerInput(scale, offset) {
        detectTapGestures(onTap = { tapOffset ->
            // Convert tapOffset from screen space to graph space
            val transformedTap = (tapOffset - offset) / scale

            // Check if it hits a node
            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            clickedNode?.let {
                // 🔥 Node was clicked!
                //TODO
//                onAddClick() // or whatever you want to do

                val pos = nodePositions[it.id] ?: return@let
                offset = screenCenter - pos * scale
            }
        }, onLongPress = { tapOffset ->
            val transformedTap = (tapOffset - offset) / scale
            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            clickedNode?.let {
//                    onEditClick(it.entity) // 👈 your long-press handler
            }
        })
    }

    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(scrollBehavior = topAppBarScrollBehavior, title = {
                Text(text = "asd")
            }, actions = {
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Filled.Settings, contentDescription = "Settings"
                    )
                }
            })
        },
        bottomBar = {
            BottomAppBar(floatingActionButton = {
                FloatingActionButton(
                    onClick = onAddClick,
                    containerColor = BottomAppBarDefaults.bottomAppBarFabColor,
                    elevation = FloatingActionButtonDefaults.bottomAppBarFabElevation(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add, contentDescription = "Add"
                    )
                }
            }, actions = {
                IconButton(onClick = onMapClick, enabled = false) {
                    Icon(
                        // TODO add real map icon here
                        imageVector = Icons.Filled.Home, contentDescription = "Home"
                    )
                }
                IconButton(onClick = onListClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List, contentDescription = "List"
                    )
                }
            })
        },
    ) { paddingValues ->
        Box(
            modifier = modifier
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
                .onSizeChanged { canvasSize = it } // ✅ Captures layout size
                .then(pointerModifier)
                .then(gestureModifier)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                withTransform({
                    translate(offset.x, offset.y)
                    scale(scale, scale)
                }) {
                    // Draw edges
                    edges.forEach { edge ->
                        val from = nodePositions[edge.from] ?: Offset.Zero
                        val to = nodePositions[edge.to] ?: Offset.Zero
                        drawLine(
                            color = edgeColor, start = from, end = to, strokeWidth = 4f
                        )
                    }

                    // Draw nodes
                    nodes.forEach { node ->
                        val pos = nodePositions[node.id] ?: Offset.Zero

                        drawCircle(
                            color = nodeColor,
                            radius = nodeRadius,
                            center = pos,

                            )

                        drawContext.canvas.nativeCanvas.apply {
                            val textPaint = Paint().apply {
                                isAntiAlias = true
                                textAlign = Paint.Align.CENTER
                                textSize = 32f
                                color = labelColor.toArgb()
                            }
                            drawText(
                                node.label,
                                pos.x,
                                pos.y + textPaint.textSize / 3, // Vertical centering adjustment
                                textPaint
                            )
                        }
                    }
                }
            }
        }
    }
}

fun generateNodePositions(nodes: List<Node>, spacing: Float): Map<String, Offset> {
    val columns = 4
    return nodes.mapIndexed { index, node ->
        val row = index / columns
        val col = index % columns
        node.id to Offset(150f + col * spacing, 150f + row * spacing)
    }.toMap()
}

fun calculateForceDirectedLayout(
    nodes: List<Node>,
    edges: List<Edge>,
    width: Float = 2000f,
    height: Float = 2000f,
    iterations: Int = 100,
    repulsion: Float = 50000f,
    springLength: Float = 300f,
    springStrength: Float = 0.01f
): Map<String, Offset> {
    val rand = Random(System.currentTimeMillis())

    // Start with random positions
    val positions =
        nodes.associate { it.id to Offset(rand.nextFloat() * width, rand.nextFloat() * height) }
            .toMutableMap()

    // Initialize velocities
    val velocities = nodes.associate { it.id to Offset.Zero }.toMutableMap()

    repeat(iterations) {
        val forces = mutableMapOf<String, Offset>()

        // Initialize all forces to zero
        nodes.forEach { node -> forces[node.id] = Offset.Zero }

        // Repulsion force (Coulomb's Law)
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val nodeA = nodes[i]
                val nodeB = nodes[j]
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

        // Spring (attraction) force for each edge (Hooke's Law)
        for (edge in edges) {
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

        // Update velocities and positions
        nodes.forEach { node ->
            val id = node.id
            val force = forces[id]!!
            val velocity = (velocities[id]!! + force) * 0.85f // dampening
            velocities[id] = velocity
            positions[id] = positions[id]!! + velocity
        }
    }

    return positions
}


data class Node(val id: String, val label: String)
data class Edge(val from: String, val to: String)

fun generateRandomGraph(
    nodeCount: Int = 10, edgeCount: Int = 15
): Pair<List<Node>, List<Edge>> {
    val alphabet = ('A'..'Z').toList()

    // Generate nodes with unique IDs and labels
    val nodes = List(nodeCount) { index ->
        val label = if (index < alphabet.size) {
            "Node ${alphabet[index]}"
        } else {
            "Node ${alphabet[index % alphabet.size]}${index / alphabet.size}"
        }
        Node(id = label, label = label)
    }

    // Generate random edges (undirected for simplicity, no self-loops or duplicates)
    val existingEdges = mutableSetOf<Pair<String, String>>()
    val edges = mutableListOf<Edge>()

    val allNodeIds = nodes.map { it.id }

    val rand = java.util.Random()

    while (edges.size < edgeCount) {
        val from = allNodeIds[rand.nextInt(nodeCount)]
        val to = allNodeIds[rand.nextInt(nodeCount)]

        if (from != to && !existingEdges.contains(from to to) && !existingEdges.contains(to to from)) {
            edges.add(Edge(from, to))
            existingEdges.add(from to to)
        }
    }

    return nodes to edges
}