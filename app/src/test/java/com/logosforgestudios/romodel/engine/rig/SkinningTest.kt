package com.logosforgestudios.romodel.engine.rig

import com.logosforgestudios.romodel.engine.math.AABB
import com.logosforgestudios.romodel.engine.math.Mat4
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bones deforming meshes: the math behind what the viewport draws and the GLB export writes. */
class SkinningTest {

    // Three points up a strip: by the lower bone, between, and by the tip of the upper bone.
    private val strip = MeshData(
        vertices = floatArrayOf(0.1f, 0f, 0f, 0.1f, 1f, 0f, 0.1f, 2f, 0f),
        normals = FloatArray(9),
        uvs = FloatArray(6),
        indices = intArrayOf(0, 1, 2)
    )

    private fun bone(id: String, position: Vec3, parent: String? = null) = SceneNode(
        id = id,
        name = id,
        type = NodeType.BONE,
        parentId = parent,
        transform = Transform(position = position),
        // A rest pose left over from creation, as when the bone is moved into place afterwards.
        bone = BoneData(length = 1f, tailOffset = Vec3(0f, 1f, 0f))
    )

    private fun meshNode(id: String = "mesh", transform: Transform = Transform(), parent: String? = null) =
        SceneNode(id = id, name = id, type = NodeType.MESH, parentId = parent, transform = transform, mesh = strip)

    private fun scene(mesh: SceneNode = meshNode()) = StudioScene(
        nodes = listOf(mesh, bone("lower", Vec3.ZERO), bone("upper", Vec3(0f, 1f, 0f), "lower"))
    )

    private fun bound(mesh: SceneNode = meshNode()) = RiggingEngine.autoBind(scene(mesh), setOf(mesh.id))

    private fun StudioScene.edit(id: String, change: (Transform) -> Transform) =
        copy(nodes = nodes.map { if (it.id == id) it.copy(transform = change(it.transform)) else it })

    private fun StudioScene.move(id: String, by: Vec3) = edit(id) { it.copy(position = it.position + by) }
    private fun StudioScene.rotate(id: String, z: Float) = edit(id) { it.copy(rotationDeg = Vec3(0f, 0f, z)) }

    private fun StudioScene.vertex(i: Int, mesh: String = "mesh"): Vec3 {
        val v = findNode(mesh)!!.mesh!!.vertices
        return Vec3(v[i * 3], v[i * 3 + 1], v[i * 3 + 2])
    }

    private fun StudioScene.worldVertex(i: Int) = getWorldMatrix("mesh").transformPoint(vertex(i))

    private fun assertNear(expected: Vec3, actual: Vec3, tolerance: Float = 1e-3f) =
        assertTrue("expected $expected, got $actual", expected.distanceTo(actual) <= tolerance)

    @Test
    fun bindingNeverMovesTheMesh() {
        val scene = bound()
        assertSame(scene, RiggingEngine.pose(scene))
        assertEquals(Vec3(0f, 1f, 0f), scene.findNode("upper")!!.bone!!.restPosition)
    }

    @Test
    fun rotatingTheUpperBoneBendsOnlyItsPart() {
        val scene = bound().rotate("upper", 90f)
        val posed = RiggingEngine.pose(scene)
        assertNotSame(scene, posed)
        // A quarter turn about the joint at (0, 1, 0).
        assertNear(Vec3(-1f, 1.1f, 0f), posed.vertex(2), 0.02f)
        assertNear(Vec3(0.1f, 0f, 0f), posed.vertex(0), 0.01f)
        // The stored mesh keeps its modelled shape.
        assertArrayEquals(strip.vertices, scene.findNode("mesh")!!.mesh!!.vertices, 0f)
    }

    @Test
    fun movingTheRootBoneCarriesTheWholeMesh() {
        val delta = Vec3(1f, 0.5f, -2f)
        val posed = RiggingEngine.pose(bound().move("lower", delta))
        for (i in 0 until 3) assertNear(Vec3(0.1f, i.toFloat(), 0f) + delta, posed.worldVertex(i))
    }

    @Test
    fun aTransformedMeshMovesByExactlyTheBonesMovement() {
        val placed = meshNode(transform = Transform(Vec3(0.2f, 0f, 0.3f), Vec3(0f, 90f, 0f), Vec3(2f, 2f, 2f)))
        val scene = bound(placed)
        assertSame(scene, RiggingEngine.pose(scene))
        val delta = Vec3(0.7f, -0.4f, 0.1f)
        val posed = RiggingEngine.pose(scene.move("lower", delta))
        for (i in 0 until 3) assertNear(scene.worldVertex(i) + delta, posed.worldVertex(i))
    }

    @Test
    fun aMeshParentedUnderABoneIsNotMovedTwice() {
        val scene = bound(meshNode(parent = "lower"))
        val moved = scene.move("lower", Vec3(3f, 0f, 0f))
        val posed = RiggingEngine.pose(moved)
        for (i in 0 until 3) assertNear(scene.worldVertex(i) + Vec3(3f, 0f, 0f), posed.worldVertex(i))
    }

    @Test
    fun bindingASecondMeshKeepsTheFirstOnesRestPose() {
        val posed = bound().rotate("upper", 45f)
        val withSecond = posed.copy(nodes = posed.nodes + meshNode("second"))
        val rebound = RiggingEngine.autoBind(withSecond, setOf("second"))
        assertEquals(Vec3.ZERO, rebound.findNode("upper")!!.bone!!.restRotationDeg)
        val shown = RiggingEngine.pose(rebound)
        assertNear(RiggingEngine.pose(posed).vertex(2), shown.vertex(2))
    }

    @Test
    fun bindingAPosedMeshAgainKeepsItsShape() {
        val posed = bound().rotate("upper", 45f)
        val again = RiggingEngine.autoBind(posed, setOf("mesh"))
        assertNear(RiggingEngine.pose(posed).vertex(2), RiggingEngine.pose(again).vertex(2))
    }

    @Test
    fun aNewMeshDoesNotJumpWhenARigWasMovedIntoPlace() {
        val rig = PrimitiveGenerator.createR6RigNodes("R6")
        val root = rig.first { it.name == "HumanoidRootPart" }
        val moved = StudioScene(nodes = rig + meshNode()).move(root.id, Vec3(2f, 0f, 0f))
        val scene = RiggingEngine.autoBind(moved, setOf("mesh"))
        assertSame(scene, RiggingEngine.pose(scene))
    }

    @Test
    fun scaledBonesDoNotDeformAtBindTime() {
        val scaled = scene().edit("lower") { it.copy(scale = Vec3(2f, 2f, 2f)) }
        val scene = RiggingEngine.autoBind(scaled, setOf("mesh"))
        assertSame(scene, RiggingEngine.pose(scene))
    }

    @Test
    fun rigPartsKeepFollowingTheirParentBoneOnly() {
        val nodes = PrimitiveGenerator.createR6RigNodes("R6")
        val arm = nodes.first { it.name == "RightArm_Bone" }
        val scene = StudioScene(nodes = nodes).rotate(arm.id, 90f)
        assertSame(scene, RiggingEngine.pose(scene))
    }

    @Test
    fun onlyFourStrongestInfluencesAreKeptAndMissingBonesStayPut() {
        val bones = (0 until 6).map { bone("b$it", Vec3.ZERO) }
        val weights = mapOf(
            0 to (0 until 6).map { VertexWeight("b$it", (it + 1) / 21f) },
            1 to listOf(VertexWeight("deleted", 1f))
        )
        val mesh = meshNode().copy(mesh = strip.copy(weights = weights))
        val nodeById = (bones + mesh).associateBy { it.id }
        val skin = RiggingEngine.skinFor(mesh, nodeById)!!
        val used = skin.joints.take(4).map { skin.boneIds[it - 1] }.toSet()
        assertEquals(setOf("b2", "b3", "b4", "b5"), used)
        assertEquals(1f, skin.weights.take(4).sum(), 1e-5f)
        // Vertex 1 (its bone is gone) and vertex 2 (never weighted) use the joint that never moves.
        for (v in 1..2) {
            assertEquals(0, skin.joints[v * 4])
            assertEquals(1f, skin.weights[v * 4], 0f)
        }
    }

    @Test
    fun exportBindMatricesAgreeWithTheViewportMatrices() {
        val placed = meshNode(transform = Transform(Vec3(0.2f, 0f, 0.3f), Vec3(10f, 90f, 0f), Vec3.ONE))
        val scene = bound(placed).rotate("upper", 60f).move("lower", Vec3(1f, 0f, 0f))
        val nodeById = scene.nodes.associateBy { it.id }
        val mesh = scene.findNode("mesh")!!
        val skin = RiggingEngine.skinFor(mesh, nodeById)!!
        val joints = RiggingEngine.jointMatrices(mesh, skin, nodeById)
        val binds = RiggingEngine.inverseBindMatrices(mesh, skin, nodeById)
        fun at(m: FloatArray, j: Int) = Mat4(m.copyOfRange(j * 16, j * 16 + 16))
        val point = Vec3(0.4f, 1.3f, -0.2f)
        skin.boneIds.forEachIndexed { i, id ->
            // glTF viewers compute jointWorld * inverseBind; the app computes meshWorld * joint.
            val gltf = (scene.getWorldMatrix(id) * at(binds, i + 1)).transformPoint(point)
            val app = (scene.getWorldMatrix("mesh") * at(joints, i + 1)).transformPoint(point)
            assertNear(gltf, app)
        }
    }

    @Test
    fun theCullingBoxHoldsEveryPosedVertex() {
        val scene = bound().rotate("upper", 135f).move("lower", Vec3(0f, 0f, 2f))
        val mesh = scene.findNode("mesh")!!
        val nodeById = scene.nodes.associateBy { it.id }
        val matrices = RiggingEngine.jointMatrices(mesh, RiggingEngine.skinFor(mesh, nodeById)!!, nodeById)
        val box = RiggingEngine.skinnedBounds(strip.computeAABB(), matrices)
        val posed = RiggingEngine.pose(scene)
        for (i in 0 until 3) {
            val p = posed.vertex(i)
            assertTrue("$p outside $box", AABB(box.min - Vec3(1e-3f, 1e-3f, 1e-3f), box.max + Vec3(1e-3f, 1e-3f, 1e-3f)).contains(p))
        }
    }

    @Test
    fun copiedWeightsFollowTheCopiedBones() {
        val mesh = bound().findNode("mesh")!!
        val copy = RiggingEngine.remapWeights(mesh, mapOf("lower" to "lower2", "upper" to "upper2"))
        val ids = copy.mesh!!.weights.values.flatten().map { it.boneId }.toSet()
        assertEquals(setOf("lower2", "upper2"), ids)
    }

    @Test
    fun aMeshWithoutBonesHasNoSkin() {
        val scene = bound()
        val alone = scene.copy(nodes = scene.nodes.filter { it.type == NodeType.MESH })
        assertNull(RiggingEngine.skinFor(alone.findNode("mesh")!!, alone.nodes.associateBy { it.id }))
        assertSame(alone, RiggingEngine.pose(alone))
    }
}
