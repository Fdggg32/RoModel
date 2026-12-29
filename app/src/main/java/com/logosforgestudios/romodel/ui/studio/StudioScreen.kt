package com.logosforgestudios.romodel.ui.studio

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Texture
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.rounded.LibraryAddCheck
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Exposure
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Grid4x4
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.logosforgestudios.romodel.engine.perf.PerfStats
import com.logosforgestudios.romodel.engine.mesh.BooleanOp
import com.logosforgestudios.romodel.engine.math.AABB
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.render.ViewportRenderer
import com.logosforgestudios.romodel.engine.render.ViewportView
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import com.logosforgestudios.romodel.engine.scene.ShadingMode
import com.logosforgestudios.romodel.ui.theme.RoModelIcons
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import kotlinx.coroutines.delay

@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    settings: StudioSettings = StudioSettings(),
    onSettingsChanged: (StudioSettings) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onBackToHub: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val preview by viewModel.meshPreview.collectAsState()
    var toolDialog by remember { mutableStateOf<MeshTool?>(null) }
    var original by remember(preview) { mutableStateOf(false) }
    var wire by remember(preview) {
        mutableStateOf(preview != null && (preview?.showEdges == true || state.shadingMode == ShadingMode.WIREFRAME))
    }
    androidx.activity.compose.BackHandler(enabled = preview != null) { viewModel.cancelMeshPreview() }
    toolDialog?.let { tool ->
        MeshToolDialog(tool, state.bevelSegments, state.activeElements.isNotEmpty(), { toolDialog = null }) { count, fraction ->
            toolDialog = null
            when (tool) {
                MeshTool.LOOP -> viewModel.loopCutSelected(count, fraction, preview = true)
                MeshTool.BRIDGE -> viewModel.bridgeSelected(count, preview = true)
                MeshTool.BEVEL -> viewModel.bevelSelectedEdges(fraction, count, preview = true)
                MeshTool.SUBDIVIDE -> viewModel.subdivideSurface(count, preview = true)
            }
        }
    }
    val renderer = remember { ViewportRenderer() }
    var showAddDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showHierarchy by remember { mutableStateOf(false) }

    LaunchedEffect(settings) {
        viewModel.applySettings(settings)
    }

    LaunchedEffect(settings.autosaveIntervalSec) {
        while (settings.autosaveIntervalSec > 0) {
            delay(settings.autosaveIntervalSec * 1000L)
            viewModel.saveProject(silent = true)
        }
    }

    var viewIndex by remember { mutableIntStateOf(0) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importModel(uris)
    }

    // Auto-dismiss status toast after a short delay
    LaunchedEffect(state.statusMessage) {
        if (!state.statusMessage.isNullOrBlank()) {
            delay(3200L)
            viewModel.clearStatusMessage()
        }
    }

    val isEditMode = state.interactionMode == InteractionMode.EDIT_VERTEX ||
        state.interactionMode == InteractionMode.EDIT_EDGE ||
        state.interactionMode == InteractionMode.EDIT_FACE

    val sceneStats = remember(state.scene.nodes, state.sceneVersion) {
        var verts = 0
        var tris = 0
        for (node in state.scene.nodes) {
            if (node.visible && node.mesh != null) {
                verts += node.mesh.vertexCount
                tris += node.mesh.triangleCount
            }
        }
        verts to tris
    }

    val onFrameCamera: () -> Unit = {
        val scene = state.scene
        val selected = state.selectedNodeId?.let { id -> scene.findNode(id) }
        fun collectSubtree(rootId: String): List<com.logosforgestudios.romodel.engine.scene.SceneNode> {
            val result = ArrayList<com.logosforgestudios.romodel.engine.scene.SceneNode>()
            val queue = ArrayDeque<String>()
            queue.add(rootId)
            val visited = HashSet<String>()
            while (queue.isNotEmpty()) {
                val cid = queue.removeFirst()
                if (!visited.add(cid)) continue
                val n = scene.findNode(cid) ?: continue
                result.add(n)
                for (child in scene.getChildren(cid)) {
                    queue.add(child.id)
                }
            }
            return result
        }
        val targetNodes = if (selected != null) {
            collectSubtree(selected.id)
        } else {
            scene.nodes.filter { it.visible && it.type == com.logosforgestudios.romodel.engine.scene.NodeType.MESH }
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var foundBounds = false
        for (node in targetNodes) {
            val mesh = node.mesh ?: continue
            if (!node.visible || mesh.vertexCount <= 0) continue
            val localAabb = mesh.computeAABB()
            val world = scene.getWorldMatrix(node.id)
            val mn = localAabb.min
            val mx = localAabb.max
            val corners = arrayOf(
                Vec3(mn.x, mn.y, mn.z), Vec3(mx.x, mn.y, mn.z),
                Vec3(mx.x, mx.y, mn.z), Vec3(mn.x, mx.y, mn.z),
                Vec3(mn.x, mn.y, mx.z), Vec3(mx.x, mn.y, mx.z),
                Vec3(mx.x, mx.y, mx.z), Vec3(mn.x, mx.y, mx.z)
            )
            for (c in corners) {
                val wp = world.transformPoint(c)
                if (wp.x < minX) minX = wp.x
                if (wp.y < minY) minY = wp.y
                if (wp.z < minZ) minZ = wp.z
                if (wp.x > maxX) maxX = wp.x
                if (wp.y > maxY) maxY = wp.y
                if (wp.z > maxZ) maxZ = wp.z
                foundBounds = true
            }
        }
        if (foundBounds) {
            renderer.camera.frameAABB(AABB(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ)))
        } else if (selected != null) {
            val wp = scene.getWorldMatrix(selected.id).transformPoint(Vec3.ZERO)
            renderer.camera.frameAABB(AABB(wp - Vec3(0.6f, 0.6f, 0.6f), wp + Vec3(0.6f, 0.6f, 0.6f)))
        } else {
            renderer.camera.reset()
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    var colorOpen by remember { mutableStateOf(false) }
    var hideUi by remember { mutableStateOf(false) }
    var statsExpanded by remember(settings.showStatsOverlay) { mutableStateOf(false) }
    var timelineMode by remember { mutableStateOf(0) }

    val cycleView: () -> Unit = {
        viewIndex = (viewIndex + 1) % 4
        val viewName = when (viewIndex) {
            1 -> { renderer.camera.setPresetView(0f, 0f); "أمام" }
            2 -> { renderer.camera.setPresetView(90f, 0f); "جنب" }
            3 -> { renderer.camera.setPresetView(0f, 88f); "فوق" }
            else -> { renderer.camera.reset(); "الافتراضي" }
        }
        viewModel.showTooltip("المنظر: " + viewName)
    }
    val panelOpen = showHierarchy || state.inspectorExpanded
    val selectedNode = state.selectedNodeId?.let { state.scene.findNode(it) }
    val hasMesh = selectedNode?.type == com.logosforgestudios.romodel.engine.scene.NodeType.MESH
    val openTab: (InspectorTab) -> Unit = {
        if (state.timelineExpanded) viewModel.toggleTimeline()
        colorOpen = false
        showHierarchy = false
        viewModel.setInspectorTab(it)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
    ) {
        val compactBar = maxWidth < 880.dp
        val splitWidth = ((maxWidth - 12.dp) * 0.48f).coerceAtLeast(296.dp).coerceAtMost(maxWidth)
        // Two toolbar rows, two dividers, ruler, summary and the selected track.
        val dockHeight = ((maxHeight - 6.dp) * 0.48f).coerceAtLeast(194.dp).coerceAtMost(maxHeight * 0.56f)
        val splitOpen = state.timelineExpanded && timelineMode == 1
        val leftInset = if (splitOpen) splitWidth + 12.dp else 6.dp
        val rightInset = if (panelOpen) (if (showHierarchy) 258.dp else 272.dp) + 72.dp else 66.dp
        val bottomSpace = if (state.timelineExpanded && timelineMode == 0) dockHeight + 12.dp else 12.dp
        ViewportView(
            scene = if (original) state.scene else preview?.scene ?: state.scene,
            selectedNodeId = state.selectedNodeId.takeIf { preview == null },
            extraSelectedIds = if (preview == null) state.extraSelectedIds else emptySet(),
            selectedElements = if (preview != null) emptyList() else remember(state.elementSelection, state.interactionMode, state.selectedNodeId, state.sceneVersion) {
                state.activeElements
            },
            onTapElement = { viewModel.tapElement(it) },
            knifeActive = state.knifeActive && preview == null,
            onKnife = { viewModel.knifeCut(it, preview = true) },
            shadingMode = when {
                wire -> ShadingMode.WIREFRAME
                preview != null && state.shadingMode == ShadingMode.WIREFRAME -> ShadingMode.SOLID
                else -> state.shadingMode
            },
            interactionMode = if (preview == null) state.interactionMode else InteractionMode.OBJECT,
            gizmoTool = if (preview == null) state.gizmoTool else GizmoTool.SELECT,
            showGrid = state.showGrid,
            renderer = renderer,
            settings = settings,
            modifier = Modifier.fillMaxSize(),
            onFpsUpdate = { viewModel.setRenderFps(it) },
            onSelectNode = { if (preview == null) viewModel.selectNode(it) },
            onGizmoDrag = { axis, delta, _ -> viewModel.applyGizmoDelta(axis, delta) },
            onGizmoDragEnd = { viewModel.commitGizmoDrag() },
            onSculptStroke = { _, worldHitPos -> viewModel.applySculptAt(worldHitPos) },
            onSculptStrokeEnd = { viewModel.commitSculptStroke() }
        )

        val result = preview
        if (result != null) {
            MeshPreviewBar(result, original, wire, { original = !original }, { wire = !wire },
                viewModel::cancelMeshPreview, viewModel::confirmMeshPreview,
                Modifier.align(Alignment.BottomCenter).padding(8.dp)
                    .then(Modifier.fillMaxWidth(if (maxWidth > 800.dp) 0.72f else 1f)))
        } else if (hideUi) {
            RuEyeButton(
                hidden = true,
                onClick = { hideUi = false },
                modifier = Modifier.align(AbsoluteAlignment.BottomRight).padding(6.dp)
            )
        } else {
        // Top bar: menu, tools and add, as three floating panels
        RuLtr {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RuRow {
                    RuItem(Icons.Rounded.Menu, "القائمة", { menuOpen = !menuOpen }, active = menuOpen)
                    RuItem(Icons.AutoMirrored.Rounded.Undo, "تراجع", { viewModel.undo() }, enabled = state.canUndo, compact = compactBar)
                    RuItem(Icons.AutoMirrored.Rounded.Redo, "إعادة", { viewModel.redo() }, enabled = state.canRedo, compact = compactBar)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    RuScrollRow {
                        val tool = state.gizmoTool
                        RuItem(Icons.Rounded.NearMe, "تحديد", { viewModel.setGizmoTool(GizmoTool.SELECT) }, active = tool == GizmoTool.SELECT)
                        RuItem(Icons.Rounded.OpenWith, "تحريك", { viewModel.setGizmoTool(GizmoTool.MOVE) }, active = tool == GizmoTool.MOVE)
                        RuItem(Icons.Rounded.OpenInFull, "تحجيم", { viewModel.setGizmoTool(GizmoTool.SCALE) }, active = tool == GizmoTool.SCALE)
                        RuItem(Icons.Rounded.RotateRight, "تدوير", { viewModel.setGizmoTool(GizmoTool.ROTATE) }, active = tool == GizmoTool.ROTATE)
                        RuDivider()
                        RuItem(Icons.Rounded.LibraryAddCheck, "متعدد", { viewModel.toggleMultiSelect() }, active = state.multiSelect)
                        RuItem(Icons.Rounded.Straighten, if (state.snapToGrid) "محاذاة " + state.gridStep.toString().removeSuffix(".0") else "محاذاة", {
                            val steps = listOf(0.25f, 0.5f, 1f, 2f)
                            val next = if (!state.snapToGrid) steps.first() else steps.firstOrNull { it > state.gridStep }
                            onSettingsChanged(
                                if (next == null) settings.copy(snapToGrid = false)
                                else settings.copy(snapToGrid = true, gridStep = next)
                            )
                        }, active = state.snapToGrid)
                        RuItem(Icons.Rounded.CenterFocusStrong, "تركيز", onFrameCamera)
                        RuDivider()
                        RuItem(Icons.Rounded.Palette, "اللون", {
                            if (state.timelineExpanded) viewModel.toggleTimeline()
                            colorOpen = !colorOpen
                        }, active = colorOpen && hasMesh, enabled = hasMesh)
                        RuItem(Icons.Rounded.Texture, "المادة", { openTab(InspectorTab.MATERIAL) },
                            active = state.inspectorExpanded && !state.postProcessSelected && state.activeTab == InspectorTab.MATERIAL && hasMesh,
                            enabled = hasMesh)
                        RuItem(if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff, "الأرضية", { viewModel.toggleGrid() }, active = state.showGrid)
                        RuItem(Icons.Rounded.Contrast, "تظليل", {
                            val index = SHADING_PILLS.indexOfFirst { it.mode == state.shadingMode }
                            val next = SHADING_PILLS[(index + 1) % SHADING_PILLS.size]
                            viewModel.setShadingMode(next.mode)
                            viewModel.showTooltip(next.label)
                        })
                    }
                }
                RuRow {
                    RuItem(Icons.Rounded.Add, "إضافة", { showAddDialog = true }, primary = true)
                    RuItem(Icons.Rounded.ViewInAr, "مكعب", { viewModel.addPrimitive("Cube") }, compact = compactBar)
                }
            }
        }

        // Mode selector, under the menu
        Box(
            modifier = Modifier
                .align(AbsoluteAlignment.TopLeft)
                .absolutePadding(top = 64.dp, left = leftInset, right = 6.dp)
        ) {
            ModeSelectorPill(
                mode = state.interactionMode,
                onSelectMode = { viewModel.setInteractionMode(it) }
            )
        }

        if (!panelOpen) {
            RuLtr {
                if (!state.timelineExpanded) {
                    Column(Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RuPlayback(
                            playing = state.isPlaying,
                            showPlay = state.scene.clips.any { it.tracks.isNotEmpty() },
                            fps = state.renderFps.takeIf { settings.showStatsOverlay },
                            expanded = statsExpanded,
                            onPlay = { viewModel.togglePlay() },
                            onStats = { statsExpanded = !statsExpanded }
                        )
                        if (settings.showStatsOverlay && statsExpanded && state.statusMessage.isNullOrBlank()) PerfPanel()
                    }
                }
            }
            RuViewCube(
                camera = renderer.camera,
                onClick = cycleView,
                modifier = Modifier.align(AbsoluteAlignment.TopRight).absolutePadding(top = 62.dp, right = 66.dp)
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = !state.statusMessage.isNullOrBlank() && !colorOpen,
            enter = fadeIn(tween(160)) + slideInVertically { -it },
            exit = fadeOut(tween(180)) + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 112.dp)
        ) {
            StatusToastPill(message = state.statusMessage.orEmpty())
        }

        // Edit and sculpt tools
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .absolutePadding(bottom = bottomSpace, left = leftInset, right = rightInset)
        ) {
            if (isEditMode) {
                EditModeActionBar(
                    interactionMode = state.interactionMode,
                    onSelectSubMode = { viewModel.setInteractionMode(it) },
                    onMeshOp = { op ->
                        if (op == "bevel" && state.interactionMode == InteractionMode.EDIT_EDGE) toolDialog = MeshTool.BEVEL
                        else viewModel.runMeshOp(op)
                    },
                    onShowTooltip = { viewModel.showTooltip(it) },
                    hasSelection = state.activeElements.isNotEmpty(),
                    onMerge = { viewModel.mergeSelected() },
                    onDissolve = { viewModel.dissolveSelected() },
                    onLoopCut = { toolDialog = MeshTool.LOOP },
                    knifeActive = state.knifeActive,
                    onKnifeToggle = { viewModel.toggleKnife() },
                    onBridge = { toolDialog = MeshTool.BRIDGE },
                    bevelSegments = state.bevelSegments,
                    onBevel = { toolDialog = MeshTool.BEVEL },
                    onBevelSegments = { viewModel.cycleBevelSegments() },
                    onSubdivideSurface = { toolDialog = MeshTool.SUBDIVIDE },
                    remeshResolution = state.remeshResolution,
                    onRemesh = { viewModel.remeshSelected() },
                    onRemeshResolution = { viewModel.cycleRemeshResolution() },
                    onClearSelection = { viewModel.tapElement(null) }
                )
            } else if (state.interactionMode == InteractionMode.SCULPT) {
                SculptQuickActionBar(
                    invert = state.sculptInvert,
                    symmetryX = state.sculptSymmetryX,
                    onSubdivide = { viewModel.subdivideSelectedForSculpt() },
                    onToggleInvert = { viewModel.setSculptInvert(!state.sculptInvert) },
                    onToggleSymmetryX = { viewModel.setSculptSymmetry(x = !state.sculptSymmetryX) },
                    onUndo = { viewModel.undo() },
                    onShowTooltip = { viewModel.showTooltip(it) }
                )
            }
        }

        // Explorer and properties float next to the side rail
        val panelMemory = remember { booleanArrayOf(false) }
        if (panelOpen) panelMemory[0] = !state.inspectorExpanded
        androidx.compose.animation.AnimatedVisibility(
            visible = panelOpen,
            enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(160)) { it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.CenterRight)
                .absolutePadding(top = 62.dp, bottom = 6.dp, right = 66.dp)
        ) {
            if (panelMemory[0]) {
                RuPanel(modifier = Modifier.width(258.dp).fillMaxHeight()) {
                    HierarchyExplorerPanel(state, viewModel, Modifier.fillMaxSize()) { showHierarchy = false }
                }
            } else {
                RuPanel(modifier = Modifier.width(272.dp).fillMaxHeight()) {
                    InspectorPanel(state, viewModel, Modifier.fillMaxSize()) { viewModel.toggleInspector() }
                }
            }
        }

        // Side rail
        EditorSideRail(
            showHierarchy = showHierarchy,
            showInspector = state.inspectorExpanded && !state.postProcessSelected,
            showPostFx = state.inspectorExpanded && state.postProcessSelected,
            showTimeline = state.timelineExpanded,
            onToggleHierarchy = {
                if (state.timelineExpanded) viewModel.toggleTimeline()
                if (state.inspectorExpanded) viewModel.toggleInspector()
                showHierarchy = !showHierarchy
            },
            onToggleInspector = {
                if (state.inspectorExpanded && !state.postProcessSelected) viewModel.toggleInspector()
                else openTab(InspectorTab.TRANSFORM)
            },
            onPostFx = {
                if (state.timelineExpanded) viewModel.toggleTimeline()
                showHierarchy = false
                if (state.inspectorExpanded && state.postProcessSelected) viewModel.toggleInspector()
                else viewModel.selectPostProcess()
            },
            onTimeline = {
                if (!state.timelineExpanded) {
                    colorOpen = false
                    showHierarchy = false
                    if (state.inspectorExpanded) viewModel.toggleInspector()
                }
                viewModel.toggleTimeline()
            },
            onImport = { importLauncher.launch(arrayOf("*/*")) },
            onExport = { showExportDialog = true },
            onSettings = onOpenSettings,
            modifier = Modifier
                .align(AbsoluteAlignment.CenterRight)
                .absolutePadding(top = 62.dp, bottom = 60.dp, right = 6.dp)
        )

        RuEyeButton(
            hidden = false,
            onClick = { hideUi = true; menuOpen = false; colorOpen = false },
            modifier = Modifier.align(AbsoluteAlignment.BottomRight).padding(6.dp)
        )

        // Actions for the selected object, sliding up from the bottom
        val barMemory = remember { arrayOf(selectedNode) }
        if (selectedNode != null) barMemory[0] = selectedNode
        androidx.compose.animation.AnimatedVisibility(
            visible = selectedNode != null && !panelOpen && !menuOpen && !isEditMode &&
                state.interactionMode != InteractionMode.SCULPT && !state.timelineExpanded,
            enter = fadeIn(tween(160)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(160)) { it },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
        ) {
            val node = barMemory[0]
            if (node != null) {
                val extra = state.extraSelectedIds.size
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (extra == 1) {
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { viewModel.booleanSelected(BooleanOp.UNION, preview = true) }) { Text("اتحاد", fontSize = 12.sp) }
                            TextButton(onClick = { viewModel.booleanSelected(BooleanOp.DIFFERENCE, preview = true) }) { Text("طرح الثاني", fontSize = 12.sp) }
                            TextButton(onClick = { viewModel.booleanSelected(BooleanOp.INTERSECTION, preview = true) }) { Text("تقاطع", fontSize = 12.sp) }
                        }
                    }
                }
                RuSelectionBar(
                    title = if (extra > 0) (extra + 1).toString() + " مجسمات" else node.name,
                    single = extra == 0,
                    locked = node.locked,
                    visible = node.visible,
                    onDuplicate = { viewModel.duplicateSelected() },
                    onLock = { viewModel.toggleLock(node.id) },
                    onVisibility = { viewModel.toggleVisibility(node.id) },
                    onDelete = { viewModel.deleteSelected() }
                )
                }
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = colorOpen && hasMesh,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 3 },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 62.dp)
        ) {
            RuColorPanel(
                onPick = { picked ->
                    viewModel.updateMaterial {
                        it.copy(baseColor = floatArrayOf(picked.red, picked.green, picked.blue, 1f))
                    }
                },
                onClose = { colorOpen = false }
            )
        }

        // Animation editor: docked at the bottom, half screen, or full screen
        androidx.compose.animation.AnimatedVisibility(
            visible = state.timelineExpanded,
            enter = fadeIn(tween(200)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.BottomLeft)
                .absolutePadding(left = 6.dp, right = if (timelineMode == 0) 66.dp else 6.dp, bottom = 6.dp)
        ) {
            RuTimeline(
                state = state,
                viewModel = viewModel,
                mode = timelineMode,
                onMode = { timelineMode = it },
                onClose = { viewModel.toggleTimeline() },
                modifier = when (timelineMode) {
                    1 -> Modifier.width(splitWidth).fillMaxHeight()
                    2 -> Modifier.fillMaxSize()
                    else -> Modifier.fillMaxWidth().height(dockHeight)
                }.padding(top = when (timelineMode) {
                    1 -> 64.dp
                    2 -> 6.dp
                    else -> 0.dp
                })
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = menuOpen,
            enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(160)) { -it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.TopLeft)
                .padding(top = 62.dp, bottom = 6.dp)
                .absolutePadding(left = 6.dp)
        ) {
            val close = { menuOpen = false }
            RuMenuPanel(
                title = state.scene.metadata.name,
                tabs = listOf("المشروع", "التحكم", "العرض"),
                onClose = close
            ) { tab ->
                when (tab) {
                    0 -> {
                        RuSection("الملف")
                        RuPair("المشاريع", { close(); onBackToHub() }, "حفظ", { close(); viewModel.saveProject() })
                        RuPair("استيراد", { close(); importLauncher.launch(arrayOf("*/*")) }, "تصدير / صورة", { close(); showExportDialog = true })
                        RuSection("المجسم")
                        RuPair("إضافة مجسم", { close(); showAddDialog = true }, "الإعدادات", { close(); onOpenSettings() })
                    }
                    1 -> {
                        RuToggle("المحاذاة أثناء التحريك", state.snapToGrid) {
                            onSettingsChanged(settings.copy(snapToGrid = !state.snapToGrid))
                        }
                        RuSection("خطوة التحريك")
                        val steps = listOf(0.25f, 0.5f, 1f, 2f, 4f)
                        RuChips(steps.map { it.toString().removeSuffix(".0") to (it == state.gridStep) }) {
                            onSettingsChanged(settings.copy(snapToGrid = true, gridStep = steps[it]))
                        }
                        RuSection("خطوة التدوير")
                        val angles = listOf(5f, 15f, 30f, 45f, 90f)
                        RuChips(angles.map { it.toInt().toString() + "°" to (it == state.angleSnapDeg) }) {
                            onSettingsChanged(settings.copy(snapToGrid = true, angleSnapDeg = angles[it]))
                        }
                        RuSection("الكاميرا")
                        RuPair("تركيز", onFrameCamera, "تبديل المنظر", cycleView)
                    }
                    else -> {
                        RuToggle("الأرضية", state.showGrid) { viewModel.toggleGrid() }
                        RuToggle("عدّاد الإطارات", settings.showStatsOverlay) {
                            onSettingsChanged(settings.copy(showStatsOverlay = !settings.showStatsOverlay))
                        }
                        RuSection("التظليل")
                        for (row in SHADING_PILLS.chunked(3)) {
                            RuChips(row.map { it.label to (it.mode == state.shadingMode) }) { viewModel.setShadingMode(row[it].mode) }
                        }
                    }
                }
            }
        }
        }
    }

    if (showAddDialog) {
        AddObjectDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { typeId -> viewModel.addPrimitive(typeId) },
            onAddCustomPart = { name, shape, width, height, depth, segments, wallThickness ->
                viewModel.addCustomPart(
                    name = name,
                    shape = shape,
                    width = width,
                    height = height,
                    depth = depth,
                    segments = segments,
                    wallThickness = wallThickness
                )
            }
        )
    }

    if (showExportDialog) {
        ExportRenderDialog(
            onDismiss = { showExportDialog = false },
            onExport = { formatId -> viewModel.exportScene(formatId) },
            onRenderPng = {
                viewModel.renderViewportPng(renderer::captureFilament)
            }
        )
    }

}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StudioTooltipIconButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    enabled: Boolean = true,
    useSecondaryAccent: Boolean = false,
    tintOverride: Color? = null,
    containerOverride: Color? = null,
    sizeDp: Int = 34,
    iconSizeDp: Int = 18,
    onClick: () -> Unit,
    onShowTooltip: (String) -> Unit
) {
    val activeBg = when {
        containerOverride != null -> containerOverride
        useSecondaryAccent -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val activeFg = when {
        tintOverride != null -> tintOverride
        useSecondaryAccent -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    val bg by animateColorAsState(
        targetValue = when {
            active -> activeBg
            containerOverride != null -> containerOverride
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "tipBtnBg"
    )
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            active -> activeFg
            tintOverride != null -> tintOverride
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "tipBtnFg"
    )
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = bg,
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(11.dp))
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = { onShowTooltip(label) }
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(iconSizeDp.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StudioTopBar(
    projectName: String,
    canUndo: Boolean,
    canRedo: Boolean,
    shadingMode: ShadingMode,
    showGrid: Boolean,
    showTimeline: Boolean,
    showHierarchy: Boolean,
    showInspector: Boolean,
    onBackToHub: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSelectShading: (ShadingMode) -> Unit,
    onOpenAddDialog: () -> Unit,
    onImport: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onSave: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleTimeline: () -> Unit,
    onToggleHierarchy: () -> Unit,
    onToggleInspector: () -> Unit,
    onShowTooltip: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StudioTooltipIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "رجوع للرئيسية",
                    containerOverride = Color.Transparent,
                    tintOverride = MaterialTheme.colorScheme.onSurface,
                    sizeDp = 34,
                    iconSizeDp = 20,
                    onClick = onBackToHub,
                    onShowTooltip = onShowTooltip
                )

                Text(
                    text = projectName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 2.dp)
                )

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                StudioTooltipIconButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    label = "تراجع",
                    enabled = canUndo,
                    containerOverride = Color.Transparent,
                    tintOverride = MaterialTheme.colorScheme.onSurface,
                    iconSizeDp = 20,
                    onClick = onUndo,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.AutoMirrored.Rounded.Redo,
                    label = "إعادة",
                    enabled = canRedo,
                    containerOverride = Color.Transparent,
                    tintOverride = MaterialTheme.colorScheme.onSurface,
                    iconSizeDp = 20,
                    onClick = onRedo,
                    onShowTooltip = onShowTooltip
                )

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                // All-Icon Shading Mode Segmented Bar (hold any icon to see its name)
                ShadingSegmentedIcons(
                    selected = shadingMode,
                    onSelect = onSelectShading,
                    onShowTooltip = onShowTooltip
                )

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                // All-Icon Primary Actions: Add, Export, Save
                StudioTooltipIconButton(
                    icon = Icons.Rounded.Add,
                    label = "إضافة مجسم",
                    active = true,
                    iconSizeDp = 20,
                    onClick = onOpenAddDialog,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.FileUpload,
                    label = "استيراد OBJ / STL / RBXMX",
                    iconSizeDp = 19,
                    onClick = onImport,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.FileDownload,
                    label = "تصدير / صورة",
                    tintOverride = MaterialTheme.colorScheme.secondary,
                    iconSizeDp = 19,
                    onClick = onOpenExportDialog,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.Save,
                    label = "حفظ المشروع",
                    tintOverride = MaterialTheme.colorScheme.tertiary,
                    iconSizeDp = 19,
                    onClick = onSave,
                    onShowTooltip = onShowTooltip
                )

                VerticalDivider(
                    modifier = Modifier.height(22.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )

                // Right-side panel & workspace toggles
                StudioTooltipIconButton(
                    icon = if (showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                    label = "الشبكة",
                    active = showGrid,
                    iconSizeDp = 19,
                    onClick = onToggleGrid,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.Timeline,
                    label = "الخط الزمني",
                    active = showTimeline,
                    iconSizeDp = 19,
                    onClick = onToggleTimeline,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.AccountTree,
                    label = "قائمة العناصر",
                    active = showHierarchy,
                    iconSizeDp = 19,
                    onClick = onToggleHierarchy,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.Tune,
                    label = "الخصائص",
                    active = showInspector,
                    iconSizeDp = 19,
                    onClick = onToggleInspector,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.Settings,
                    label = "إعدادات الاستوديو",
                    iconSizeDp = 19,
                    onClick = onOpenSettings,
                    onShowTooltip = onShowTooltip
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        }
    }
}

private data class ShadingPillSpec(
    val mode: ShadingMode,
    val label: String,
    val icon: ImageVector
)

private val SHADING_PILLS = listOf(
    ShadingPillSpec(ShadingMode.PBR, "عرض واقعي", Icons.Rounded.AutoAwesome),
    ShadingPillSpec(ShadingMode.SOLID, "عرض مصمت", Icons.Rounded.ViewInAr),
    ShadingPillSpec(ShadingMode.MATCAP, "عرض طيني", Icons.Rounded.Contrast),
    ShadingPillSpec(ShadingMode.WIREFRAME, "هيكل سلكي", Icons.Rounded.Grid4x4)
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShadingSegmentedIcons(
    selected: ShadingMode,
    onSelect: (ShadingMode) -> Unit,
    onShowTooltip: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.height(34.dp)
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SHADING_PILLS.forEach { spec ->
                val isSelected = selected == spec.mode
                val bg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    label = "shadingPillBg"
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "shadingPillFg"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .combinedClickable(
                            onClick = { onSelect(spec.mode) },
                            onLongClick = { onShowTooltip(spec.label) }
                        )
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = spec.label,
                        tint = fg,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSelectorPill(
    mode: InteractionMode,
    onSelectMode: (InteractionMode) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }

    val (label, icon) = when (mode) {
        InteractionMode.OBJECT -> "مجسم" to Icons.Rounded.ViewInAr
        InteractionMode.EDIT_VERTEX,
        InteractionMode.EDIT_EDGE,
        InteractionMode.EDIT_FACE -> "تعديل" to Icons.Rounded.Edit
        InteractionMode.SCULPT -> "نحت" to Icons.Rounded.Brush
        InteractionMode.POSE -> "وضعية" to Icons.Rounded.AccessibilityNew
    }

    Surface(
        onClick = { showDialog = true },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = "تغيير الوضع",
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp)
            )
        }
    }

    if (showDialog) {
        val modes = listOf(
            Triple(InteractionMode.OBJECT, "وضع المجسم", "تحديد وتحريك وتدوير وتحجيم المجسمات"),
            Triple(InteractionMode.EDIT_FACE, "وضع التعديل", "تعديل النقاط والحواف والوجوه"),
            Triple(InteractionMode.SCULPT, "وضع النحت", "نحت المجسمات بالفرش"),
            Triple(InteractionMode.POSE, "وضع الوضعيات", "تحريك الهياكل والعظام")
        )
        val icons = listOf(
            Icons.Rounded.ViewInAr,
            Icons.Rounded.Edit,
            Icons.Rounded.Brush,
            Icons.Rounded.AccessibilityNew
        )
        AlertDialog(
            onDismissRequest = { showDialog = false },
            icon = {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = "وضع العمل",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    modes.forEachIndexed { idx, (targetMode, title, desc) ->
                        val isSelected = when (targetMode) {
                            InteractionMode.EDIT_FACE -> mode == InteractionMode.EDIT_VERTEX ||
                                mode == InteractionMode.EDIT_EDGE ||
                                mode == InteractionMode.EDIT_FACE
                            else -> mode == targetMode
                        }
                        Surface(
                            onClick = {
                                showDialog = false
                                // Edit mode opens on vertices, where the points are visible.
                                onSelectMode(
                                    if (targetMode == InteractionMode.EDIT_FACE) InteractionMode.EDIT_VERTEX else targetMode
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = icons[idx],
                                    contentDescription = title,
                                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("إغلاق")
                }
            }
        )
    }
}

@Composable
private fun FloatingToolRail(
    gizmoTool: GizmoTool,
    snapToGrid: Boolean,
    onSelectGizmo: (GizmoTool) -> Unit,
    onToggleSnap: () -> Unit,
    onShowTooltip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FloatingRailIconButton(
                icon = Icons.Rounded.NearMe,
                contentDescription = "تحديد",
                selected = gizmoTool == GizmoTool.SELECT,
                onClick = { onSelectGizmo(GizmoTool.SELECT) },
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = RoModelIcons.GizmoMove,
                contentDescription = "تحريك",
                selected = gizmoTool == GizmoTool.MOVE,
                onClick = { onSelectGizmo(GizmoTool.MOVE) },
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = RoModelIcons.GizmoRotate,
                contentDescription = "تدوير",
                selected = gizmoTool == GizmoTool.ROTATE,
                onClick = { onSelectGizmo(GizmoTool.ROTATE) },
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = RoModelIcons.GizmoScale,
                contentDescription = "تغيير الحجم",
                selected = gizmoTool == GizmoTool.SCALE,
                onClick = { onSelectGizmo(GizmoTool.SCALE) },
                onShowTooltip = onShowTooltip
            )
            HorizontalDivider(
                modifier = Modifier
                    .width(24.dp)
                    .padding(vertical = 2.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
            FloatingRailIconButton(
                icon = Icons.Rounded.GpsFixed,
                contentDescription = "محاذاة للشبكة",
                selected = snapToGrid,
                useSecondaryAccent = true,
                onClick = onToggleSnap,
                onShowTooltip = onShowTooltip
            )
        }
    }
}

@Composable
private fun FloatingCameraStrip(
    showGrid: Boolean,
    postFxActive: Boolean,
    onFrameCamera: () -> Unit,
    onResetCamera: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenPostFx: () -> Unit,
    onShowTooltip: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier.padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FloatingRailIconButton(
                icon = Icons.Rounded.CenterFocusStrong,
                contentDescription = "توسيط المحدد",
                selected = false,
                onClick = onFrameCamera,
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = Icons.Rounded.ViewInAr,
                contentDescription = "تبديل المنظر",
                selected = false,
                onClick = onResetCamera,
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = if (showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                contentDescription = "شبكة الأرضية",
                selected = showGrid,
                onClick = onToggleGrid,
                onShowTooltip = onShowTooltip
            )
            FloatingRailIconButton(
                icon = Icons.Rounded.AutoAwesome,
                contentDescription = "المؤثرات",
                selected = postFxActive,
                useSecondaryAccent = true,
                onClick = onOpenPostFx,
                onShowTooltip = onShowTooltip
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FloatingRailIconButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    useSecondaryAccent: Boolean = false,
    onClick: () -> Unit,
    onShowTooltip: (String) -> Unit
) {
    val activeBg = if (useSecondaryAccent) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val activeFg = if (useSecondaryAccent) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    val bg by animateColorAsState(
        targetValue = if (selected) activeBg else Color.Transparent,
        label = "floatingRailBg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) activeFg else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "floatingRailFg"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = { onShowTooltip(contentDescription) }
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ObjectQuickActionBar(
    multiSelect: Boolean,
    onToggleMulti: () -> Unit,
    hasSelection: Boolean,
    onDelete: () -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onShowTooltip: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
        tonalElevation = 6.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StudioTooltipIconButton(
                icon = Icons.Rounded.Delete,
                label = "حذف المحدد",
                enabled = hasSelection,
                containerOverride = Color.Transparent,
                tintOverride = MaterialTheme.colorScheme.error,
                onClick = onDelete,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.Rounded.Add,
                label = "إضافة مجسم",
                active = true,
                iconSizeDp = 19,
                onClick = onAdd,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.Rounded.ContentCopy,
                label = "نسخ المحدد",
                enabled = hasSelection,
                containerOverride = Color.Transparent,
                tintOverride = MaterialTheme.colorScheme.onSurface,
                iconSizeDp = 17,
                onClick = onDuplicate,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.Rounded.LibraryAddCheck,
                label = "تحديد متعدد",
                active = multiSelect,
                iconSizeDp = 18,
                onClick = onToggleMulti,
                onShowTooltip = onShowTooltip
            )
        }
    }
}

/** Reads its own numbers once a second, so only this label recomposes. Tap to restart. */
@Composable
private fun PerfPanel(modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val runtime = Runtime.getRuntime()
            text = String.format(
                java.util.Locale.US,
                (if (PerfStats.idle) "سكون · " else "") + "frame %.1f ms · 1%% %.1f ms\nupload %d · last %.1f · max %.1f ms\nparts %d · skipped %d · prep %.1f ms\njava %d MB · native %d MB",
                PerfStats.averageFrameMs(), PerfStats.worstFrameMs(),
                PerfStats.rebuilds, PerfStats.lastRebuildMs, PerfStats.worstRebuildMs,
                PerfStats.uploadedParts, PerfStats.supersededParts, PerfStats.preparationMs,
                (runtime.totalMemory() - runtime.freeMemory()) shr 20,
                android.os.Debug.getNativeHeapAllocatedSize() shr 20
            )
            delay(1000)
        }
    }
    RuPanel(modifier = modifier.clickable { PerfStats.reset() }) {
        Text(text, fontSize = 10.sp, lineHeight = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
private fun ViewportStatsChip(
    fps: Int,
    vertexCount: Int,
    triangleCount: Int
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiary)
            )
            Text(
                text = "${fps} FPS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "•",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "النقاط: ${formatCompactCount(vertexCount)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "•",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "المثلثات: ${formatCompactCount(triangleCount)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusToastPill(message: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
        tonalElevation = 4.dp
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

private data class EditActionSpec(
    val opId: String,
    val label: String,
    val icon: ImageVector
)

private val EDIT_MODE_ACTIONS = listOf(
    EditActionSpec("extrude", "سحب الوجه", RoModelIcons.Extrude),
    EditActionSpec("inset", "تصغير داخلي", RoModelIcons.Inset),
    EditActionSpec("subdivide", "تقسيم", RoModelIcons.Subdivide),
    EditActionSpec("bevel", "تنعيم الحافة", RoModelIcons.Bevel),
    EditActionSpec("mirrorx", "عكس X", RoModelIcons.Mirror),
    EditActionSpec("smooth", "تنعيم المجسم", RoModelIcons.SmoothMesh)
)

@Composable
private fun EditModeActionBar(
    interactionMode: InteractionMode,
    onSelectSubMode: (InteractionMode) -> Unit,
    onMeshOp: (String) -> Unit,
    onShowTooltip: (String) -> Unit,
    hasSelection: Boolean,
    onMerge: () -> Unit,
    onDissolve: () -> Unit,
    onLoopCut: () -> Unit,
    knifeActive: Boolean,
    onKnifeToggle: () -> Unit,
    onBridge: () -> Unit,
    bevelSegments: Int,
    onBevel: () -> Unit,
    onBevelSegments: () -> Unit,
    onSubdivideSurface: () -> Unit,
    remeshResolution: Int,
    onRemesh: () -> Unit,
    onRemeshResolution: () -> Unit,
    onClearSelection: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        tonalElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val subModes = listOf(
                Triple(InteractionMode.EDIT_VERTEX, "رؤوس", RoModelIcons.VertexMode),
                Triple(InteractionMode.EDIT_EDGE, "حواف", RoModelIcons.EdgeMode),
                Triple(InteractionMode.EDIT_FACE, "أوجه", RoModelIcons.FaceMode)
            )
            subModes.forEach { (subMode, label, icon) ->
                val active = interactionMode == subMode
                val content = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                Surface(
                    onClick = { onSelectSubMode(subMode) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
                        Text(label, fontSize = 12.sp, color = content)
                    }
                }
            }

            VerticalDivider(
                modifier = Modifier.height(20.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            )

            TextButton(onClick = onSubdivideSurface) { Text("تنعيم السطح", fontSize = 12.sp) }
            TextButton(onClick = onRemesh) { Text("إعادة الشبكة", fontSize = 12.sp) }
            TextButton(onClick = onRemeshResolution) { Text("دقة: $remeshResolution", fontSize = 12.sp) }
            TextButton(onClick = onKnifeToggle) {
                Text(if (knifeActive) "✓ سكين" else "سكين", fontSize = 12.sp)
            }
            if (interactionMode == InteractionMode.EDIT_EDGE) {
                TextButton(onClick = onBevel) { Text("شطف", fontSize = 12.sp) }
                TextButton(onClick = onBevelSegments) { Text("مقاطع: $bevelSegments", fontSize = 12.sp) }
            }
            if (hasSelection) {
                TextButton(onClick = onClearSelection) { Text("إلغاء التحديد", fontSize = 12.sp) }
                if (interactionMode == InteractionMode.EDIT_EDGE) {
                    TextButton(onClick = onLoopCut) { Text("قطع حلقي", fontSize = 12.sp) }
                }
                if (interactionMode != InteractionMode.EDIT_VERTEX) {
                    TextButton(onClick = onBridge) { Text("جسر", fontSize = 12.sp) }
                }
                TextButton(onClick = onMerge) { Text("دمج", fontSize = 12.sp) }
                if (interactionMode == InteractionMode.EDIT_VERTEX) {
                    TextButton(onClick = onDissolve) { Text("إذابة", fontSize = 12.sp) }
                }
            }

            EDIT_MODE_ACTIONS.forEach { action ->
                StudioTooltipIconButton(
                    icon = action.icon,
                    label = action.label,
                    active = false,
                    tintOverride = MaterialTheme.colorScheme.primary,
                    sizeDp = 44,
                    iconSizeDp = 21,
                    onClick = { onMeshOp(action.opId) },
                    onShowTooltip = onShowTooltip
                )
            }
        }
    }
}

@Composable
private fun SculptQuickActionBar(
    invert: Boolean,
    symmetryX: Boolean,
    onSubdivide: () -> Unit,
    onToggleInvert: () -> Unit,
    onToggleSymmetryX: () -> Unit,
    onUndo: () -> Unit,
    onShowTooltip: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        tonalElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StudioTooltipIconButton(
                icon = RoModelIcons.Subdivide,
                label = "تقسيم المجسم (تفاصيل أكثر)",
                tintOverride = MaterialTheme.colorScheme.primary,
                sizeDp = 44,
                iconSizeDp = 21,
                onClick = onSubdivide,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.Rounded.Exposure,
                label = if (invert) "الفرشاة: طرح (-)" else "الفرشاة: إضافة (+)",
                active = invert,
                useSecondaryAccent = true,
                sizeDp = 44,
                iconSizeDp = 21,
                onClick = onToggleInvert,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = RoModelIcons.Mirror,
                label = if (symmetryX) "تناظر X: مفعل" else "تناظر X: متوقف",
                active = symmetryX,
                sizeDp = 44,
                iconSizeDp = 21,
                onClick = onToggleSymmetryX,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.AutoMirrored.Rounded.Undo,
                label = "تراجع عن النحت",
                sizeDp = 44,
                iconSizeDp = 21,
                onClick = onUndo,
                onShowTooltip = onShowTooltip
            )
        }
    }
}

private fun formatCompactCount(count: Int): String = when {
    count >= 1_000_000 -> String.format("%.1fM", count / 1_000_000f)
    count >= 1_000 -> String.format("%.1fk", count / 1_000f)
    else -> count.toString()
}

@Composable
private fun EditorSideRail(
    showHierarchy: Boolean,
    showInspector: Boolean,
    showPostFx: Boolean,
    showTimeline: Boolean,
    onToggleHierarchy: () -> Unit,
    onToggleInspector: () -> Unit,
    onPostFx: () -> Unit,
    onTimeline: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    RuRail(modifier) {
        RuItem(Icons.Rounded.AccountTree, "العناصر", onToggleHierarchy, active = showHierarchy)
        RuItem(Icons.Rounded.Tune, "الخصائص", onToggleInspector, active = showInspector)
        RuItem(Icons.Rounded.AutoAwesome, "المؤثرات", onPostFx, active = showPostFx)
        RuItem(Icons.Rounded.Timeline, "التحريك", onTimeline, active = showTimeline)
    }
}
