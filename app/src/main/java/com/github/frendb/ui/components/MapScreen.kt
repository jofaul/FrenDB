package com.github.frendb.ui.components

import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.uuid.Uuid
import androidx.core.graphics.withSave
import com.github.frendb.model.Connection
import kotlin.collections.mapNotNull

enum class GraphViewMode {
    WhoKnowsWho, Full
}

@Composable
fun MapScreen(
    onListClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAddClick: () -> Unit,
    onEntityClick: (Entity) -> Unit,
    onEditClick: (Entity) -> Unit,
    onDeleteClick: (Entity) -> Unit,
    modifier: Modifier = Modifier,
    userId: Uuid? = null,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val uiState by viewModel.mapScreenUiState.collectAsState()
    var mode by remember { mutableStateOf(GraphViewMode.WhoKnowsWho) }

    val nodes by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(
            toNodes(
                uiState.entities, mode
            )
        )
    }
    val edges by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(
            toEdges(
                uiState.entities, uiState.connections, mode
            )
        )
    }

    val typeToIconMapping: Map<String, ImageBitmap> = mapOf(
        NodeType.Person.toString() to ImageBitmap.imageResource(R.drawable.img_person),
        NodeType.School.toString() to ImageBitmap.imageResource(R.drawable.img_school),
        NodeType.Work.toString() to ImageBitmap.imageResource(R.drawable.img_work),
        NodeType.Party.toString() to ImageBitmap.imageResource(R.drawable.img_party)
    )

    var scale by remember { mutableFloatStateOf(1f) }

    var selectedNode by remember { mutableStateOf<Node?>(null) }

    val nodeRadius = 80f
    val nodePositions = remember(nodes) { calculateForceDirectedLayout(nodes, edges) }
    val nodeColor = MaterialTheme.colorScheme.primary
    val contextNodeColor = MaterialTheme.colorScheme.secondary
    val edgeColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    val labelColor = MaterialTheme.colorScheme.onPrimary
    val contextLabelColor = MaterialTheme.colorScheme.onSecondary

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val currentUserId by viewModel.currentUserId.collectAsState()
    val effectiveUserId = currentUserId ?: userId
    val focusPos = effectiveUserId?.let { nodePositions[it] }
    val screenCenter = Offset(canvasSize.width / 2f, canvasSize.height / 2f)

    val offset = remember {
        Animatable(Offset.Zero, Offset.VectorConverter)
    }

    val scope = rememberCoroutineScope()

    // Initial camera: focus on the current user, or fit the whole map,
    // or fit the densest cluster if the map is too large.
    LaunchedEffect(mode, canvasSize, effectiveUserId, nodes.size) {
        if (canvasSize == IntSize.Zero || nodes.isEmpty()) return@LaunchedEffect

        scope.launch {
            if (focusPos != null) {
                // 1. Focus on the user entity
                scale = 1f
                offset.animateTo(
                    Offset(
                        x = canvasSize.width / 2f - focusPos.x,
                        y = canvasSize.height / 2f - focusPos.y,
                    ),
                    animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing)
                )
            } else {
                // 2. No user: fit all nodes, or the densest cluster if too large
                val (fitScale, fitOffset) = fitToNodes(nodePositions, canvasSize)
                if (fitScale >= MIN_FIT_SCALE || nodes.size <= MAX_FIT_NODES) {
                    scale = fitScale
                    offset.animateTo(fitOffset, animationSpec = tween(500, easing = FastOutSlowInEasing))
                } else {
                    val clusterIds = findDensestCluster(nodes, edges)
                    val clusterPositions = nodePositions.filterKeys { it in clusterIds }
                    val (clusterScale, clusterOffset) = fitToNodes(clusterPositions, canvasSize)
                    scale = clusterScale
                    offset.animateTo(clusterOffset, animationSpec = tween(500, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    val labelPaint = TextPaint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        textSize = 32f
        color = labelColor.toArgb()
    }

    val contextLabelPaint = TextPaint().apply {
        isAntiAlias = true
        textAlign = Paint.Align.CENTER
        textSize = 32f
        color = contextLabelColor.toArgb()
    }

    var menuVisible by remember { mutableStateOf(false) }
    var menuPosition by remember { mutableStateOf(Offset.Zero) }
    var menuNode by remember { mutableStateOf<Node?>(null) }

    // Gesture detection
    val pointerModifier = Modifier.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            scale *= zoom

            scope.launch {
                offset.stop() // Cancel ongoing animation
                offset.snapTo(offset.value + pan) // Instantly update both x and y
            }
        }
    }

    val gestureModifier = Modifier.pointerInput(scale, offset) {
        detectTapGestures(onTap = { tapOffset ->
            val transformedTap = (tapOffset - offset.value) / scale

            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            if (clickedNode != null) {
                selectedNode = clickedNode

                val pos = nodePositions[clickedNode.id] ?: return@detectTapGestures
                val target = screenCenter - pos * scale
                scope.launch {
                    offset.animateTo(
                        target,
                        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing)
                    )
                }
            } else {
                // Tap outside a node: hide the label
                selectedNode = null
            }
        }, onLongPress = { tapOffset ->
            val transformedTap = (tapOffset - offset.value) / scale
            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            clickedNode?.let {
                selectedNode = null
                menuNode = it
                menuPosition = tapOffset
                menuVisible = true
            }
        })
    }


    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        topBar = {
            TopAppBar(scrollBehavior = topAppBarScrollBehavior, title = {
                Text(text = stringResource(R.string.title_map))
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
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add, contentDescription = "Add"
                    )
                }
            }, actions = {
                IconButton(onClick = {}, enabled = false) {
                    Icon(
                        imageVector = Icons.Filled.Map,
                        contentDescription = "Map",
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(onClick = onListClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = "List",
                        modifier = Modifier.size(28.dp),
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

            // Floating mode switch at the top-center of the map
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .shadow(4.dp, RoundedCornerShape(24.dp)),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
            ) {
                Switch(
                    checked = mode == GraphViewMode.Full,
                    onCheckedChange = { checked ->
                        mode = if (checked) GraphViewMode.Full else GraphViewMode.WhoKnowsWho
                    },
                    thumbContent = {
                        Icon(
                            imageVector = if (mode == GraphViewMode.Full) Icons.Default.AccountTree
                            else Icons.Default.People,
                            contentDescription = stringResource(R.string.toggle_view),
                            modifier = Modifier.size(14.dp),
                        )
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                withTransform({
                    val offsetValue = offset.value
                    translate(offsetValue.x, offsetValue.y)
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
                        val radius = nodeRadius
                        val labelMaxWidth = radius * 2 - 16f // padding
                        val icon = typeToIconMapping[node.type]

                        drawIntoCanvas { canvas ->
                            val nativeCanvas = canvas.nativeCanvas

                            val isContext = node.type != NodeType.Person.toString()
                            val paintColor = if (isContext) contextNodeColor else nodeColor
                            val shape = if (isContext) "square" else "circle"
                            val textPaint = if (isContext) contextLabelPaint else labelPaint

                            val frameworkPaint = Paint().apply {
                                isAntiAlias = true
                                color = paintColor.toArgb()
                                setShadowLayer(12f, 0f, 4f, Color.Black.copy(alpha = 0.3f).toArgb())
                            }

                            // Truncate label based on available width
                            val truncatedLabel = truncateLabel(node.label, labelMaxWidth, labelPaint)

                            nativeCanvas.withSave {
                                if (shape == "circle") {
                                    nativeCanvas.drawCircle(pos.x, pos.y, radius, frameworkPaint)
                                } else {
                                    nativeCanvas.drawRect(
                                        pos.x - radius, pos.y - radius, pos.x + radius, pos.y + radius, frameworkPaint
                                    )
                                }

                                // Draw the label text vertically centered in the circle
                                val yOffset = textPaint.fontMetrics.let { fm ->
                                    // Center the text vertically using font metrics
                                    -(fm.ascent + fm.descent) / 2
                                }

                                nativeCanvas.drawText(
                                    truncatedLabel, pos.x, pos.y + yOffset, textPaint
                                )

                                icon?.let {
                                    val iconSize = 16.dp.toPx()
                                    val iconLeft = pos.x - iconSize / 2
                                    val iconTop =
                                        pos.y - nodeRadius + 8f // position near top inside node

                                    drawImage(
                                        image = it,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(it.width, it.height),
                                        dstOffset = IntOffset(iconLeft.toInt(), iconTop.toInt()),
                                        dstSize = IntSize(iconSize.toInt(), iconSize.toInt()),
                                        colorFilter = ColorFilter.tint(textPaint.color.let { c -> Color(c) })
                                    )
                                }
                            }
                        }
                    }

                }
            }

            selectedNode?.let { node ->
                val pos = nodePositions[node.id]
                if (pos != null) {
                    val screenX = pos.x * scale + offset.value.x
                    val screenY = pos.y * scale + offset.value.y

                    // Animate label appearance (fade-in)
                    val alphaAnim by animateFloatAsState(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 200),
                        label = "LabelFade"
                    )

                    // Smart label offset: show above the node
                    val labelOffsetX = screenX.toInt()
                    val labelOffsetY = (screenY - nodeRadius - 48f).toInt() // 48dp above the node

                    Surface(
                        modifier = Modifier
                            .offset { IntOffset(labelOffsetX, labelOffsetY) }
                            .alpha(alphaAnim)
                            .shadow(8.dp, shape = RoundedCornerShape(12.dp))
                            .clickable {
                                val entity = uiState.entities.find { it.id == node.id }
                                if (entity != null) onEntityClick(entity)
                            },
                        tonalElevation = 6.dp,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .wrapContentWidth(), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = node.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = menuVisible,
                onDismissRequest = { menuVisible = false },
                offset = DpOffset(
                    x = with(LocalDensity.current) { menuPosition.x.toDp() },
                    y = with(LocalDensity.current) { menuPosition.y.toDp() })
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_edit)) },
                    onClick = {
                        menuNode?.let { node ->
                            uiState.entities.find { it.id == node.id }?.let { onEditClick(it) }
                        }
                        menuVisible = false
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete)) },
                    onClick = {
                        menuNode?.let { node ->
                            uiState.entities.find { it.id == node.id }?.let { onDeleteClick(it) }
                        }
                        menuVisible = false
                    }
                )
            }

        }
    }
}

fun truncateLabel(label: String, maxWidthPx: Float, paint: TextPaint?): String {
    return TextUtils.ellipsize(label, paint, maxWidthPx, TextUtils.TruncateAt.END).toString()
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
): Map<Uuid, Offset> {
    val rand = Random(System.currentTimeMillis())

    // Start with random positions
    val positions =
        nodes.associate { it.id to Offset(rand.nextFloat() * width, rand.nextFloat() * height) }
            .toMutableMap()

    // Initialize velocities
    val velocities = nodes.associate { it.id to Offset.Zero }.toMutableMap()

    repeat(iterations) {
        val forces = mutableMapOf<Uuid, Offset>()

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
        for ((from, to) in edges) {
            val fromPos = positions[from]!!
            val toPos = positions[to]!!
            val delta = toPos - fromPos
            val distance = max(delta.getDistance(), 0.01f)
            val forceMagnitude = springStrength * (distance - springLength)
            val direction = delta / distance
            val force = direction * forceMagnitude

            forces[from] = forces[from]!! + force
            forces[to] = forces[to]!! - force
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

private fun toEdges(
    entities: List<Entity>, connections: List<Connection>, mode: GraphViewMode
): List<Edge> {
    if (mode == GraphViewMode.Full) {
        return connections.map {
            Edge(it.entityA, it.connectingEntity)
            Edge(it.connectingEntity, it.entityB)
        }
    }

    val idToEntity = entities.associateBy { it.id }

    return connections.mapNotNull {
        if (idToEntity[it.entityA]?.type == NodeType.Person.toString() && idToEntity[it.entityA]?.type == NodeType.Person.toString()) {
            Edge(it.entityA, it.entityB)
        } else null
    }
}

private fun toNodes(
    entities: List<Entity>, mode: GraphViewMode
): List<Node> {
    return when (mode) {
        GraphViewMode.WhoKnowsWho -> entities.filter { it.type == NodeType.Person.toString() }.map {
            Node(id = it.id, label = getLabel(it), type = it.type)
        }

        GraphViewMode.Full -> entities.map {
            Node(id = it.id, label = getLabel(it), type = it.type)
        }
    }
}

private fun getLabel(entity: Entity): String {
    // TODO actual handling of length etc
    // shorten to Max M. e.g.?
    return entity.name
}

// --- Camera fitting helpers ---

/** Minimum scale at which fitting the whole map is still readable. */
private const val MIN_FIT_SCALE = 0.15f

/** Maximum node count for which we always try to fit the whole map. */
private const val MAX_FIT_NODES = 40

/** Computes scale + offset to fit all given positions into the canvas. */
private fun fitToNodes(
    positions: Map<Uuid, Offset>,
    canvasSize: IntSize,
): Pair<Float, Offset> {
    if (positions.isEmpty() || canvasSize == IntSize.Zero) return 1f to Offset.Zero
    val minX = positions.values.minOf { it.x }
    val maxX = positions.values.maxOf { it.x }
    val minY = positions.values.minOf { it.y }
    val maxY = positions.values.maxOf { it.y }
    val bboxW = max(maxX - minX, 1f)
    val bboxH = max(maxY - minY, 1f)
    val scale = min(canvasSize.width / bboxW, canvasSize.height / bboxH) * 0.85f
    val centerX = (minX + maxX) / 2f
    val centerY = (minY + maxY) / 2f
    val offset = Offset(
        x = canvasSize.width / 2f - centerX * scale,
        y = canvasSize.height / 2f - centerY * scale,
    )
    return Pair(scale, offset)
}

/** Finds the densest friend group: the node with the highest degree plus its neighbors. */
private fun findDensestCluster(nodes: List<Node>, edges: List<Edge>): Set<Uuid> {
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
