package com.github.frendb.ui.components

import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.ui.Modifier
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

    val nodeRadius = 80f
    val nodePositions = remember(nodes, edges) { calculateForceDirectedLayout(nodes, edges) }
    val nodeColor = MaterialTheme.colorScheme.primary
    val contextNodeColor = MaterialTheme.colorScheme.secondary
    val edgeColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.3f)
    val labelColor = MaterialTheme.colorScheme.onPrimary
    val contextLabelColor = MaterialTheme.colorScheme.onSecondary

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val currentUserId by viewModel.currentUserId.collectAsState()
    val effectiveUserId = currentUserId ?: userId
    val focusPos = effectiveUserId?.let { nodePositions[it] }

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
                val (fitScale, fitOffset) = fitToNodes(nodePositions, canvasSize, nodeRadius)
                if (fitScale >= MIN_FIT_SCALE || nodes.size <= MAX_FIT_NODES) {
                    scale = fitScale
                    offset.animateTo(fitOffset, animationSpec = tween(500, easing = FastOutSlowInEasing))
                } else {
                    val clusterIds = findDensestCluster(nodes, edges)
                    val clusterPositions = nodePositions.filterKeys { it in clusterIds }
                    val (clusterScale, clusterOffset) = fitToNodes(clusterPositions, canvasSize, nodeRadius)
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
        detectTransformGestures { centroid, pan, zoom, _ ->
            val oldScale = scale
            val oldOffset = offset.value
            val newScale = oldScale * zoom

           val newOffset = (oldOffset - centroid) * (newScale / oldScale) + centroid + pan

            scale = newScale

            scope.launch {
                offset.stop() // Cancel ongoing animation
                offset.snapTo(newOffset)
            }
        }
    }

    val gestureModifier = Modifier.pointerInput(Unit) {
        detectTapGestures(onTap = { tapOffset ->
            val transformedTap = (tapOffset - offset.value) / scale

            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            if (clickedNode != null) {
                uiState.entities.find { it.id == clickedNode.id }?.let(onEntityClick)
            }
        }, onLongPress = { tapOffset ->
            val transformedTap = (tapOffset - offset.value) / scale
            val clickedNode = nodes.find { node ->
                val pos = nodePositions[node.id] ?: return@find false
                (pos - transformedTap).getDistance() <= nodeRadius
            }

            clickedNode?.let {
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
