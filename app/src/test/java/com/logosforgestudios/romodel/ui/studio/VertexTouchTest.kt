package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import android.view.MotionEvent
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.math.Vec4
import com.logosforgestudios.romodel.engine.mesh.ElementEditing
import com.logosforgestudios.romodel.engine.mesh.HalfEdgeMesh
import com.logosforgestudios.romodel.engine.render.ViewportRenderer
import com.logosforgestudios.romodel.engine.render.ViewportTouchController
import com.logosforgestudios.romodel.engine.render.elementPivot
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.hypot

/** Vertex editing driven by real touch events through the viewport's gesture handling. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VertexTouchTest {

    private lateinit var vm: StudioViewModel
    private lateinit var renderer: ViewportRenderer
    private lateinit var touch: ViewportTouchController
    private val state get() = vm.uiState.value
    private val node get() = state.scene.findNode(state.selectedNodeId!!)!!
    private val mesh get() = node.mesh!!
    private var time = 1000L
    private val strokes = mutableListOf<com.logosforgestudios.romodel.engine.mesh.KnifeStroke>()
    private var pathVisible = false

    @Before
    fun setUp() {
        vm = newViewModel()
        vm.addPrimitive("cube")
        vm.setGizmoTool(GizmoTool.MOVE)
        renderer = ViewportRenderer()
        renderer.updateViewportSize(WIDTH, HEIGHT)
        renderer.touchRadiusPx = 72f // 24 dp on a 3x phone
        renderer.camera.target = node.transform.position
        touch = ViewportTouchController(
            renderer = renderer,
            touchSlop = 24f,
            getSelectedNodeId = { state.selectedNodeId },
            getInteractionMode = { state.interactionMode },
            getGizmoTool = { state.gizmoTool },
            getGizmoSensitivity = { 1f },
            getOrbitSensitivity = { 1f },
            onSelectNode = { vm.selectNode(it); sync() },
            onTapElement = { vm.tapElement(it); sync() },
            onGizmoDrag = { axis, delta, _ -> vm.applyGizmoDelta(axis, delta); sync() },
            onGizmoDragEnd = { vm.commitGizmoDrag(); sync() },
            onSculptStroke = { _, _ -> },
            onSculptStrokeEnd = {},
            isKnifeActive = { state.knifeActive },
            onKnifeLine = { pathVisible = it != null },
            onKnife = { strokes.add(it) }
        )
        sync()
    }

    /** What the composable does after every state change. */
    private fun sync() {
        renderer.updateScene(state.scene)
        renderer.selectedNodeId = state.selectedNodeId
        renderer.interactionMode = state.interactionMode
        renderer.gizmoTool = state.gizmoTool
        renderer.gizmoPivot = elementPivot(state.scene, state.selectedNodeId, state.activeElements)
    }

    private fun mode(mode: InteractionMode) {
        vm.setInteractionMode(mode)
        sync()
    }

    private fun screen(world: Vec3): Pair<Float, Float> {
        val camera = renderer.camera
        val clip = camera.getProjectionMatrix(WIDTH.toFloat() / HEIGHT) * camera.getViewMatrix() *
            Vec4(world.x, world.y, world.z, 1f)
        return (clip.x / clip.w + 1f) * 0.5f * WIDTH to (1f - clip.y / clip.w) * 0.5f * HEIGHT
    }

    private fun world(local: Vec3) = state.scene.getWorldMatrix(node.id).transformPoint(local)

    private fun send(action: Int, x: Float, y: Float, down: Long) {
        time += 10
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        touch.onTouchEvent(event)
        event.recycle()
    }

    private fun tap(point: Pair<Float, Float>) {
        time += 500
        val down = time
        send(MotionEvent.ACTION_DOWN, point.first, point.second, down)
        send(MotionEvent.ACTION_UP, point.first, point.second, down)
    }

    private fun drag(from: Pair<Float, Float>, dx: Float, dy: Float) {
        time += 500
        val down = time
        send(MotionEvent.ACTION_DOWN, from.first, from.second, down)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, from.first + dx * i / 10, from.second + dy * i / 10, down)
        send(MotionEvent.ACTION_UP, from.first + dx, from.second + dy, down)
    }

    private fun corner() = mesh.computeAABB().max
    private fun lowerCorner() = mesh.computeAABB().let { Vec3(it.max.x, it.min.y, it.max.z) }
    private fun selectedPosition() = ElementEditing.position(mesh.vertices, state.activeElements.single().corners[0])

    @Test
    fun tapSelectsOneVertexThenDeselectsItThenPicksAnother() {
        mode(InteractionMode.EDIT_VERTEX)
        val transform = node.transform
        tap(screen(world(corner())))
        assertEquals(corner(), selectedPosition())

        // The gizmo now sits on this vertex; a tap there must still reach the vertex.
        tap(screen(world(corner())))
        assertTrue(state.activeElements.isEmpty())

        tap(screen(world(lowerCorner())))
        assertEquals(lowerCorner(), selectedPosition())
        assertEquals(transform, node.transform)
    }

    @Test
    fun aTapNearAVertexIsEnough() {
        mode(InteractionMode.EDIT_VERTEX)
        val (x, y) = screen(world(corner()))
        tap(x + 45f to y - 30f)
        assertEquals(corner(), selectedPosition())
    }

    @Test
    fun draggingTheCameraSelectsNothing() {
        mode(InteractionMode.EDIT_VERTEX)
        val yaw = renderer.camera.getEyePosition()
        drag(screen(world(corner())), 200f, 0f)
        assertTrue(state.activeElements.isEmpty())
        assertTrue((renderer.camera.getEyePosition() - yaw).length() > 0.1f)
    }

    @Test
    fun dragsEachAxisOfAPickedVertexWithUndoAndRedo() {
        mode(InteractionMode.EDIT_VERTEX)
        tap(screen(world(corner())))
        val transform = node.transform
        for (axis in 0..2) {
            val before = mesh
            val start = selectedPosition()
            val pivot = world(start)
            val direction = listOf(Vec3.UNIT_X, Vec3.UNIT_Y, Vec3.UNIT_Z)[axis]
            val scale = renderer.computeGizmoWorldScale(pivot)
            val origin = screen(pivot)
            val tip = screen(pivot + direction * scale)
            val length = hypot(tip.first - origin.first, tip.second - origin.second)
            drag(tip, (tip.first - origin.first) / length * 150f, (tip.second - origin.second) / length * 150f)

            val moved = selectedPosition() - start
            val parts = floatArrayOf(moved.x, moved.y, moved.z)
            for (i in 0..2) {
                if (i == axis) assertTrue("axis $axis did not move", parts[i] > 0.01f)
                else assertTrue("axis $axis moved $i", abs(parts[i]) < 1e-4f)
            }
            assertEquals(transform, node.transform)
            assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)

            val after = mesh
            vm.undo()
            sync()
            assertEquals(before, mesh)
            vm.redo()
            sync()
            assertEquals(after, mesh)
            if (state.activeElements.isEmpty()) tap(screen(world(start + moved)))
        }
    }

    @Test
    fun editModeWithoutAPickNeverMovesTheObject() {
        mode(InteractionMode.EDIT_VERTEX)
        val transform = node.transform
        val before = mesh
        assertTrue(renderer.gizmoHidden)
        val centre = screen(world(Vec3.ZERO) + Vec3.UNIT_X * 0.5f)
        assertEquals(-1, renderer.pickGizmoAxisAt(centre.first, centre.second))
        drag(centre, 150f, 0f)
        vm.applyGizmoDelta(0, 0.3f)
        assertEquals(transform, node.transform)
        assertEquals(before, mesh)
    }

    @Test
    fun switchingModesKeepsThemApart() {
        mode(InteractionMode.EDIT_VERTEX)
        tap(screen(world(corner())))
        mode(InteractionMode.EDIT_EDGE)
        assertTrue(state.activeElements.isEmpty())
        val box = mesh.computeAABB()
        tap(screen(world(Vec3(box.max.x, box.center.y, box.max.z))))
        assertEquals(2, state.activeElements.single().corners.size)
        mode(InteractionMode.EDIT_FACE)
        tap(screen(world(Vec3(0.1f, box.max.y, 0.1f))))
        assertEquals(4, state.activeElements.single().corners.size)

        mode(InteractionMode.OBJECT)
        assertTrue(state.activeElements.isEmpty())
        val before = mesh
        vm.applyGizmoDelta(0, 0.3f) // object mode still moves the object
        assertTrue(node.transform.position.x > 0.2f)
        assertEquals(before, mesh)
    }

    @Test fun bentTouchIsOneStrokeAndCancellationDoesNotCommit() {
        mode(InteractionMode.EDIT_EDGE)
        vm.toggleKnife()
        for (finish in listOf(MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP)) {
            val down = time
            send(MotionEvent.ACTION_DOWN, 100f, 1100f, down)
            send(MotionEvent.ACTION_MOVE, 320f, 950f, down)
            send(MotionEvent.ACTION_MOVE, 540f, 800f, down)
            send(MotionEvent.ACTION_MOVE, 760f, 950f, down)
            assertTrue(pathVisible)
            send(finish, 980f, 1100f, down)
            assertTrue(!pathVisible)
            if (finish == MotionEvent.ACTION_CANCEL) assertTrue(strokes.isEmpty())
        }
        assertEquals(1, strokes.single().bends.size)
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 2000
    }
}
