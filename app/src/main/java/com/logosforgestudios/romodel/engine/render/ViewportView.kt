package com.logosforgestudios.romodel.engine.render

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.mesh.ElementEditing
import com.logosforgestudios.romodel.engine.mesh.KnifeStroke
import com.logosforgestudios.romodel.engine.mesh.MeshElement
import com.logosforgestudios.romodel.ui.studio.elementKind
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import com.logosforgestudios.romodel.engine.scene.ShadingMode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import kotlin.math.hypot

/**
 * Composable 3D Viewport powered 100% by Google Filament 1.69.5 (Vulkan + OpenGL ES backends),
 * sharing [ViewportRenderer] for unified camera math, raycast picking, and calibrated 3D gizmos.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun ViewportView(
    scene: StudioScene,
    selectedNodeId: String?,
    shadingMode: ShadingMode,
    interactionMode: InteractionMode,
    gizmoTool: GizmoTool,
    showGrid: Boolean,
    renderer: ViewportRenderer,
    modifier: Modifier = Modifier,
    settings: StudioSettings = StudioSettings(),
    onFpsUpdate: (Int) -> Unit = {},
    onSelectNode: (String?) -> Unit = {},
    onGizmoDrag: (axis: Int, delta: Float, tool: GizmoTool) -> Unit = { _, _, _ -> },
    onGizmoDragEnd: () -> Unit = {},
    onSculptStroke: (nodeId: String, worldHitPos: Vec3) -> Unit = { _, _ -> },
    onSculptStrokeEnd: () -> Unit = {},
    extraSelectedIds: Set<String> = emptySet(),
    selectedElements: List<MeshElement> = emptyList(),
    onTapElement: (MeshElement?) -> Unit = {},
    knifeActive: Boolean = false,
    onKnife: (KnifeStroke) -> Unit = {}
) {
    val context = LocalContext.current

    val currentSelectedNodeId by rememberUpdatedState(selectedNodeId)
    val currentInteractionMode by rememberUpdatedState(interactionMode)
    val currentGizmoTool by rememberUpdatedState(gizmoTool)
    val currentSettings by rememberUpdatedState(settings)
    val currentOnFpsUpdate by rememberUpdatedState(onFpsUpdate)
    val currentOnSelectNode by rememberUpdatedState(onSelectNode)
    val currentOnTapElement by rememberUpdatedState(onTapElement)
    val currentOnGizmoDrag by rememberUpdatedState(onGizmoDrag)
    val currentOnGizmoDragEnd by rememberUpdatedState(onGizmoDragEnd)
    val currentOnSculptStroke by rememberUpdatedState(onSculptStroke)
    val currentOnSculptStrokeEnd by rememberUpdatedState(onSculptStrokeEnd)

    val currentKnifeActive by rememberUpdatedState(knifeActive)
    val currentOnKnife by rememberUpdatedState(onKnife)
    var knifeLine by remember { mutableStateOf<List<Offset>?>(null) }

    var filamentFailed by remember { mutableStateOf(false) }

    // Keep shared ViewportRenderer state synchronized for picking, camera, and gizmo math
    SideEffect {
        renderer.updateScene(scene)
        renderer.gizmoPivot = elementPivot(scene, selectedNodeId, selectedElements)
        renderer.selectedNodeId = selectedNodeId
        renderer.shadingMode = shadingMode
        renderer.interactionMode = interactionMode
        renderer.gizmoTool = gizmoTool
        renderer.showGrid = showGrid
        renderer.touchRadiusPx = 24f * context.resources.displayMetrics.density
        renderer.outlineColorHex = settings.outlineColorHex
        renderer.outlineThickness = settings.outlineThickness
        renderer.gizmoSensitivity = settings.gizmoSensitivity
        renderer.orbitSensitivity = settings.orbitSensitivity
        renderer.onFpsUpdate = { fps -> currentOnFpsUpdate(fps) }
    }

    val touchSlop = remember(context) {
        ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(10f)
    }

    val touchController = remember(renderer, touchSlop) {
        ViewportTouchController(
            renderer = renderer,
            touchSlop = touchSlop,
            getSelectedNodeId = { currentSelectedNodeId },
            getInteractionMode = { currentInteractionMode },
            getGizmoTool = { currentGizmoTool },
            getGizmoSensitivity = { currentSettings.gizmoSensitivity },
            getOrbitSensitivity = { currentSettings.orbitSensitivity },
            onSelectNode = { currentOnSelectNode(it) },
            onTapElement = { currentOnTapElement(it) },
            onGizmoDrag = { axis, delta, tool -> currentOnGizmoDrag(axis, delta, tool) },
            onGizmoDragEnd = { currentOnGizmoDragEnd() },
            onSculptStroke = { nodeId, hit -> currentOnSculptStroke(nodeId, hit) },
            onSculptStrokeEnd = { currentOnSculptStrokeEnd() },
            isKnifeActive = { currentKnifeActive },
            onKnifeLine = { knifeLine = it },
            onKnife = { currentOnKnife(it) }
        )
    }

    if (filamentFailed) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "3D Viewport unavailable on this device",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        Box(modifier = modifier) {
        FilamentViewportHost(
            scene = scene,
            selectedNodeId = selectedNodeId,
            extraSelectedIds = extraSelectedIds,
            selectedElements = selectedElements,
            shadingMode = shadingMode,
            interactionMode = interactionMode,
            gizmoTool = gizmoTool,
            showGrid = showGrid,
            renderer = renderer,
            settings = settings,
            onTouchEvent = { event -> touchController.onTouchEvent(event) },
            onFpsUpdate = { fps -> currentOnFpsUpdate(fps) },
            onFilamentUnavailable = { filamentFailed = true },
            modifier = Modifier.fillMaxSize()
        )
        Canvas(Modifier.fillMaxSize()) {
            knifeLine?.let { path ->
                path.zipWithNext { a, b -> drawLine(Color(0xFFFFC107), a, b, strokeWidth = 2.dp.toPx()) }
                path.forEach { drawCircle(Color.White, 3.dp.toPx(), it) }
            }
        }
        }
    }
}

/**
 * Low-latency multi-touch gesture state machine for the 3D viewport:
 * - 1-finger tap: 3D raycast object selection
 * - 1-finger drag: Gizmo axis transform (if hit), Sculpt stroke (in Sculpt Mode), or Camera Orbit
 * - 2-finger pinch + drag: Simultaneous Camera Zoom & Pan
 */
internal class ViewportTouchController(
    private val renderer: ViewportRenderer,
    private val touchSlop: Float,
    private val getSelectedNodeId: () -> String?,
    private val getInteractionMode: () -> InteractionMode,
    private val getGizmoTool: () -> GizmoTool,
    private val getGizmoSensitivity: () -> Float,
    private val getOrbitSensitivity: () -> Float,
    private val onSelectNode: (String?) -> Unit,
    private val onTapElement: (MeshElement?) -> Unit,
    private val onGizmoDrag: (axis: Int, delta: Float, tool: GizmoTool) -> Unit,
    private val onGizmoDragEnd: () -> Unit,
    private val onSculptStroke: (nodeId: String, worldHitPos: Vec3) -> Unit,
    private val onSculptStrokeEnd: () -> Unit,
    private val isKnifeActive: () -> Boolean,
    private val onKnifeLine: (List<Offset>?) -> Unit,
    private val onKnife: (KnifeStroke) -> Unit
) {
    private enum class GestureMode {
        NONE,
        ORBIT,
        GIZMO_DRAG,
        SCULPT,
        KNIFE,
        TWO_FINGER_NAV
    }

    private var mode = GestureMode.NONE
    private var activeGizmoAxis = -1
    private var activeSculptNodeId: String? = null

    private val knifeSamples = ArrayList<Offset>()
    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var movedBeyondSlop = false

    private var lastX = 0f
    private var lastY = 0f

    private var lastMidX = 0f
    private var lastMidY = 0f
    private var lastSpan = 0f

    fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastX = event.x
                lastY = event.y
                downTimeMs = event.eventTime
                movedBeyondSlop = false
                activeGizmoAxis = -1
                activeSculptNodeId = null

                val interaction = getInteractionMode()
                val selId = getSelectedNodeId()
                val tool = getGizmoTool()

                if (isKnifeActive() && interaction.elementKind() != null && selId != null) {
                    knifeSamples.clear()
                    knifeSamples.add(Offset(downX, downY))
                    mode = GestureMode.KNIFE
                    return true
                }

                if (interaction == InteractionMode.SCULPT && selId != null) {
                    val hit = renderer.pickMeshHit(selId, event.x, event.y)
                    if (hit != null) {
                        mode = GestureMode.SCULPT
                        activeSculptNodeId = selId
                        movedBeyondSlop = true
                        onSculptStroke(selId, hit)
                        return true
                    }
                }

                if (interaction != InteractionMode.SCULPT && selId != null && tool != GizmoTool.SELECT) {
                    val hitAxis = renderer.pickGizmoAxisAt(event.x, event.y)
                    if (hitAxis != -1) {
                        mode = GestureMode.GIZMO_DRAG
                        activeGizmoAxis = hitAxis
                        renderer.activeGizmoAxis = hitAxis
                        // In edit mode the gizmo sits on the picked point, so a touch that does
                        // not move has to stay a tap (to deselect it, or pick a neighbour).
                        movedBeyondSlop = interaction.elementKind() == null
                        return true
                    }
                }

                mode = GestureMode.ORBIT
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    finishSingleFingerActionIfNeeded()
                    mode = GestureMode.TWO_FINGER_NAV
                    movedBeyondSlop = true
                    lastMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    lastMidY = (event.getY(0) + event.getY(1)) * 0.5f
                    lastSpan = hypot(
                        event.getX(1) - event.getX(0),
                        event.getY(1) - event.getY(0)
                    ).coerceAtLeast(1f)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == GestureMode.TWO_FINGER_NAV && event.pointerCount >= 2) {
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val span = hypot(
                        event.getX(1) - event.getX(0),
                        event.getY(1) - event.getY(0)
                    ).coerceAtLeast(1f)

                    val dx = midX - lastMidX
                    val dy = midY - lastMidY
                    val orbitSens = getOrbitSensitivity().coerceIn(0.2f, 3.0f)
                    if (absVal(dx) > 0.25f || absVal(dy) > 0.25f) {
                        renderer.camera.pan(dx * orbitSens, dy * orbitSens)
                    }
                    if (lastSpan > 1f) {
                        val scale = span / lastSpan
                        if (absVal(scale - 1f) > 0.002f) {
                            renderer.camera.zoom(scale)
                        }
                    }

                    lastMidX = midX
                    lastMidY = midY
                    lastSpan = span
                    return true
                }

                if (event.pointerCount == 1) {
                    val x = event.x
                    val y = event.y
                    val dx = x - lastX
                    val dy = y - lastY
                    lastX = x
                    lastY = y

                    if (!movedBeyondSlop && hypot(x - downX, y - downY) > touchSlop) {
                        movedBeyondSlop = true
                    }

                    when (mode) {
                        GestureMode.KNIFE -> {
                            if (movedBeyondSlop) {
                                val p = Offset(x, y)
                                onKnifeLine(simplifyKnife(knifeSamples + p, touchSlop * 1.5f))
                                if ((p - knifeSamples.last()).getDistance() >= touchSlop) knifeSamples.add(p)
                                if (knifeSamples.size > 256) {
                                    val reduced = simplifyKnife(knifeSamples, touchSlop.toFloat())
                                    knifeSamples.clear()
                                    knifeSamples.addAll(reduced)
                                }
                            }
                        }

                        GestureMode.SCULPT -> {
                            val nodeId = activeSculptNodeId
                            if (nodeId != null) {
                                val hit = renderer.pickMeshHit(nodeId, x, y)
                                if (hit != null) {
                                    onSculptStroke(nodeId, hit)
                                }
                            }
                        }

                        GestureMode.GIZMO_DRAG -> {
                            if (activeGizmoAxis in 0..2 && movedBeyondSlop) {
                                val tool = getGizmoTool()
                                val delta = if (tool == GizmoTool.ROTATE) {
                                    ((dx - dy) * 0.22f * getGizmoSensitivity()).coerceIn(-10f, 10f)
                                } else {
                                    renderer.computeAxisDragDelta(activeGizmoAxis, dx, dy)
                                }
                                if (absVal(delta) > 1e-5f) {
                                    onGizmoDrag(activeGizmoAxis, delta, tool)
                                }
                            }
                        }

                        GestureMode.ORBIT -> {
                            if (movedBeyondSlop) {
                                val orbitSens = getOrbitSensitivity().coerceIn(0.2f, 3.0f)
                                renderer.camera.orbit(dx * orbitSens, dy * orbitSens)
                            }
                        }

                        else -> Unit
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == GestureMode.TWO_FINGER_NAV && event.pointerCount <= 2) {
                    // Transition cleanly back to idle until remaining finger lifts to avoid jump
                    mode = GestureMode.NONE
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val isTap = !movedBeyondSlop &&
                    (mode == GestureMode.ORBIT || mode == GestureMode.GIZMO_DRAG) &&
                    (event.eventTime - downTimeMs) < 320L

                if (mode == GestureMode.KNIFE && movedBeyondSlop) {
                    val points = simplifyKnife(knifeSamples + Offset(event.x, event.y), touchSlop * 1.5f)
                    val strokes = points.zipWithNext { a, b -> renderer.knifeStroke(a.x, a.y, b.x, b.y) }
                        .filterNotNull()
                    if (strokes.isNotEmpty() && strokes.size == points.size - 1) {
                        onKnife(strokes.first().copy(to = strokes.last().to, bends = strokes.dropLast(1).map { it.to }))
                    }
                }
                finishSingleFingerActionIfNeeded()
                mode = GestureMode.NONE

                if (isTap) {
                    val kind = getInteractionMode().elementKind()
                    val selected = getSelectedNodeId()
                    val element = if (kind != null && selected != null) {
                        renderer.pickElement(selected, kind, event.x, event.y)
                    } else null
                    if (element != null) {
                        onTapElement(element)
                    } else {
                        val hitNodeId = renderer.pickNodeAt(event.x, event.y)
                        if (kind != null) onTapElement(null)
                        // In edit mode a near miss keeps the mesh being edited.
                        if (kind == null || (hitNodeId != null && hitNodeId != selected)) onSelectNode(hitNodeId)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                finishSingleFingerActionIfNeeded()
                mode = GestureMode.NONE
                return true
            }
        }
        return false
    }

    private fun finishSingleFingerActionIfNeeded() {
        // A second finger or a cancelled touch drops the stroke without cutting.
        if (mode == GestureMode.KNIFE) onKnifeLine(null)
        if (mode == GestureMode.GIZMO_DRAG) {
            renderer.activeGizmoAxis = -1
            activeGizmoAxis = -1
            onGizmoDragEnd()
        } else if (mode == GestureMode.SCULPT) {
            activeSculptNodeId = null
            onSculptStrokeEnd()
        }
    }

    private fun absVal(v: Float): Float = if (v < 0f) -v else v
}

/** Keep the most pronounced bends, removing finger jitter and bounding the number of mesh passes. */
internal fun simplifyKnife(points: List<Offset>, tolerance: Float): List<Offset> {
    if (points.size <= 2) return points.toList()
    val keep = mutableListOf(0, points.lastIndex)
    while (keep.size < 9) {
        var best = tolerance
        var index = -1
        for ((a, b) in keep.zipWithNext()) {
            val d = points[b] - points[a]
            val len = (d.x * d.x + d.y * d.y).coerceAtLeast(1e-6f)
            for (i in a + 1 until b) {
                val p = points[i] - points[a]
                val t = ((p.x * d.x + p.y * d.y) / len).coerceIn(0f, 1f)
                val distance = (p - d * t).getDistance()
                if (distance > best) {
                    best = distance
                    index = i
                }
            }
        }
        if (index < 0) break
        keep.add(index)
        keep.sort()
    }
    return keep.map { points[it] }
}

internal fun elementPivot(scene: StudioScene, nodeId: String?, elements: List<MeshElement>): Vec3? {
    val node = nodeId?.let { scene.findNode(it) } ?: return null
    val mesh = node.mesh ?: return null
    val indices = elements.flatMapTo(HashSet()) { it.indices }.filter { it < mesh.vertexCount }
    if (indices.isEmpty()) return null
    val world = scene.getWorldMatrix(node.id)
    var sum = Vec3.ZERO
    for (v in indices) sum += world.transformPoint(ElementEditing.position(mesh.vertices, v))
    return sum / indices.size.toFloat()
}
