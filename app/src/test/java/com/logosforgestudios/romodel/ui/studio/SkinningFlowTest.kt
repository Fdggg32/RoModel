package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.logosforgestudios.romodel.engine.io.ModelExchange
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.math.Vec4
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.render.ViewportRenderer
import com.logosforgestudios.romodel.engine.render.ViewportTouchController
import com.logosforgestudios.romodel.engine.rig.RiggingEngine
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

/** Auto-bind, pose, export, save and duplicate through the same calls the screen makes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SkinningFlowTest {

    private lateinit var vm: StudioViewModel
    private lateinit var cubeId: String
    private lateinit var boneId: String
    private val scene get() = vm.uiState.value.scene

    @Before
    fun setUp() {
        vm = newViewModel()
        vm.addPrimitive("cube")
        cubeId = vm.uiState.value.selectedNodeId!!
        vm.addPrimitive("bone")
        boneId = vm.uiState.value.selectedNodeId!!
    }

    private fun bind() {
        vm.selectNode(cubeId)
        vm.autoBindSelectedRig()
    }

    private fun vertices(scene: StudioScene, id: String = cubeId) = scene.findNode(id)!!.mesh!!.vertices

    private fun rotateBone() {
        vm.setInteractionMode(InteractionMode.POSE)
        vm.selectNode(boneId)
        vm.setGizmoTool(GizmoTool.ROTATE)
        repeat(3) { vm.applyGizmoDelta(2, 10f) }
        vm.commitGizmoDrag()
    }

    @Test
    fun rotatingABoneDeformsTheCubeAndUndoRestoresIt() {
        bind()
        val original = vertices(scene).copyOf()
        assertSame(scene, RiggingEngine.pose(scene))

        rotateBone()
        val posed = RiggingEngine.pose(scene)
        assertFalse(vertices(posed).contentEquals(original))
        assertTrue("the stored mesh must not change", vertices(scene).contentEquals(original))

        vm.undo()
        assertSame(scene, RiggingEngine.pose(scene))
    }

    private class Glb(val json: JSONObject, val bin: ByteBuffer) {
        fun bytes(accessor: Int): ByteBuffer {
            val view = json.getJSONArray("bufferViews")
                .getJSONObject(json.getJSONArray("accessors").getJSONObject(accessor).getInt("bufferView"))
            val slice = bin.duplicate()
            slice.position(view.getInt("byteOffset"))
            slice.limit(view.getInt("byteOffset") + view.getInt("byteLength"))
            return slice.slice().order(ByteOrder.LITTLE_ENDIAN)
        }

        fun node(name: String): JSONObject {
            val nodes = json.getJSONArray("nodes")
            return (0 until nodes.length()).map { nodes.getJSONObject(it) }.first { it.getString("name") == name }
        }
    }

    private fun export(): Glb {
        val data = ModelExchange.exportGlbToBytes(scene, useNodeIdsAsNames = true)
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val jsonLength = buffer.getInt(12)
        val json = JSONObject(String(data, 20, jsonLength, Charsets.UTF_8))
        val binStart = 20 + jsonLength + 8
        return Glb(json, ByteBuffer.wrap(data, binStart, data.size - binStart).slice())
    }

    @Test
    fun theExportedGlbCarriesASkin() {
        assertFalse(export().json.has("skins"))
        bind()
        val glb = export()
        val vertexCount = scene.findNode(cubeId)!!.mesh!!.vertexCount

        val skin = glb.json.getJSONArray("skins").getJSONObject(0)
        assertEquals(2, skin.getJSONArray("joints").length())
        assertEquals(2 * 64, glb.bytes(skin.getInt("inverseBindMatrices")).remaining())
        assertEquals(0, glb.node(cubeId).getInt("skin"))

        val attributes = glb.json.getJSONArray("meshes").getJSONObject(glb.node(cubeId).getInt("mesh"))
            .getJSONArray("primitives").getJSONObject(0).getJSONObject("attributes")
        val joints = glb.bytes(attributes.getInt("JOINTS_0"))
        val weights = glb.bytes(attributes.getInt("WEIGHTS_0"))
        assertEquals(vertexCount * 8, joints.remaining())
        assertEquals(vertexCount * 16, weights.remaining())
        assertEquals(1, joints.getShort(0).toInt())
        assertEquals(1f, weights.getFloat(0), 1e-6f)
    }

    @Test
    fun aHiddenBoneIsStillExportedAsAJoint() {
        bind()
        vm.toggleVisibility(boneId)
        val glb = export()
        assertEquals(2, glb.json.getJSONArray("skins").getJSONObject(0).getJSONArray("joints").length())
        assertFalse(glb.node(boneId).has("mesh"))
    }

    @Test
    fun aDuplicatedMeshAndBoneFollowEachOther() {
        vm.reparentNode(boneId, cubeId)
        bind()
        vm.selectNode(cubeId)
        vm.duplicateSelected()
        val copyId = vm.uiState.value.selectedNodeId!!
        assertNotEquals(cubeId, copyId)
        val copiedBone = scene.nodes.single { it.type == NodeType.BONE && it.parentId == copyId }
        val used = scene.findNode(copyId)!!.mesh!!.weights.values.flatten().map { it.boneId }.toSet()
        assertEquals(setOf(copiedBone.id), used)
    }

    @Test
    fun theRestPoseSurvivesSaveAndOpen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val project = ProjectStorage.createProjectFromTemplate(app, "Rig", "Blank", UnitSystem.METERS)
        val bone = SceneNode(
            id = "b", name = "b", type = NodeType.BONE,
            bone = BoneData(restPosition = Vec3(1f, 2f, 3f), restScale = Vec3(2f, 2f, 2f))
        )
        ProjectStorage.saveProject(app, project.copy(nodes = project.nodes + bone))
        val loaded = ProjectStorage.loadProject(app, project.metadata.id)!!
        assertEquals(bone.bone, loaded.findNode("b")!!.bone)
    }

    // ---- touch -------------------------------------------------------------

    private fun renderer() = ViewportRenderer().apply {
        updateViewportSize(WIDTH, HEIGHT)
        touchRadiusPx = 72f
    }

    private fun screen(renderer: ViewportRenderer, world: Vec3): Pair<Float, Float> {
        val camera = renderer.camera
        val clip = camera.getProjectionMatrix(WIDTH.toFloat() / HEIGHT) * camera.getViewMatrix() *
            Vec4(world.x, world.y, world.z, 1f)
        return (clip.x / clip.w + 1f) * 0.5f * WIDTH to (1f - clip.y / clip.w) * 0.5f * HEIGHT
    }

    @Test
    fun poseModeTapReachesABoneInsideTheMesh() {
        val cube = SceneNode(id = "c", name = "c", type = NodeType.MESH, mesh = PrimitiveGenerator.createCube(2f))
        val bone = SceneNode(
            id = "b", name = "b", type = NodeType.BONE,
            transform = Transform(position = Vec3(0f, -0.25f, 0f)),
            bone = BoneData(length = 0.5f)
        )
        val renderer = renderer()
        renderer.updateScene(StudioScene(nodes = listOf(cube, bone)))
        renderer.camera.target = Vec3.ZERO
        val (x, y) = screen(renderer, Vec3.ZERO)

        renderer.interactionMode = InteractionMode.OBJECT
        assertEquals("c", renderer.pickNodeAt(x, y))
        renderer.interactionMode = InteractionMode.POSE
        assertEquals("b", renderer.pickNodeAt(x, y))
    }

    @Test
    fun draggingTheGizmoOfABoneDeformsTheMesh() {
        bind()
        vm.setInteractionMode(InteractionMode.POSE)
        vm.selectNode(boneId)
        vm.setGizmoTool(GizmoTool.MOVE)
        val renderer = renderer()
        fun sync() {
            renderer.updateScene(RiggingEngine.pose(scene))
            renderer.selectedNodeId = vm.uiState.value.selectedNodeId
            renderer.interactionMode = vm.uiState.value.interactionMode
            renderer.gizmoTool = vm.uiState.value.gizmoTool
        }
        sync()
        val origin = scene.getWorldMatrix(boneId).transformPoint(Vec3.ZERO)
        renderer.camera.target = origin
        val touch = ViewportTouchController(
            renderer = renderer,
            touchSlop = 24f,
            getSelectedNodeId = { vm.uiState.value.selectedNodeId },
            getInteractionMode = { vm.uiState.value.interactionMode },
            getGizmoTool = { vm.uiState.value.gizmoTool },
            getGizmoSensitivity = { 1f },
            getOrbitSensitivity = { 1f },
            onSelectNode = { vm.selectNode(it); sync() },
            onTapElement = {},
            onGizmoDrag = { axis, delta, _ -> vm.applyGizmoDelta(axis, delta); sync() },
            onGizmoDragEnd = { vm.commitGizmoDrag(); sync() },
            onSculptStroke = { _, _ -> },
            onSculptStrokeEnd = {},
            isKnifeActive = { false },
            onKnifeLine = {},
            onKnife = {}
        )
        val from = screen(renderer, origin)
        val tip = screen(renderer, origin + Vec3.UNIT_X * renderer.computeGizmoWorldScale(origin))
        val length = hypot(tip.first - from.first, tip.second - from.second)
        val dx = (tip.first - from.first) / length * 150f
        val dy = (tip.second - from.second) / length * 150f
        var time = 1000L
        fun send(action: Int, x: Float, y: Float) {
            time += 10
            val event = MotionEvent.obtain(1000L, time, action, x, y, 0)
            touch.onTouchEvent(event)
            event.recycle()
        }
        val before = RiggingEngine.pose(scene)
        send(MotionEvent.ACTION_DOWN, tip.first, tip.second)
        for (i in 1..10) send(MotionEvent.ACTION_MOVE, tip.first + dx * i / 10, tip.second + dy * i / 10)
        send(MotionEvent.ACTION_UP, tip.first + dx, tip.second + dy)

        val after = RiggingEngine.pose(scene)
        assertTrue(vertices(after)[0] > vertices(before)[0] + 0.01f)
        assertEquals(boneId, vm.uiState.value.selectedNodeId)
    }

    private companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1920
    }
}
