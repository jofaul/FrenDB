package com.github.frendb.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.uuid.Uuid

/** Test tag of the spinner shown while the map layout is computed. */
const val MAP_LOADING_TAG = "map_loading"

/** Alpha of map elements outside the current selection's neighborhood. */
private const val DIM_ALPHA = 0.14f

/** Labels shrink with the camera when zoomed out, down to this fraction. */
private const val MIN_LABEL_SCALE = 0.75f

/** Upper bound for how much extra room the layout reserves for labels. */
private const val MAX_LABEL_INFLATION = 2f

private fun labelScaleAt(zoom: Float): Float = zoom.coerceIn(MIN_LABEL_SCALE, 1f)

internal fun iconForType(type: String): ImageVector = when (type) {
    NodeType.Person.toString() -> Icons.Filled.Person
    NodeType.School.toString() -> Icons.Filled.School
    NodeType.Work.toString() -> Icons.Filled.Work
    NodeType.Party.toString() -> Icons.Filled.Celebration
    NodeType.Place.toString() -> Icons.Filled.Place
    else -> Icons.Filled.Category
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
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    userId: Uuid? = null,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val uiState by viewModel.mapScreenUiState.collectAsState()
    var mode by rememberSaveable { mutableStateOf(GraphViewMode.WhoKnowsWho) }

    val nodes by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(toNodes(uiState.entities, mode))
    }
    val edges by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(toEdges(uiState.entities, uiState.connections, mode))
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // --- Geometry ---
    // World units are pixels at camera scale 1, so labels (drawn at constant
    // screen size) fit exactly into the space the layout reserves for them.
    val baseRadius = with(density) { 18.dp.toPx() }
    val edgeLength = with(density) { 110.dp.toPx() }
    val labelGap = with(density) { 4.dp.toPx() }
    val chipPadH = with(density) { 8.dp.toPx() }
    val chipPadV = with(density) { 3.dp.toPx() }

    val degreeById = remember(edges) { degreesOf(edges) }
    fun radiusOf(id: Uuid): Float = nodeRadiusFor(degreeById[id] ?: 0, baseRadius)

    // --- Labels (measured once per content/theme change) ---
    val labelColor = MaterialTheme.colorScheme.onSurface
    val textMeasurer = rememberTextMeasurer()
    val personLabelStyle = remember(labelColor) {
        TextStyle(color = labelColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
    val contextLabelStyle = remember(labelColor) {
        TextStyle(color = labelColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    val labelMaxWidthPx = with(density) { 140.dp.toPx() }.toInt()
    val labelLayouts: Map<Uuid, TextLayoutResult> =
        remember(nodes, personLabelStyle, contextLabelStyle, labelMaxWidthPx) {
            nodes.associate { node ->
                val style = if (node.type == NodeType.Person.toString()) personLabelStyle else contextLabelStyle
                node.id to textMeasurer.measure(
                    node.label,
                    style,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = labelMaxWidthPx),
                )
            }
        }
    val chipHeight = (labelLayouts.values.firstOrNull()?.size?.height?.toFloat()
        ?: with(density) { 16.sp.toPx() }) + 2 * chipPadV

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val canvasReady = canvasSize != IntSize.Zero
    val portrait = canvasSize.width <= canvasSize.height

    // --- Layout ---
    // Runs off the main thread. Each mode warm-starts from its own previous
    // result, so edits don't reshuffle the map and switching modes back and
    // forth always shows the same picture.
    var nodePositions by remember { mutableStateOf<Map<Uuid, Offset>>(emptyMap()) }
    var layoutNodes by remember { mutableStateOf<List<Node>?>(null) }
    val positionsByMode = remember { mutableMapOf<GraphViewMode, Map<Uuid, Offset>>() }
    LaunchedEffect(nodes, edges, labelLayouts, canvasReady, portrait) {
        if (!canvasReady) return@LaunchedEffect
        val style = LayoutStyle(
            edgeLength = edgeLength,
            nodeRadius = baseRadius,
            labelGap = labelGap,
            labelHeight = chipHeight,
            nodePadding = with(density) { 8.dp.toPx() },
            componentGap = with(density) { 56.dp.toPx() },
            aspectRatio = canvasSize.width.toFloat() / canvasSize.height,
        )
        val labelWidths = labelLayouts.mapValues { it.value.size.width + 2 * chipPadH }
        val layoutMode = mode
        val warmStart = positionsByMode[layoutMode]
        val size = canvasSize
        val result = withContext(Dispatchers.Default) {
            // Labels have a (nearly) constant screen size, so the world space
            // they need grows as the camera zooms out to fit the map. Lay out,
            // see how far the fit zooms out, and lay out again with label
            // boxes sized for that zoom, so labels fit where people look.
            var inflation = 1f
            var positions = calculateMapLayout(nodes, edges, style, labelWidths, warmStart)
            repeat(2) {
                val fitMargin = style.nodeRadius * 1.6f + style.labelGap + style.labelHeight
                val (fitScale, _) = fitToNodes(positions, size, fitMargin * inflation)
                val needed = (labelScaleAt(fitScale) / fitScale * 1.05f).coerceIn(1f, MAX_LABEL_INFLATION)
                if (needed <= inflation * 1.05f) return@repeat
                inflation = needed
                positions = calculateMapLayout(
                    nodes,
                    edges,
                    style.copy(
                        labelGap = style.labelGap * inflation,
                        labelHeight = style.labelHeight * inflation,
                        nodePadding = style.nodePadding * inflation,
                    ),
                    labelWidths.mapValues { it.value * inflation },
                    warmStart,
                )
            }
            positions
        }
        positionsByMode[layoutMode] = result
        nodePositions = result
        layoutNodes = nodes
    }
    // Only draw positions that belong to the nodes currently shown.
    val layoutReady = layoutNodes == nodes && nodePositions.isNotEmpty()

    // --- Camera ---
    val minScale = 0.02f
    val maxScale = 6f
    var scale by remember { mutableFloatStateOf(1f) }
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }

    val currentUserId by viewModel.currentUserId.collectAsState()
    val effectiveUserId = currentUserId ?: userId

    // --- Selection: tap a node to highlight who and what it connects to ---
    var selectedId by remember { mutableStateOf<Uuid?>(null) }
    LaunchedEffect(nodes) {
        if (selectedId != null && nodes.none { it.id == selectedId }) selectedId = null
    }
    val highlight = remember(selectedId, uiState.connections, mode) {
        selectedId?.let { highlightFor(it, uiState.connections, mode) }
    }
    // Fade between plain and highlighted rendering instead of snapping.
    val highlightProgress by animateFloatAsState(
        targetValue = if (highlight != null) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "highlight",
    )
    val activeHighlight = highlight
    fun emphasis(inHighlight: Boolean): Float =
        if (inHighlight || activeHighlight == null) 1f else 1f - (1f - DIM_ALPHA) * highlightProgress

    // --- Colors ---
    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.background.luminance() < 0.5f
    val personColor = colorScheme.primary
    fun fillColorOf(type: String): Color =
        if (type == NodeType.Person.toString()) personColor else entityTypeColor(type, isDark)
    val neutralEdgeColor = colorScheme.onSurfaceVariant
    val labelChipColor = colorScheme.surfaceContainerHigh
    val labelOutlineColor = colorScheme.outlineVariant
    val ringColor = colorScheme.onSurface
    val gridColor = colorScheme.onBackground
    val shadowColor = Color.Black.copy(alpha = if (isDark) 0.35f else 0.18f)

    // --- Icons ---
    val iconTypes = listOf(
        NodeType.Person, NodeType.School, NodeType.Work, NodeType.Party, NodeType.Place,
    ).map { it.toString() }
    val iconsByType: Map<String, VectorPainter> = iconTypes.associateWith { rememberVectorPainter(iconForType(it)) }
    val fallbackIcon = rememberVectorPainter(Icons.Filled.Category)

    // --- Long-press context menu state ---
    var menuVisible by remember { mutableStateOf(false) }
    var menuPosition by remember { mutableStateOf(Offset.Zero) }
    var menuNode by remember { mutableStateOf<Node?>(null) }

    // --- Label visibility (hysteresis + fade so the threshold cannot strobe) ---
    var labelsOn by remember { mutableStateOf(true) }
    val labelAlpha by animateFloatAsState(
        targetValue = if (labelsOn) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "labelAlpha",
    )
    // Labels appear once a node is big enough on screen to belong to them.
    val labelZoomThreshold = with(density) { 7.dp.toPx() } / baseRadius
    LaunchedEffect(labelZoomThreshold) {
        snapshotFlow { scale }
            .collect { s ->
                val on = if (labelsOn) s >= labelZoomThreshold * 0.85f else s >= labelZoomThreshold * 1.15f
                if (on != labelsOn) labelsOn = on
            }
    }

    // --- Gestures ---
    val transformableState = rememberTransformableState {
            centroid: Offset, zoomChange: Float, panChange: Offset, _ ->
        val oldScale = scale
        val newScale = (oldScale * zoomChange).coerceIn(minScale, maxScale)
        val zoomRatio = newScale / oldScale
        val newOffset = centroid - (centroid - offset.value) * zoomRatio + panChange
        scale = newScale
        // UNDISPATCHED: apply the offset on the same stack as the scale write,
        // so the camera never renders one frame with new scale + old offset.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            offset.stop()
            offset.snapTo(newOffset)
        }
    }

    val minTapPx = with(density) { 24.dp.toPx() }

    fun nodeAt(screenPos: Offset): Node? {
        if (!layoutReady || scale <= 0f) return null
        val world = (screenPos - offset.value) / scale
        val tolerance = max(baseRadius * 1.3f, minTapPx / scale)
        return hitTestNode(nodes, nodePositions, world, tolerance)
    }

    fun entityOf(id: Uuid): Entity? = uiState.entities.find { it.id == id }

    val pointerModifier = Modifier.pointerInput(nodes, nodePositions) {
        detectTapGestures(
            onTap = { tapPos ->
                val node = nodeAt(tapPos)
                when {
                    node == null -> selectedId = null
                    node.id == selectedId -> entityOf(node.id)?.let(onEntityClick)
                    else -> selectedId = node.id
                }
            },
            onLongPress = { pos ->
                nodeAt(pos)?.let { node ->
                    menuNode = node
                    menuPosition = pos
                    menuVisible = true
                }
            },
        )
    }

    // Initial camera: focus on the current user, or fit the whole map,
    // or fit the densest cluster if the map is too large.
    val currentNodes by rememberUpdatedState(nodes)
    LaunchedEffect(mode, canvasSize, effectiveUserId, nodes.size) {
        if (canvasSize == IntSize.Zero) return@LaunchedEffect
        // Wait for the asynchronous layout of the current nodes to land.
        snapshotFlow { layoutNodes == currentNodes && nodePositions.isNotEmpty() }.first { it }
        if (currentNodes.isEmpty()) return@LaunchedEffect

        // Leave room for the hub radius and the label below each node.
        val widestLabel = labelLayouts.values.maxOfOrNull { it.size.width + 2 * chipPadH } ?: 0f
        val fitMargin = max(baseRadius * 1.6f + labelGap + chipHeight, widestLabel / 2f)
        val focusPos = effectiveUserId?.let { nodePositions[it] }
        if (focusPos != null) {
            scale = 1f
            offset.animateTo(
                Offset(
                    x = canvasSize.width / 2f - focusPos.x,
                    y = canvasSize.height / 2f - focusPos.y,
                ),
                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
            )
        } else {
            val (fullFitScale, _) = fitToNodes(nodePositions, canvasSize, fitMargin)
            val subset = if (fullFitScale >= MIN_FIT_SCALE || currentNodes.size <= MAX_FIT_NODES) {
                nodePositions
            } else {
                val clusterIds = findDensestCluster(currentNodes, edges)
                nodePositions.filterKeys { it in clusterIds }
            }
            val (fitScale, _) = fitToNodes(subset, canvasSize, fitMargin)
            // Never blow a small map up beyond its natural size.
            val targetScale = fitScale.coerceIn(minScale, min(maxScale, 1.4f))
            val targetOffset = centerCameraOn(subset, targetScale, canvasSize)
            scale = targetScale
            offset.animateTo(
                targetOffset,
                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
            )
        }
    }

    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(scrollBehavior = topAppBarScrollBehavior, title = {
                Text(text = stringResource(R.string.title_map))
            }, actions = {
                SingleChoiceSegmentedButtonRow {
                    SegmentedButton(
                        selected = mode == GraphViewMode.WhoKnowsWho,
                        onClick = { mode = GraphViewMode.WhoKnowsWho },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.Default.People,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.map_mode_people)) },
                    )
                    SegmentedButton(
                        selected = mode == GraphViewMode.Full,
                        onClick = { mode = GraphViewMode.Full },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        icon = {
                            Icon(
                                imageVector = Icons.Default.AccountTree,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = { Text(stringResource(R.string.map_mode_full)) },
                    )
                }
                IconButton(onClick = onSettingsClick) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.title_settings),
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
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.action_add),
                    )
                }
            }, actions = {
                IconButton(onClick = {}, enabled = false) {
                    Icon(
                        imageVector = Icons.Filled.Map,
                        contentDescription = stringResource(R.string.action_map),
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(onClick = onListClick) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.List,
                        contentDescription = stringResource(R.string.action_list),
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
                .onSizeChanged { canvasSize = it }
                .transformable(transformableState)
                .then(pointerModifier)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (!layoutReady || scale <= 0f) return@Canvas

                val zoom = scale
                val translate = offset.value
                val minScreenRadius = MIN_NODE_SCREEN_RADIUS

                // Nodes keep a minimum on-screen size so the map stays
                // readable when zoomed far out; hubs keep their relative size.
                fun drawRadiusOf(id: Uuid): Float {
                    val r = radiusOf(id)
                    return max(r, minScreenRadius * (r / baseRadius) / zoom)
                }

                // World-space viewport used for culling.
                val worldLeft = -translate.x / zoom
                val worldTop = -translate.y / zoom
                val viewportWidth = size.width / zoom
                val viewportHeight = size.height / zoom
                val cullMargin = drawRadiusOf(nodes.firstOrNull()?.id ?: return@Canvas) * 3f

                fun inViewport(p: Offset): Boolean =
                    p.x > worldLeft - cullMargin &&
                        p.x < worldLeft + viewportWidth + cullMargin &&
                        p.y > worldTop - cullMargin &&
                        p.y < worldTop + viewportHeight + cullMargin

                val nodeById = nodes.associateBy { it.id }

                withTransform({
                    translate(translate.x, translate.y)
                    // Pivot must be the origin: labels, hit-testing and the pinch
                    // camera all assume screen = world * zoom + translate.
                    scale(zoom, zoom, Offset.Zero)
                }) {
                    // Faint world-space grid; fades out when zoomed far out.
                    val gridAlpha = GRID_MAX_ALPHA *
                        ((zoom - GRID_FADE_START) / (GRID_FADE_END - GRID_FADE_START)).coerceIn(0f, 1f)
                    if (gridAlpha > 0.01f) {
                        val spacing = GRID_SPACING
                        val gridStroke = max(1f, 1.dp.toPx() / zoom)
                        val color = gridColor.copy(alpha = gridAlpha)
                        var gx = worldLeft - (worldLeft % spacing)
                        while (gx <= worldLeft + viewportWidth) {
                            drawLine(color, Offset(gx, worldTop), Offset(gx, worldTop + viewportHeight), gridStroke)
                            gx += spacing
                        }
                        var gy = worldTop - (worldTop % spacing)
                        while (gy <= worldTop + viewportHeight) {
                            drawLine(color, Offset(worldLeft, gy), Offset(worldLeft + viewportWidth, gy), gridStroke)
                            gy += spacing
                        }
                    }

                    // Edges: colored by the context they go through (Full mode),
                    // thicker when they stand for several connections, and
                    // highlighted ones drawn last so they sit on top.
                    val baseEdgeWidth = 1.5.dp.toPx()
                    val sortedEdges = if (activeHighlight == null) edges else {
                        edges.sortedBy { activeHighlight.containsEdge(it.from, it.to) }
                    }
                    sortedEdges.forEach { edge ->
                        val from = nodePositions[edge.from] ?: return@forEach
                        val to = nodePositions[edge.to] ?: return@forEach
                        if (!inViewport(from) && !inViewport(to)) return@forEach
                        val fromNode = nodeById[edge.from] ?: return@forEach
                        val toNode = nodeById[edge.to] ?: return@forEach
                        val contextType = listOf(fromNode.type, toNode.type)
                            .firstOrNull { it != NodeType.Person.toString() }
                        val inHighlight = activeHighlight?.containsEdge(edge.from, edge.to) == true
                        val color = contextType?.let { entityTypeColor(it, isDark) } ?: neutralEdgeColor
                        val baseAlpha = if (contextType != null) 0.6f else 0.45f
                        val alpha = if (inHighlight) {
                            baseAlpha + (0.95f - baseAlpha) * highlightProgress
                        } else {
                            baseAlpha * emphasis(false)
                        }
                        val widthScreen = (baseEdgeWidth * (1f + 0.7f * (edge.weight - 1)))
                            .coerceAtMost(4.5.dp.toPx()) * if (inHighlight) 1f + 0.5f * highlightProgress else 1f
                        val delta = to - from
                        val dist = max(delta.getDistance(), 0.01f)
                        val unit = delta / dist
                        drawLine(
                            color = color.copy(alpha = alpha),
                            start = from + unit * drawRadiusOf(edge.from),
                            end = to - unit * drawRadiusOf(edge.to),
                            strokeWidth = widthScreen / zoom,
                        )
                    }

                    // Nodes
                    val borderWidth = 1.dp.toPx() / zoom
                    nodes.forEach { node ->
                        val pos = nodePositions[node.id] ?: return@forEach
                        if (!inViewport(pos)) return@forEach

                        val radius = drawRadiusOf(node.id)
                        val isContext = node.type != NodeType.Person.toString()
                        val mainColor = fillColorOf(node.type)
                        val icon = iconsByType[node.type] ?: fallbackIcon
                        val iconTint = contentColorOn(mainColor)
                        val nodeAlpha = emphasis(activeHighlight?.nodes?.contains(node.id) == true)
                        val isSelected = node.id == selectedId

                        // Selection halo.
                        if (isSelected) {
                            drawCircle(
                                color = mainColor.copy(alpha = 0.28f * highlightProgress),
                                radius = radius * 1.55f,
                                center = pos,
                            )
                        }

                        // Soft drop shadow lifts the node off the background.
                        drawCircle(
                            color = shadowColor,
                            radius = radius,
                            center = pos + Offset(0f, radius * 0.12f),
                            alpha = nodeAlpha,
                        )

                        val fill = Brush.linearGradient(
                            colors = listOf(lerp(mainColor, Color.White, 0.22f), mainColor),
                            start = Offset(pos.x - radius, pos.y - radius),
                            end = Offset(pos.x + radius, pos.y + radius),
                        )
                        if (isContext) {
                            // Contexts are rounded squares: shape tells them apart
                            // from people even without color.
                            val side = radius * 0.92f
                            val topLeft = Offset(pos.x - side, pos.y - side)
                            val rectSize = Size(side * 2f, side * 2f)
                            val corner = CornerRadius(side * 0.38f, side * 0.38f)
                            drawRoundRect(brush = fill, topLeft = topLeft, size = rectSize, cornerRadius = corner, alpha = nodeAlpha)
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.25f),
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = corner,
                                style = Stroke(borderWidth),
                                alpha = nodeAlpha,
                            )
                        } else {
                            drawCircle(brush = fill, radius = radius, center = pos, alpha = nodeAlpha)
                            drawCircle(
                                color = Color.White.copy(alpha = 0.25f),
                                radius = radius,
                                center = pos,
                                style = Stroke(borderWidth),
                                alpha = nodeAlpha,
                            )
                        }

                        // The current user gets a ring, so "me" is easy to find.
                        if (node.id == effectiveUserId) {
                            drawCircle(
                                color = ringColor,
                                radius = radius + 4.dp.toPx() / zoom,
                                center = pos,
                                style = Stroke(2.dp.toPx() / zoom),
                                alpha = nodeAlpha,
                            )
                        }

                        // Icon centered in the node.
                        val iconSize = radius * 1.05f
                        withTransform({
                            translate(pos.x - iconSize / 2f, pos.y - iconSize / 2f)
                        }) {
                            with(icon) {
                                draw(
                                    size = Size(iconSize, iconSize),
                                    alpha = nodeAlpha,
                                    colorFilter = ColorFilter.tint(iconTint),
                                )
                            }
                        }
                    }
                }

                // Labels in screen space: pill chips next to their node, so they
                // read the same at any zoom. Each label tries below, above, right
                // and left of its node and takes the first spot that covers
                // neither another label nor another node. Important nodes place
                // first: the selection and its neighborhood, the current user,
                // then hubs by degree.
                if (labelAlpha > 0.01f) {
                    // When zoomed out, labels shrink with the map (down to a
                    // floor that keeps them legible), so more of them fit.
                    val labelScale = labelScaleAt(zoom)
                    val gap = labelGap
                    val margin = 2.dp.toPx()

                    data class Visible(val node: Node, val center: Offset, val radius: Float)

                    val visible = nodes.mapNotNull { node ->
                        val pos = nodePositions[node.id] ?: return@mapNotNull null
                        val center = Offset(pos.x * zoom + translate.x, pos.y * zoom + translate.y)
                        if (center.x < -300f || center.x > size.width + 300f ||
                            center.y < -300f || center.y > size.height + 300f
                        ) return@mapNotNull null
                        Visible(node, center, drawRadiusOf(node.id) * zoom)
                    }
                    val nodeRects = visible.associate { v ->
                        v.node.id to Rect(v.center, v.radius + margin)
                    }

                    fun priority(id: Uuid): Int = when {
                        id == selectedId -> 0
                        activeHighlight?.nodes?.contains(id) == true -> 1
                        id == effectiveUserId -> 2
                        else -> 3
                    }

                    val ordered = visible.sortedWith(
                        compareBy<Visible> { priority(it.node.id) }
                            .thenByDescending { degreeById[it.node.id] ?: 0 }
                            .thenBy { it.node.id }
                    )

                    val placed = ArrayList<Rect>(ordered.size)
                    ordered.forEach { v ->
                        val layout = labelLayouts[v.node.id] ?: return@forEach
                        val chipW = (layout.size.width + 2 * chipPadH) * labelScale
                        val chipH = (layout.size.height + 2 * chipPadV) * labelScale
                        val c = v.center
                        val r = v.radius
                        val candidates = listOf(
                            Offset(c.x - chipW / 2f, c.y + r + gap),
                            Offset(c.x - chipW / 2f, c.y - r - gap - chipH),
                            Offset(c.x + r + gap, c.y - chipH / 2f),
                            Offset(c.x - r - gap - chipW, c.y - chipH / 2f),
                        )
                        val spot = candidates.firstOrNull { topLeft ->
                            val rect = Rect(topLeft, Size(chipW, chipH)).inflate(margin)
                            placed.none { it.overlaps(rect) } &&
                                nodeRects.none { (id, nodeRect) -> id != v.node.id && nodeRect.overlaps(rect) }
                        } ?: return@forEach
                        placed.add(Rect(spot, Size(chipW, chipH)))

                        val alpha = labelAlpha * emphasis(activeHighlight?.nodes?.contains(v.node.id) == true)
                        val isContext = v.node.type != NodeType.Person.toString()
                        val pill = CornerRadius(chipH / 2f, chipH / 2f)
                        drawRoundRect(
                            color = shadowColor,
                            topLeft = spot + Offset(0f, 1.5.dp.toPx()),
                            size = Size(chipW, chipH),
                            cornerRadius = pill,
                            alpha = alpha,
                        )
                        drawRoundRect(
                            color = labelChipColor,
                            topLeft = spot,
                            size = Size(chipW, chipH),
                            cornerRadius = pill,
                            alpha = alpha,
                        )
                        // Context chips are outlined in their type color.
                        drawRoundRect(
                            color = if (isContext) fillColorOf(v.node.type).copy(alpha = 0.8f) else labelOutlineColor,
                            topLeft = spot,
                            size = Size(chipW, chipH),
                            cornerRadius = pill,
                            style = Stroke(if (isContext) 1.25.dp.toPx() else 1f),
                            alpha = alpha,
                        )
                        withTransform({
                            translate(spot.x + chipPadH * labelScale, spot.y + chipPadV * labelScale)
                            scale(labelScale, labelScale, Offset.Zero)
                        }) {
                            drawText(textLayoutResult = layout, topLeft = Offset.Zero, alpha = alpha)
                        }
                    }
                }
            }

            if (nodes.isNotEmpty() && !layoutReady) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag(MAP_LOADING_TAG),
                )
            }

            if (uiState.isLoaded && nodes.isEmpty()) {
                MapEmptyState(
                    hasOtherEntities = uiState.entities.isNotEmpty(),
                    onAddClick = onAddClick,
                    onShowAll = { mode = GraphViewMode.Full },
                    onSettingsClick = onSettingsClick,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            // Legend: which color means which kind of place (All mode only).
            if (mode == GraphViewMode.Full) {
                val types = remember(nodes) {
                    nodes.map { it.type }.distinct().sortedWith(
                        compareBy<String> { it != NodeType.Person.toString() }.thenBy { it }
                    )
                }
                MapLegend(
                    types = types,
                    colorOf = { fillColorOf(it) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                )
            }

            // Selection card: what is highlighted, and the way to its details.
            val selectedNode = selectedId?.let { id -> nodes.find { it.id == id } }
            AnimatedVisibility(
                visible = selectedNode != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
            ) {
                // Keep showing the last node while the card animates out.
                val lastShown = remember { arrayOfNulls<Node>(1) }
                if (selectedNode != null) lastShown[0] = selectedNode
                lastShown[0]?.let { node ->
                    val connectionCount = uiState.connections.count {
                        it.entityA == node.id || it.entityB == node.id || it.connectingEntity == node.id
                    }
                    SelectionCard(
                        node = node,
                        color = fillColorOf(node.type),
                        connectionCount = connectionCount,
                        onDetails = { entityOf(node.id)?.let(onEntityClick) },
                        onClose = { selectedId = null },
                    )
                }
            }

            DropdownMenu(
                expanded = menuVisible,
                onDismissRequest = { menuVisible = false },
                offset = DpOffset(
                    x = with(LocalDensity.current) { menuPosition.x.toDp() },
                    y = with(LocalDensity.current) { menuPosition.y.toDp() },
                )
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_edit)) },
                    onClick = {
                        menuNode?.let { node -> entityOf(node.id)?.let { onEditClick(it) } }
                        menuVisible = false
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_delete)) },
                    onClick = {
                        menuNode?.let { node -> entityOf(node.id)?.let { onDeleteClick(it) } }
                        menuVisible = false
                    }
                )
            }
        }
    }
}

@Composable
private fun MapEmptyState(
    hasOtherEntities: Boolean,
    onAddClick: () -> Unit,
    onShowAll: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.People,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = stringResource(if (hasOtherEntities) R.string.map_empty_people else R.string.map_empty_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (hasOtherEntities) {
            FilledTonalButton(onClick = onShowAll) {
                Text(stringResource(R.string.map_show_all))
            }
        } else {
            Text(
                text = stringResource(R.string.map_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            FilledTonalButton(onClick = onAddClick) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.title_add_entity))
            }
            TextButton(onClick = onSettingsClick) {
                Text(stringResource(R.string.load_test_data_in_settings))
            }
        }
    }
}

@Composable
private fun MapLegend(
    types: List<String>,
    colorOf: (String) -> Color,
    modifier: Modifier = Modifier,
) {
    if (types.isEmpty()) return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            types.forEach { type ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val isPerson = type == NodeType.Person.toString()
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(if (isPerson) CircleShape else RoundedCornerShape(3.dp))
                            .background(colorOf(type)),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = type,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionCard(
    node: Node,
    color: Color,
    connectionCount: Int,
    onDetails: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isPerson = node.type == NodeType.Person.toString()
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(if (isPerson) CircleShape else RoundedCornerShape(10.dp))
                    .background(color),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconForType(node.type),
                    contentDescription = null,
                    tint = contentColorOn(color),
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.label,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = node.type + " · " +
                        pluralStringResource(R.plurals.map_connection_count, connectionCount, connectionCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onDetails) {
                Icon(
                    imageVector = Icons.Filled.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_details))
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.map_clear_selection),
                )
            }
        }
    }
}
