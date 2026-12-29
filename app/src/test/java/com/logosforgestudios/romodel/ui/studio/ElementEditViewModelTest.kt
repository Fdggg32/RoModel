package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.math.Vec4
import com.logosforgestudios.romodel.engine.mesh.BooleanOp
import com.logosforgestudios.romodel.engine.mesh.ElementEditing
import com.logosforgestudios.romodel.engine.mesh.ElementKind
import com.logosforgestudios.romodel.engine.mesh.HalfEdgeMesh
import com.logosforgestudios.romodel.engine.mesh.MeshElement
import com.logosforgestudios.romodel.engine.render.ViewportRenderer
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ElementEditViewModelTest {

    private lateinit var vm: StudioViewModel
    private val state get() = vm.uiState.value
    private val node get() = state.scene.findNode(state.selectedNodeId!!)!!
    private val mesh get() = node.mesh!!

    @Before
    fun setUp() {
        vm = newViewModel()
        vm.addPrimitive("cube")
        vm.setGizmoTool(GizmoTool.MOVE)
    }

    /** The element a tap on the given vertex (or face) of the current cube would return. */
    private fun pickAt(kind: ElementKind, target: Vec3): MeshElement {
        val renderer = ViewportRenderer()
        renderer.updateScene(state.scene)
        renderer.updateViewportSize(1200, 800)
        renderer.camera.target = node.transform.position
        val camera = renderer.camera
        val vp = camera.getProjectionMatrix(1.5f) * camera.getViewMatrix()
        val world = state.scene.getWorldMatrix(node.id).transformPoint(target)
        val clip = vp * Vec4(world.x, world.y, world.z, 1f)
        val x = (clip.x / clip.w + 1f) * 600f
        val y = (1f - clip.y / clip.w) * 400f
        val element = renderer.pickElement(node.id, kind, x, y)
        assertNotNull("nothing picked at $x, $y", element)
        return element!!
    }

    /** The cube corner nearest to the default camera. */
    private fun nearCorner(): Vec3 {
        val box = mesh.computeAABB()
        return box.max
    }

    @Test
    fun movingAPickedVertexEditsGeometryNotTheObject() {
        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        val corner = nearCorner()
        vm.tapElement(pickAt(ElementKind.VERTEX, corner))
        assertEquals(1, state.activeElements.size)

        val before = mesh
        val transform = node.transform
        vm.applyGizmoDelta(0, 0.3f)
        vm.applyGizmoDelta(0, 0.1f)
        vm.commitGizmoDrag()

        assertEquals(transform, node.transform)
        assertNotEquals(before, mesh)
        val moved = state.activeElements.single().corners[0]
        assertEquals(corner.x + 0.4f, ElementEditing.position(mesh.vertices, moved).x, 1e-4f)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)

        val after = mesh
        vm.undo() // one drag is one step
        assertEquals(before, mesh)
        vm.redo()
        assertEquals(after, mesh)
    }

    @Test
    fun rotateAndScaleActOnThePickedFace() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        val box = mesh.computeAABB()
        vm.tapElement(pickAt(ElementKind.FACE, Vec3(0.1f, box.max.y, 0.2f)))
        assertEquals(4, state.activeElements.single().corners.size)
        for (tool in listOf(GizmoTool.SCALE, GizmoTool.ROTATE)) {
            vm.setGizmoTool(tool)
            val before = mesh
            vm.applyGizmoDelta(if (tool == GizmoTool.SCALE) 0 else 1, if (tool == GizmoTool.SCALE) -0.4f else 10f)
            vm.commitGizmoDrag()
            assertNotEquals(tool.name, before, mesh)
            assertTrue(tool.name, HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        }
    }

    @Test
    fun tappingAgainDeselectsAndOtherModesIgnoreTheSelection() {
        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        val element = pickAt(ElementKind.VERTEX, nearCorner())
        vm.tapElement(element)
        vm.setInteractionMode(InteractionMode.OBJECT)
        assertTrue(state.activeElements.isEmpty())
        val before = mesh
        vm.applyGizmoDelta(0, 0.2f) // object mode moves the object
        assertEquals(before, mesh)

        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        vm.tapElement(element)
        vm.tapElement(element)
        assertEquals(1, state.activeElements.size)
    }

    @Test
    fun selectionDoesNotSurviveATopologyChange() {
        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        vm.tapElement(pickAt(ElementKind.VERTEX, nearCorner()))
        vm.runMeshOp("subdivide")
        assertTrue(state.activeElements.isEmpty())
    }

    @Test
    fun mergeAndDissolveChangeTheCubeAndUndo() {
        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        val box = mesh.computeAABB()
        val corners = listOf(box.max, Vec3(box.max.x, box.min.y, box.max.z))
        for (merge in listOf(true, false)) {
            val before = mesh
            vm.tapElement(pickAt(ElementKind.VERTEX, corners[0]))
            if (merge) {
                vm.tapElement(pickAt(ElementKind.VERTEX, corners[1]))
                vm.mergeSelected()
            } else {
                vm.dissolveSelected()
            }
            assertEquals(7, HalfEdgeMesh.fromMeshData(mesh).vertexCount)
            assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
            assertTrue(state.activeElements.isEmpty())
            vm.undo()
            assertEquals(before, mesh)
        }
    }

    @Test
    fun mergeWithOneVertexChangesNothing() {
        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        vm.tapElement(pickAt(ElementKind.VERTEX, nearCorner()))
        val before = mesh
        vm.mergeSelected()
        assertEquals(before, mesh)
        assertEquals(1, state.activeElements.size)
    }

    @Test
    fun loopCutSelectsTheNewLoopWhichCanBeMovedAndUndone() {
        vm.setInteractionMode(InteractionMode.EDIT_EDGE)
        val box = mesh.computeAABB()
        val before = mesh
        vm.tapElement(pickAt(ElementKind.EDGE, Vec3(box.max.x, box.center.y, box.max.z)))
        vm.loopCutSelected()
        assertEquals(12, HalfEdgeMesh.fromMeshData(mesh).vertexCount)
        assertEquals(4, state.activeElements.size)

        val cut = mesh
        vm.applyGizmoDelta(1, 0.2f)
        vm.commitGizmoDrag()
        val moved = state.activeElements.first().corners[0]
        assertEquals(box.center.y + 0.2f, ElementEditing.position(mesh.vertices, moved).y, 1e-4f)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)

        vm.undo()
        assertEquals(cut, mesh)
        vm.undo()
        assertEquals(before, mesh)
    }

    @Test
    fun knifeCutsTheCubeAlongAScreenLine() {
        val renderer = ViewportRenderer()
        renderer.updateScene(state.scene)
        renderer.updateViewportSize(1200, 800)
        renderer.camera.target = node.transform.position
        val stroke = renderer.knifeStroke(0f, 400f, 1200f, 410f)!!
        val before = mesh

        vm.setInteractionMode(InteractionMode.EDIT_VERTEX)
        vm.knifeCut(stroke) // the tool is off
        assertEquals(before, mesh)

        vm.toggleKnife()
        vm.knifeCut(stroke)
        assertTrue(mesh.triangleCount > before.triangleCount)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        assertEquals(InteractionMode.EDIT_EDGE, state.interactionMode)
        assertTrue(state.activeElements.isNotEmpty())

        vm.undo()
        assertEquals(before, mesh)
        vm.setInteractionMode(InteractionMode.OBJECT)
        assertTrue(!state.knifeActive)
    }

    @Test
    fun bridgeJoinsTwoPickedFacesAndUndoes() {
        vm.addPrimitive("sphere")
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        val before = mesh
        fun faceTowards(sign: Float): MeshElement {
            val best = (0 until before.triangleCount).maxByOrNull { t ->
                (0 until 3).sumOf { (before.vertices[before.indices[t * 3 + it] * 3] * sign).toDouble() }
            }!!
            val corners = (0 until 3).map { before.indices[best * 3 + it] }
            return MeshElement(ElementKind.FACE, corners, corners.toSet())
        }
        vm.tapElement(faceTowards(1f))
        vm.tapElement(faceTowards(-1f))
        vm.bridgeSelected()
        assertNotEquals(before, mesh)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        assertTrue(state.activeElements.isEmpty())
        vm.undo()
        assertEquals(before, mesh)
    }

    @Test
    fun bevelUsesTheChosenSegmentsAndUndoes() {
        vm.setInteractionMode(InteractionMode.EDIT_EDGE)
        val before = mesh
        assertEquals(2, state.bevelSegments)
        vm.bevelSelectedEdges()
        val two = mesh.triangleCount
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        vm.undo()
        assertEquals(before, mesh)
        vm.cycleBevelSegments()
        vm.bevelSelectedEdges()
        assertTrue(mesh.triangleCount > two)
    }

    @Test
    fun subdivisionSurfaceSmoothsTheCubeAndUndoes() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        val before = mesh
        vm.subdivideSurface()
        assertEquals(48, mesh.triangleCount)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        vm.undo()
        assertEquals(before, mesh)
    }

    @Test
    fun booleanCombinesTwoObjectsAndUndoes() {
        val first = node.id
        val before = mesh
        vm.addPrimitive("sphere")
        val second = state.selectedNodeId!!
        // Both are added at the same spot, where the sphere only touches the cube.
        vm.applyGizmoDelta(0, 0.4f)
        vm.commitGizmoDrag()
        vm.booleanSelected(BooleanOp.UNION) // only one object is selected
        assertEquals(before, state.scene.findNode(first)!!.mesh)

        vm.selectNode(first)
        vm.toggleMultiSelect()
        vm.selectNode(second)
        vm.booleanSelected(BooleanOp.DIFFERENCE)
        assertEquals(first, state.selectedNodeId)
        assertNotEquals(before, mesh)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        assertTrue(!state.scene.findNode(second)!!.visible)

        vm.undo()
        assertEquals(before, state.scene.findNode(first)!!.mesh)
        assertTrue(state.scene.findNode(second)!!.visible)
    }

    @Test
    fun remeshUsesTheChosenResolutionAndUndoes() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        val before = mesh
        vm.remeshSelected()
        val fine = mesh.triangleCount
        assertTrue(fine > before.triangleCount)
        assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
        vm.undo()
        assertEquals(before, mesh)
        vm.syncMeshCost = Int.MAX_VALUE
        vm.cycleRemeshResolution()
        assertEquals(48, state.remeshResolution)
        vm.remeshSelected()
        assertTrue(mesh.triangleCount > fine)
    }

    @Test
    fun heavyWorkRunsInTheBackground() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        vm.syncMeshCost = 0
        val before = mesh
        vm.subdivideSurface()
        assertEquals(before, mesh) // not applied on the calling thread
        vm.subdivideSurface() // ignored while busy
        await("subdivision") { !vm.meshBusy && mesh.triangleCount == 48 }
        vm.undo()
        assertEquals(before, mesh)

        vm.loopCutSelected() // nothing picked: reports and stays idle
        assertTrue(!vm.meshBusy)
    }

    @Test
    fun aBackgroundResultIsDroppedWhenTheObjectChanged() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        vm.syncMeshCost = 0
        val before = mesh
        vm.subdivideSurface()
        vm.runMeshOp("flipnormals")
        val edited = mesh
        await("background work") { !vm.meshBusy }
        assertNotEquals(before, edited)
        assertEquals(edited, mesh)
    }

    @Test fun previewCancelAndConfirmUseOneUndoStep() {
        val before = mesh
        vm.subdivideSurface(2, preview = true)
        assertEquals(before, mesh)
        assertEquals(192, vm.meshPreview.value!!.triangles)
        vm.cancelMeshPreview()
        assertEquals(before, mesh)
        vm.subdivideSurface(2, preview = true)
        vm.confirmMeshPreview()
        assertEquals(192, mesh.triangleCount)
        vm.undo()
        assertEquals(before, mesh)
        vm.redo()
        assertEquals(192, mesh.triangleCount)
    }

    @Test fun stalePreviewCannotOverwriteNewGeometry() {
        vm.subdivideSurface(preview = true)
        vm.runMeshOp("flipnormals")
        val current = mesh
        vm.confirmMeshPreview()
        assertEquals(current, mesh)
        assertTrue(vm.meshPreview.value == null)
    }

    @Test fun selectedFaceOnlyGetsQuickOperations() {
        vm.setInteractionMode(InteractionMode.EDIT_FACE)
        for (op in listOf("extrude", "inset")) {
            val before = mesh
            vm.tapElement(null)
            vm.runMeshOp(op)
            assertEquals(before, mesh)
            val top = mesh.computeAABB().max.y
            vm.tapElement(pickAt(ElementKind.FACE, Vec3(0.1f, top, 0.2f)))
            vm.runMeshOp(op)
            assertEquals(if (op == "extrude") 20 else 24, mesh.triangleCount)
            assertTrue(HalfEdgeMesh.fromMeshData(mesh).isClosedManifold)
            vm.undo()
            assertEquals(before, mesh)
        }
    }

    @Test fun booleanPreviewNeverHidesTheCutterUntilConfirmed() {
        val first = node.id
        vm.addPrimitive("cube")
        val cutter = node.id
        vm.applyGizmoDelta(0, 0.4f)
        vm.commitGizmoDrag()
        vm.selectNode(first)
        vm.toggleMultiSelect()
        vm.selectNode(cutter)
        vm.booleanSelected(BooleanOp.DIFFERENCE, preview = true)
        assertTrue(state.scene.findNode(cutter)!!.visible)
        assertTrue(!vm.meshPreview.value!!.scene.findNode(cutter)!!.visible)
        vm.confirmMeshPreview()
        assertTrue(!state.scene.findNode(cutter)!!.visible)
        vm.undo()
        assertTrue(state.scene.findNode(cutter)!!.visible)
    }

    @Test fun distantSubtractionDoesNotConsumeOrHideTheCutter() {
        val first = node.id
        val before = mesh
        vm.addPrimitive("cube")
        val second = node.id
        vm.updateTransform(pos = Vec3(100f, 0f, 0f), pushUndo = true)
        vm.selectNode(first)
        vm.toggleMultiSelect()
        vm.selectNode(second)
        vm.booleanSelected(BooleanOp.DIFFERENCE, preview = true)
        assertTrue(vm.meshPreview.value == null)
        assertEquals(before, state.scene.findNode(first)!!.mesh)
        assertTrue(state.scene.findNode(second)!!.visible)
    }
}
