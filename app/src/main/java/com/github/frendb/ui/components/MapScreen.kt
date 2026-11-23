package com.github.frendb.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import kotlin.math.sqrt
import kotlin.uuid.Uuid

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
    var mode by rememberSaveable { mutableStateOf(GraphViewMode.WhoKnowsWho) }

    val nodes by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(toNodes(uiState.entities, mode))
    }
    val edges by remember(mode, uiState.entities, uiState.connections) {
        mutableStateOf(toEdges(uiState.entities, uiState.connections, mode))
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // The world grows slowly with graph size so large maps keep readable
    // proportions; the fit-zoom maps whatever world size back to the screen.
    val spacingFactor = sqrt(nodes.size.coerceAtLeast(1).toFloat() / 20f).coerceAtLeast(1f)

    // Layout runs off the main thread and warm-starts from the previous result,
    // so edits don't teleport the whole map.
    var nodePositions by remember { mutableStateOf<Map<Uuid, Offset>>(emptyMap()) }
    LaunchedEffect(nodes, edges) {
        val warmStart = nodePositions
        nodePositions = withContext(Dispatchers.Default) {
            calculateGroupedLayout(
                nodes,
                edges,
                // Generous base spacing keeps clusters airy; repulsion scales with
                // the square of it so the look stays consistent as graphs grow.
                springLength = 500f * spacingFactor,
                repulsion = 500000f * spacingFactor * spacingFactor,
                // Full mode is bipartite-ish (A - via - B): radiating context
                // entities outward keeps those spoke edges from crossing.
                radialBias = mode == GraphViewMode.Full,
                initialPositions = warmStart,
            )
        }
    }

    val nodeRadius = 80f * spacingFactor
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    // --- Camera ---
    // Floor is far below the usual fit scale so even a very spread-out world
    // can always be zoomed out until it fits the screen.
    val minScale = 0.01f
    val maxScale = 8f
    var scale by remember { mutableFloatStateOf(1f) }
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }

    val currentUserId by viewModel.currentUserId.collectAsState()
    val effectiveUserId = currentUserId ?: userId

    // --- Colors ---
    // Persons use primary; context entities use tertiary, the M3 role meant for
    // accents that must contrast with primary (badges, highlights) - unlike
    // secondary, which sits in a tonal palette adjacent to primary and reads
    // as the same hue family in most schemes.
    val nodeColor = MaterialTheme.colorScheme.primary
    val contextNodeColor = MaterialTheme.colorScheme.tertiary
    val edgeColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val iconTintPerson = MaterialTheme.colorScheme.onPrimary
    val iconTintContext = MaterialTheme.colorScheme.onTertiary
    val labelColor = MaterialTheme.colorScheme.onSurface
    val labelChipColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val labelOutlineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val gridColor = MaterialTheme.colorScheme.onBackground

    // --- Icons ---
    val personIcon = rememberVectorPainter(Icons.Filled.Person)
    val schoolIcon = rememberVectorPainter(Icons.Filled.School)
    val workIcon = rememberVectorPainter(Icons.Filled.Work)
    val partyIcon = rememberVectorPainter(Icons.Filled.Celebration)
    val placeIcon = rememberVectorPainter(Icons.Filled.Place)
    val fallbackIcon = rememberVectorPainter(Icons.Filled.Category)
    val iconsByType: Map<String, VectorPainter> = mapOf(
        NodeType.Person.toString() to personIcon,
        NodeType.School.toString() to schoolIcon,
        NodeType.Work.toString() to workIcon,
        NodeType.Party.toString() to partyIcon,
        NodeType.Place.toString() to placeIcon,
    )

    // --- Labels (measured once per content/theme change) ---
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember(labelColor) {
        TextStyle(color = labelColor, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
    val labelMaxWidthPx = with(density) { 96.dp.toPx() }.toInt()
    val labelLayouts: Map<Uuid, TextLayoutResult> = remember(nodes, labelStyle, labelMaxWidthPx) {
        nodes.associate { node ->
            node.id to textMeasurer.measure(
                node.label,
                labelStyle,
                overflow = TextOverflow.Ellipsis,
                softWrap = false,
                maxLines = 1,
                constraints = Constraints(maxWidth = labelMaxWidthPx),
            )
        }
    }

    // --- Node opacity: scales with connection count so hubs stand out ---
    // A node with no connections sits at NODE_MIN_ALPHA; the most-connected
    // node in the graph reaches full opacity; everything else interpolates.
    val degreeById = remember(edges) { degreesOf(edges) }
    val maxDegree = (degreeById.values.maxOrNull() ?: 0).coerceAtLeast(1)
    fun nodeAlphaOf(id: Uuid): Float =
        NODE_MIN_ALPHA + (1f - NODE_MIN_ALPHA) * ((degreeById[id] ?: 0).toFloat() / maxDegree)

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
    // Labels appear once a node reaches a readable on-screen size, so the
    // cutoff follows node size (and graph size) rather than a raw zoom value.
    val labelZoomThreshold = LABEL_MIN_SCREEN_RADIUS / nodeRadius
    LaunchedEffect(labelZoomThreshold) {
        snapshotFlow { scale }
            .collect { s ->
                val on = if (labelsOn) s >= labelZoomThreshold * 0.85f else s >= labelZoomThreshold * 1.15f
                if (on != labelsOn) labelsOn = on
            }
    }

    // --- Gestures ---
    // transformable handles pan/zoom and only consumes after touch slop,
    // so it does not swallow taps or long-presses.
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

    // Hit-testing: nearest node within a tolerance that keeps small nodes
    // tappable when zoomed out. Re-keyed on nodes/layout so it never goes stale.
    val minTapPx = with(density) { 24.dp.toPx() }

    fun nodeAt(screenPos: Offset): Node? {
        if (nodePositions.isEmpty() || scale <= 0f) return null
        val world = (screenPos - offset.value) / scale
        val tolerance = max(nodeRadius, minTapPx / scale)
        return hitTestNode(nodes, nodePositions, world, tolerance)
    }

    val pointerModifier = Modifier.pointerInput(nodes, nodePositions) {
        detectTapGestures(
            onTap = { tapPos ->
                nodeAt(tapPos)?.let { node ->
                    uiState.entities.find { it.id == node.id }?.let(onEntityClick)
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
    LaunchedEffect(mode, canvasSize, effectiveUserId, nodes.size) {
        if (canvasSize == IntSize.Zero) return@LaunchedEffect
        // Wait for the asynchronous layout to land.
        snapshotFlow { nodePositions.isNotEmpty() }.first { it }
        if (nodes.isEmpty()) return@LaunchedEffect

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
            val (fullFitScale, _) = fitToNodes(nodePositions, canvasSize, nodeRadius)
            val subset = if (fullFitScale >= MIN_FIT_SCALE || nodes.size <= MAX_FIT_NODES) {
                nodePositions
            } else {
                val clusterIds = findDensestCluster(nodes, edges)
                nodePositions.filterKeys { it in clusterIds }
            }
            val (fitScale, _) = fitToNodes(subset, canvasSize, nodeRadius)
            val targetScale = fitScale.coerceIn(minScale, maxScale)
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
                if (nodePositions.isEmpty() || scale <= 0f) return@Canvas

                val zoom = scale
                val translate = offset.value

                // Nodes keep a minimum on-screen size so the map stays
                // readable when zoomed far out; all drawing uses drawRadius.
                val drawRadius = max(nodeRadius, MIN_NODE_SCREEN_RADIUS / zoom)

                // World-space viewport used for culling.
                val worldLeft = -translate.x / zoom
                val worldTop = -translate.y / zoom
                val viewportWidth = size.width / zoom
                val viewportHeight = size.height / zoom
                val cullMargin = drawRadius * 2f

                fun inViewport(p: Offset): Boolean =
                    p.x > worldLeft - cullMargin &&
                        p.x < worldLeft + viewportWidth + cullMargin &&
                        p.y > worldTop - cullMargin &&
                        p.y < worldTop + viewportHeight + cullMargin

                withTransform({
                    translate(translate.x, translate.y)
                    // Pivot must be the origin: labels, hit-testing and the pinch
                    // camera all assume screen = world * zoom + translate. The
                    // default pivot (canvas center) adds a (1 - zoom) * center
                    // shift that detaches labels from nodes at zoom != 1.
                    scale(zoom, zoom, Offset.Zero)
                }) {
                    // Stroke widths are divided by zoom so they keep a constant screen size.
                    val edgeWidth = max(1.5f, 2.dp.toPx() / zoom)
                    val borderWidth = max(1f, 1.dp.toPx() / zoom)

                    // Faint world-space grid; fades out when zoomed far out so it
                    // never degrades into noise.
                    val gridAlpha = GRID_MAX_ALPHA * ((zoom - GRID_FADE_START) / (GRID_FADE_END - GRID_FADE_START)).coerceIn(0f, 1f)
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

                    // Edges, shortened to the node boundaries so they meet the
                    // shapes cleanly instead of running underneath them.
                    edges.forEach { edge ->
                        val from = nodePositions[edge.from] ?: return@forEach
                        val to = nodePositions[edge.to] ?: return@forEach
                        if (!inViewport(from) && !inViewport(to)) return@forEach
                        val delta = to - from
                        val dist = max(delta.getDistance(), 0.01f)
                        val unit = delta / dist
                        drawLine(
                            color = edgeColor,
                            start = from + unit * drawRadius,
                            end = to - unit * drawRadius,
                            strokeWidth = edgeWidth,
                        )
                    }

                    // Nodes
                    nodes.forEach { node ->
                        val pos = nodePositions[node.id] ?: return@forEach
                        if (!inViewport(pos)) return@forEach

                        val isContext = node.type != NodeType.Person.toString()
                        val mainColor = if (isContext) contextNodeColor else nodeColor
                        val icon = iconsByType[node.type] ?: fallbackIcon
                        val iconTint = if (isContext) iconTintContext else iconTintPerson
                        val nodeAlpha = nodeAlphaOf(node.id)

                        // Soft drop shadow lifts the node off the background.
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.20f * nodeAlpha),
                            radius = drawRadius,
                            center = pos + Offset(0f, drawRadius * 0.10f),
                        )
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.08f * nodeAlpha),
                            radius = drawRadius * 1.07f,
                            center = pos + Offset(0f, drawRadius * 0.18f),
                        )

                        // Lit-from-above gradient: lighter top-left, slightly
                        // darker bottom-right, instead of a flat ball highlight.
                        val fill = Brush.linearGradient(
                            colors = listOf(
                                lerp(mainColor, Color.White, 0.30f),
                                mainColor,
                                lerp(mainColor, Color.Black, 0.12f),
                            ),
                            start = Offset(pos.x - drawRadius, pos.y - drawRadius),
                            end = Offset(pos.x + drawRadius, pos.y + drawRadius),
                        )

                        if (isContext) {
                            val topLeft = Offset(pos.x - drawRadius, pos.y - drawRadius)
                            val rectSize = Size(drawRadius * 2f, drawRadius * 2f)
                            val corner = CornerRadius(drawRadius * 0.32f, drawRadius * 0.32f)
                            drawRoundRect(brush = fill, topLeft = topLeft, size = rectSize, cornerRadius = corner, alpha = nodeAlpha)
                            drawRoundRect(
                                color = borderColor,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = corner,
                                style = Stroke(borderWidth),
                                alpha = nodeAlpha,
                            )
                        } else {
                            drawCircle(brush = fill, radius = drawRadius, center = pos, alpha = nodeAlpha)
                            drawCircle(
                                color = borderColor,
                                radius = drawRadius,
                                center = pos,
                                style = Stroke(borderWidth),
                                alpha = nodeAlpha,
                            )
                        }

                        // Icon centered in the node.
                        withTransform({
                            translate(pos.x - drawRadius / 2f, pos.y - drawRadius / 2f)
                        }) {
                            with(icon) {
                                draw(size = Size(drawRadius, drawRadius), colorFilter = ColorFilter.tint(iconTint))
                            }
                        }
                    }
                }

                // Labels in screen space: a pill chip centered below the node,
                // so it never covers the node and reads the same at any zoom.
                // Chips collide: high-degree nodes place their labels first and
                // any chip that would overlap one already placed is dropped, so
                // dense areas stay readable and hubs always win the space.
                if (labelAlpha > 0.01f) {
                    val padH = 8.dp.toPx()
                    val padV = 4.dp.toPx()
                    val gap = 6.dp.toPx()
                    val overlapMargin = 2.dp.toPx()
                    val screenRadius = drawRadius * zoom

                    data class LabelCandidate(
                        val node: Node,
                        val topLeft: Offset,
                        val chipW: Float,
                        val chipH: Float,
                        val layout: TextLayoutResult,
                    )

                    val candidates = nodes.mapNotNull { node ->
                        val pos = nodePositions[node.id] ?: return@mapNotNull null
                        val layout = labelLayouts[node.id] ?: return@mapNotNull null
                        val sx = pos.x * zoom + translate.x
                        val sy = pos.y * zoom + translate.y
                        if (sx < -200f || sx > size.width + 200f ||
                            sy < -200f || sy > size.height + 200f
                        ) return@mapNotNull null
                        val chipW = layout.size.width + 2 * padH
                        val chipH = layout.size.height + 2 * padV
                        LabelCandidate(
                            node = node,
                            topLeft = Offset(sx - chipW / 2f, sy + screenRadius + gap),
                            chipW = chipW,
                            chipH = chipH,
                            layout = layout,
                        )
                    }.sortedByDescending { degreeById[it.node.id] ?: 0 }

                    val placed = ArrayList<Rect>(candidates.size)
                    candidates.forEach { candidate ->
                        val chipRect = Rect(candidate.topLeft, Size(candidate.chipW, candidate.chipH))
                        if (placed.any { it.overlaps(chipRect.inflate(overlapMargin)) }) return@forEach
                        placed.add(chipRect)

                        val topLeft = candidate.topLeft
                        val pill = CornerRadius(candidate.chipH / 2f, candidate.chipH / 2f)
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.18f),
                            topLeft = topLeft + Offset(0f, 2.dp.toPx()),
                            size = Size(candidate.chipW, candidate.chipH),
                            cornerRadius = pill,
                            alpha = labelAlpha,
                        )
                        drawRoundRect(
                            color = labelChipColor,
                            topLeft = topLeft,
                            size = Size(candidate.chipW, candidate.chipH),
                            cornerRadius = pill,
                            alpha = labelAlpha,
                        )
                        drawRoundRect(
                            color = labelOutlineColor,
                            topLeft = topLeft,
                            size = Size(candidate.chipW, candidate.chipH),
                            cornerRadius = pill,
                            style = Stroke(1f),
                            alpha = labelAlpha,
                        )
                        drawText(
                            textLayoutResult = candidate.layout,
                            topLeft = topLeft + Offset(padH, padV),
                            alpha = labelAlpha,
                        )
                    }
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
