package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import com.logosforgestudios.romodel.engine.io.ModelExchange
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ToolsViewModelTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var vm: StudioViewModel
    private val state get() = vm.uiState.value
    private val selected get() = state.scene.findNode(state.selectedNodeId!!)!!

    private val shapes = listOf(
        "cube", "uvsphere", "icosphere", "cylinder", "cone", "torus", "plane", "capsule", "pyramid",
        "wedge", "cornerwedge", "arch", "stairs", "pipe", "gear", "hollowbox", "terrain"
    )
    private val meshOps = listOf(
        "extrude", "inset", "subdivide", "bevel", "smooth", "flipnormals", "mirrorx", "arrayx",
        "uvbox", "uvspherical"
    )

    @Before
    fun setUp() {
        vm = newViewModel()
    }

    private fun checkMesh(at: String, mesh: MeshData) {
        assertTrue("$at: empty", mesh.triangleCount > 0)
        assertEquals("$at: normals", mesh.vertices.size, mesh.normals.size)
        assertEquals("$at: uvs", mesh.vertexCount * 2, mesh.uvs.size)
        assertTrue("$at: index range", mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue("$at: finite", mesh.vertices.all { it.isFinite() } && mesh.normals.all { it.isFinite() })
    }

    @Test
    fun everyShapeCanBeAdded() {
        for (shape in shapes) {
            val before = state.scene.nodes.size
            vm.addPrimitive(shape)
            assertEquals(shape, before + 1, state.scene.nodes.size)
            checkMesh(shape, selected.mesh!!)
        }
    }

    @Test
    fun everyMeshToolChangesGeometryAndUndoes() {
        for (shape in shapes) {
            vm.addPrimitive(shape)
            for (op in meshOps) {
                val before = selected.mesh!!
                vm.runMeshOp(op)
                val after = selected.mesh!!
                checkMesh("$shape/$op", after)
                if (!op.startsWith("uv")) assertNotEquals("$shape/$op did nothing", before, after)
                vm.undo()
                assertEquals("$shape/$op undo", before, selected.mesh)
            }
        }
    }

    @Test
    fun autoBindWeightsAreStoredAndCanBeUndone() {
        vm.addPrimitive("cube")
        val meshId = state.selectedNodeId!!
        vm.addPrimitive("r6rig")

        // Select the standalone cube explicitly; selecting the R6 root targets
        // only meshes inside that rig hierarchy.
        vm.selectNode(meshId)
        vm.autoBindSelectedRig()

        val boundMesh = state.scene.findNode(meshId)!!.mesh!!
        assertTrue("auto-bind should persist vertex weights", boundMesh.weights.isNotEmpty())
        assertTrue(boundMesh.weights.values.any { !it.isNullOrEmpty() })

        vm.undo()
        assertTrue(
            "undo should restore the unbound mesh",
            state.scene.findNode(meshId)!!.mesh!!.weights.isEmpty()
        )
    }

    @Test
    fun duplicateAndDeleteCanBeUndone() {
        vm.addPrimitive("cube")
        val count = state.scene.nodes.size
        vm.duplicateSelected()
        assertEquals(count + 1, state.scene.nodes.size)
        vm.deleteSelected()
        assertEquals(count, state.scene.nodes.size)
        vm.undo()
        assertEquals(count + 1, state.scene.nodes.size)
    }

    @Test
    fun sculptStrokeMovesVerticesAndUndoes() {
        vm.addPrimitive("uvsphere")
        val node = selected
        val before = node.mesh!!
        val p = state.scene.getWorldMatrix(node.id)
            .transformPoint(Vec3(before.vertices[0], before.vertices[1], before.vertices[2]))
        vm.applySculptAt(Vec3(10000f, 10000f, 10000f))
        assertEquals(before, selected.mesh)
        vm.applySculptAt(p)
        vm.commitSculptStroke()
        assertNotEquals(before, selected.mesh)
        vm.undo()
        assertEquals(before, selected.mesh)
    }

    @Test
    fun lockedObjectsAreNotEdited() {
        vm.addPrimitive("cube")
        vm.toggleLock(selected.id)
        val before = selected
        vm.runMeshOp("subdivide")
        vm.updateTransform(pos = Vec3(1f, 2f, 3f))
        vm.deleteSelected()
        assertEquals(before, state.scene.findNode(before.id))
    }

    @Test
    fun undoHistoryLimitFromSettingsIsApplied() {
        vm.applySettings(StudioSettings(undoHistoryLimit = 10))
        repeat(15) { vm.addPrimitive("cube") }
        var undone = 0
        while (state.canUndo) {
            vm.undo()
            undone++
        }
        assertEquals(10, undone)
    }

    @Test
    fun exportsProduceFilesAndReimport() {
        for (shape in shapes) vm.addPrimitive(shape)
        val scene = state.scene
        val obj = ModelExchange.exportObj(scene, File(folder.root, "a.obj"))
        val stl = ModelExchange.exportStl(scene, File(folder.root, "a.stl"))
        val glb = ModelExchange.exportGlb(scene, File(folder.root, "a.glb"))
        val rbxmx = ModelExchange.exportRbxmx(scene, File(folder.root, "a.rbxmx"))
        for (file in listOf(obj, stl, glb, rbxmx)) assertTrue(file.name, file.length() > 100)
        assertEquals("glTF", glb.readBytes().copyOf(4).toString(Charsets.US_ASCII))
        checkMesh("obj import", obj.inputStream().use { ModelExchange.importObj(it, "a") })
        checkMesh("stl import", ModelExchange.importStl(stl.readBytes()))
    }

    @Test
    fun selectingNothingIsSafe() {
        vm.selectNode(null)
        assertNull(state.selectedNodeId)
        val scene = state.scene
        for (op in meshOps) vm.runMeshOp(op)
        vm.deleteSelected()
        vm.duplicateSelected()
        vm.insertKeyframe()
        vm.deleteKeyframe()
        assertNotNull(state.statusMessage)
        assertEquals(scene.nodes, state.scene.nodes)
    }

    @Test
    fun failedViewportCaptureShowsMessage() {
        vm.renderViewportPng { callback -> callback(null) }
        assertTrue(state.statusMessage.orEmpty().contains("تعذر"))
    }
}
