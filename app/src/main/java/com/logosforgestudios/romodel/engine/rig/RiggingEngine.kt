package com.logosforgestudios.romodel.engine.rig

import com.logosforgestudios.romodel.engine.math.AABB
import com.logosforgestudios.romodel.engine.math.Mat4
import com.logosforgestudios.romodel.engine.math.Quat
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Skeletal rigging, automatic smooth skinning, linear blend skinning (LBS),
 * and analytical two-bone inverse kinematics (IK) engine for RoModel.
 */
object RiggingEngine {

    private const val MAX_BONE_INFLUENCES = 4
    private const val DISTANCE_FALLOFF_EPSILON = 0.0025f
    private const val WEIGHT_CUTOFF = 1e-4f

    /** Filament's limit on bones per renderable, including the identity joint. */
    const val MAX_JOINTS = 256
    private const val REST_EPSILON = 1e-4f
    private const val SKIN_CACHE_LIMIT = 256

    /**
     * Automatically binds vertices of [meshNode] to [bones] using smooth inverse-distance
     * weighting against each bone's world-space segment (head to tail), keeping up to 4
     * normalized [VertexWeight] influences per vertex.
     *
     * Returns an updated [SceneNode] containing the newly weighted [MeshData].
     */
    fun autoBindWeights(
        meshNode: SceneNode,
        bones: List<SceneNode>,
        scene: StudioScene
    ): SceneNode {
        val mesh = meshNode.mesh ?: return meshNode
        val vertexCount = mesh.vertexCount
        if (vertexCount <= 0 || bones.isEmpty()) return meshNode

        val nodeById = scene.nodes.associateBy { it.id }
        // Measured in the rest pose, which is the pose the weights deform from.
        val meshWorld = computeRestWorldMatrix(meshNode, nodeById)

        // Precompute world-space head/tail segment for every bone in the rig
        val boneHeads = Array(bones.size) { Vec3.ZERO }
        val boneTails = Array(bones.size) { Vec3.ZERO }

        for (b in bones.indices) {
            val bone = bones[b]
            val boneWorld = computeRestWorldMatrix(bone, nodeById)
            val boneData = bone.bone
            val headLocal = boneData?.headOffset ?: Vec3.ZERO
            val tailLocal = boneData?.tailOffset ?: Vec3(0f, (boneData?.length ?: 0.5f).coerceAtLeast(0.05f), 0f)

            boneHeads[b] = boneWorld.transformPoint(headLocal)
            boneTails[b] = boneWorld.transformPoint(tailLocal)
        }

        val weightMap = HashMap<Int, List<VertexWeight>>(vertexCount)
        val candidateWeights = FloatArray(bones.size)
        val influenceCap = minOf(MAX_BONE_INFLUENCES, bones.size)

        for (v in 0 until vertexCount) {
            val baseIdx = v * 3
            val localPos = Vec3(
                mesh.vertices[baseIdx],
                mesh.vertices[baseIdx + 1],
                mesh.vertices[baseIdx + 2]
            )
            val worldPos = meshWorld.transformPoint(localPos)

            for (b in bones.indices) {
                val distSq = pointToSegmentDistanceSquared(worldPos, boneHeads[b], boneTails[b])
                val denom = distSq + DISTANCE_FALLOFF_EPSILON
                candidateWeights[b] = 1f / (denom * denom)
            }

            // Select up to MAX_BONE_INFLUENCES highest-weight bones via partial selection
            val topIndices = IntArray(influenceCap)
            val topWeights = FloatArray(influenceCap)
            val used = BooleanArray(bones.size)

            for (slot in 0 until influenceCap) {
                var bestIdx = -1
                var bestVal = -1f
                for (b in bones.indices) {
                    if (!used[b] && candidateWeights[b] > bestVal) {
                        bestVal = candidateWeights[b]
                        bestIdx = b
                    }
                }
                if (bestIdx >= 0) {
                    used[bestIdx] = true
                    topIndices[slot] = bestIdx
                    topWeights[slot] = bestVal
                }
            }

            // Prune negligible weights while preserving the primary bone
            var sum = 0f
            for (i in 0 until influenceCap) {
                if (i > 0 && topWeights[i] < topWeights[0] * WEIGHT_CUTOFF) {
                    topWeights[i] = 0f
                }
                sum += topWeights[i]
            }

            val vertexWeights = ArrayList<VertexWeight>(influenceCap)
            if (sum > 1e-8f) {
                val invSum = 1f / sum
                for (i in 0 until influenceCap) {
                    val w = topWeights[i] * invSum
                    if (w > 0f) {
                        vertexWeights.add(VertexWeight(boneId = bones[topIndices[i]].id, weight = w))
                    }
                }
            } else {
                vertexWeights.add(VertexWeight(boneId = bones[0].id, weight = 1f))
            }

            weightMap[v] = vertexWeights
        }

        return meshNode.copy(mesh = mesh.copy(weights = weightMap))
    }

    /**
     * Binds the meshes in [meshIds] to every bone of [scene]. Bones take their current transform
     * as the rest pose, so binding moves nothing on screen; bones that are posing a mesh right now
     * keep their rest pose, so that mesh keeps its shape.
     */
    fun autoBind(scene: StudioScene, meshIds: Set<String>): StudioScene {
        val nodeById = scene.nodes.associateBy { it.id }
        val posing = HashSet<String>()
        for (node in scene.nodes) {
            val skin = skinFor(node, nodeById) ?: continue
            if (!isRestPose(jointMatrices(node, skin, nodeById))) posing.addAll(skin.boneIds)
        }
        val rested = scene.copy(nodes = scene.nodes.map { node ->
            val bone = node.bone
            if (node.type != NodeType.BONE || bone == null || node.id in posing) node
            else node.copy(
                bone = bone.copy(
                    restPosition = node.transform.position,
                    restRotationDeg = node.transform.rotationDeg,
                    restScale = node.transform.scale
                )
            )
        })
        val bones = rested.nodes.filter { it.type == NodeType.BONE }
        return rested.copy(nodes = rested.nodes.map { node ->
            if (node.id in meshIds && node.mesh != null) autoBindWeights(node, bones, rested) else node
        })
    }

    // -------------------------------------------------------------------------
    // Linear blend skinning
    // -------------------------------------------------------------------------

    /**
     * A mesh's vertex weights flattened to [MAX_BONE_INFLUENCES] joints per vertex. Joint 0 never
     * moves (unweighted vertices use it); joint `i` is the bone `boneIds[i - 1]`.
     */
    class Skin internal constructor(
        val boneIds: List<String>,
        val joints: IntArray,
        val weights: FloatArray,
        internal val referencedIds: Set<String>,
        /** Every vertex follows the same single bone. */
        internal val rigid: Boolean
    ) {
        val jointCount: Int get() = boneIds.size + 1

        /** Changes only when the joint indices or weights do. */
        val contentHash: Int = 31 * joints.contentHashCode() + weights.contentHashCode()
    }

    // Keyed by identity: weight maps are replaced on every change, and hashing one costs a full walk.
    private val skinCache = IdentityHashMap<Map<Int, List<VertexWeight>>, Skin>()

    /**
     * The skin that deforms [meshNode], or null when no bone does: the mesh has no weights, its
     * bones are gone, or it is a rigid rig part that already follows its parent bone.
     */
    @Synchronized
    fun skinFor(meshNode: SceneNode, nodeById: Map<String, SceneNode>): Skin? {
        val mesh = meshNode.mesh ?: return null
        if (meshNode.type != NodeType.MESH || mesh.weights.isEmpty() || mesh.vertexCount <= 0) return null
        fun isBone(id: String) = nodeById[id]?.type == NodeType.BONE

        var skin = skinCache[mesh.weights]
        val stale = skin == null || skin.joints.size != mesh.vertexCount * MAX_BONE_INFLUENCES ||
            minOf(skin.referencedIds.count(::isBone), MAX_JOINTS - 1) != skin.boneIds.size ||
            !skin.boneIds.all(::isBone)
        if (stale) {
            if (skinCache.size >= SKIN_CACHE_LIMIT) skinCache.clear()
            skin = buildSkin(mesh, ::isBone)
            skinCache[mesh.weights] = skin
        }
        if (skin == null || skin.boneIds.isEmpty()) return null
        // A rig part parented to a bone moves with it already; skinning it too would move it twice
        // (or cancel the movement if its weights still name the bone it was copied from).
        if (skin.rigid && meshNode.parentId?.let(::isBone) == true) return null
        return skin
    }

    private fun buildSkin(mesh: MeshData, isBone: (String) -> Boolean): Skin {
        val referenced = LinkedHashSet<String>()
        for (list in mesh.weights.values) for (w in list) referenced.add(w.boneId)
        val boneIds = referenced.filter(isBone).take(MAX_JOINTS - 1)
        val jointOf = HashMap<String, Int>(boneIds.size * 2)
        boneIds.forEachIndexed { i, id -> jointOf[id] = i + 1 }

        val vertexCount = mesh.vertexCount
        val joints = IntArray(vertexCount * MAX_BONE_INFLUENCES)
        val weights = FloatArray(vertexCount * MAX_BONE_INFLUENCES)
        var rigid = referenced.size == 1
        for (v in 0 until vertexCount) {
            val base = v * MAX_BONE_INFLUENCES
            val all = mesh.weights[v]
            if (all.isNullOrEmpty()) rigid = false
            val top = all.orEmpty()
                .filter { it.weight > 1e-6f && it.boneId in jointOf }
                .sortedByDescending { it.weight }
                .take(MAX_BONE_INFLUENCES)
            var sum = 0f
            for (w in top) sum += w.weight
            if (sum <= 1e-5f) {
                weights[base] = 1f
                continue
            }
            top.forEachIndexed { i, w ->
                joints[base + i] = jointOf.getValue(w.boneId)
                weights[base + i] = w.weight / sum
            }
        }
        return Skin(boneIds, joints, weights, referenced, rigid)
    }

    /**
     * One matrix per joint (16 floats, column-major) taking a rest-pose vertex to its posed place,
     * both in the mesh's own space: `mesh⁻¹ · boneNow · boneRest⁻¹ · meshRest`.
     */
    fun jointMatrices(meshNode: SceneNode, skin: Skin, nodeById: Map<String, SceneNode>): FloatArray {
        val out = FloatArray(skin.jointCount * 16)
        val identity = Mat4.identity()
        identity.m.copyInto(out, 0)
        val world = computeWorldMatrix(meshNode, nodeById)
        // A mesh scaled to nothing has no local space to deform in (and nothing to show).
        val singular = abs(world.determinant()) <= 1e-12f
        val toLocal = world.inverse()
        val meshRest = computeRestWorldMatrix(meshNode, nodeById)
        skin.boneIds.forEachIndexed { i, id ->
            val bone = nodeById[id]
            val matrix = if (bone == null || singular) identity else {
                toLocal * computeWorldMatrix(bone, nodeById) *
                    computeRestWorldMatrix(bone, nodeById).inverse() * meshRest
            }
            matrix.m.copyInto(out, (i + 1) * 16)
        }
        return out
    }

    /** Bind matrices for glTF, one per joint: `boneRest⁻¹ · meshRest`, identity for joint 0. */
    fun inverseBindMatrices(meshNode: SceneNode, skin: Skin, nodeById: Map<String, SceneNode>): FloatArray {
        val out = FloatArray(skin.jointCount * 16)
        Mat4.identity().m.copyInto(out, 0)
        val meshRest = computeRestWorldMatrix(meshNode, nodeById)
        skin.boneIds.forEachIndexed { i, id ->
            val bone = nodeById[id]
            val matrix = if (bone == null) Mat4.identity()
            else computeRestWorldMatrix(bone, nodeById).inverse() * meshRest
            matrix.m.copyInto(out, (i + 1) * 16)
        }
        return out
    }

    /** True when every joint matrix is the identity, so the mesh shows its modelled shape. */
    fun isRestPose(matrices: FloatArray): Boolean =
        matrices.indices.all { abs(matrices[it] - (if (it % 16 % 5 == 0) 1f else 0f)) <= REST_EPSILON }

    fun identityMatrices(jointCount: Int): FloatArray =
        FloatArray(jointCount * 16) { if (it % 16 % 5 == 0) 1f else 0f }

    /**
     * A box that holds every posed vertex: each one is a blend of its joints' images of a point
     * inside [rest], so it lies inside the union of the transformed boxes.
     */
    fun skinnedBounds(rest: AABB, matrices: FloatArray): AABB {
        var bounds = AABB.EMPTY
        for (j in 0 until matrices.size / 16) {
            bounds = bounds.merge(rest.transformed(Mat4(matrices.copyOfRange(j * 16, j * 16 + 16))))
        }
        return bounds
    }

    private fun deform(vertices: FloatArray, skin: Skin, matrices: FloatArray): FloatArray {
        val out = FloatArray(vertices.size)
        for (v in 0 until vertices.size / 3) {
            val b = v * 3
            val x = vertices[b]
            val y = vertices[b + 1]
            val z = vertices[b + 2]
            var ox = 0f
            var oy = 0f
            var oz = 0f
            for (i in v * MAX_BONE_INFLUENCES until (v + 1) * MAX_BONE_INFLUENCES) {
                val w = skin.weights[i]
                if (w == 0f) continue
                val m = skin.joints[i] * 16
                ox += w * (matrices[m] * x + matrices[m + 4] * y + matrices[m + 8] * z + matrices[m + 12])
                oy += w * (matrices[m + 1] * x + matrices[m + 5] * y + matrices[m + 9] * z + matrices[m + 13])
                oz += w * (matrices[m + 2] * x + matrices[m + 6] * y + matrices[m + 10] * z + matrices[m + 14])
            }
            out[b] = ox
            out[b + 1] = oy
            out[b + 2] = oz
        }
        return out
    }

    /**
     * Linear blend skinning of [meshNode] under the current pose of its bones: deformed vertex
     * positions in the mesh's own space, or the mesh's own array when nothing is posed.
     */
    fun evaluateLinearBlendSkinning(meshNode: SceneNode, scene: StudioScene): FloatArray {
        val mesh = meshNode.mesh ?: return FloatArray(0)
        val nodeById = scene.nodes.associateBy { it.id }
        val skin = skinFor(meshNode, nodeById) ?: return mesh.vertices
        val matrices = jointMatrices(meshNode, skin, nodeById)
        return if (isRestPose(matrices)) mesh.vertices else deform(mesh.vertices, skin, matrices)
    }

    /**
     * [scene] with every posed mesh deformed, for drawing overlays and picking. Returns [scene]
     * itself when nothing is posed. Normals are left at rest.
     */
    fun pose(scene: StudioScene): StudioScene {
        if (scene.nodes.none { it.type == NodeType.MESH && it.mesh?.weights?.isNotEmpty() == true }) return scene
        val nodeById = scene.nodes.associateBy { it.id }
        var changed = false
        val nodes = scene.nodes.map { node ->
            val mesh = node.mesh
            val skin = if (node.visible) skinFor(node, nodeById) else null
            if (mesh == null || skin == null) return@map node
            val matrices = jointMatrices(node, skin, nodeById)
            if (isRestPose(matrices)) return@map node
            changed = true
            node.copy(mesh = mesh.copy(vertices = deform(mesh.vertices, skin, matrices)))
        }
        return if (changed) scene.copy(nodes = nodes) else scene
    }

    /** Points the weights of a copied mesh at the copied bones. */
    fun remapWeights(node: SceneNode, idRemap: Map<String, String>): SceneNode {
        val mesh = node.mesh ?: return node
        if (mesh.weights.values.none { list -> list.any { it.boneId in idRemap } }) return node
        val weights = mesh.weights.mapValues { (_, list) ->
            list.map { w -> idRemap[w.boneId]?.let { VertexWeight(boneId = it, weight = w.weight) } ?: w }
        }
        return node.copy(mesh = mesh.copy(weights = weights))
    }

    /**
     * Analytical two-bone Inverse Kinematics (IK) solver.
     *
     * Given the world-space positions of a two-bone chain ([rootPos] -> [midPos] -> [endPos]),
     * a desired [targetPos], and a [poleHint] defining the bend plane, computes and returns
     * `Pair(rootEulerDegrees, midLocalEulerDegrees)` in XYZ Euler degrees.
     */
    fun solveTwoBoneIK(
        rootPos: Vec3,
        midPos: Vec3,
        endPos: Vec3,
        targetPos: Vec3,
        poleHint: Vec3
    ): Pair<Vec3, Vec3> {
        val l1 = (midPos - rootPos).length().coerceAtLeast(1e-4f)
        val l2 = (endPos - midPos).length().coerceAtLeast(1e-4f)

        val toTarget = targetPos - rootPos
        val rawTargetDist = toTarget.length()

        val minReach = abs(l1 - l2) + 1e-4f
        val maxReach = (l1 + l2) - 1e-4f
        val clampedDist = rawTargetDist.coerceIn(minReach, maxReach)

        val targetDir = if (rawTargetDist > 1e-6f) {
            toTarget / rawTargetDist
        } else {
            Vec3.UP
        }

        // Law of cosines for the root joint angle from targetDir to upper bone
        val cosAlpha = ((l1 * l1 + clampedDist * clampedDist - l2 * l2) / (2f * l1 * clampedDist))
            .coerceIn(-1f, 1f)
        val alpha = acos(cosAlpha)

        // Construct orthonormal bend plane from targetDir and poleHint
        val poleOffset = poleHint - rootPos
        val projOnTarget = poleOffset.dot(targetDir)
        var bendDir = poleOffset - (targetDir * projOnTarget)
        if (bendDir.lengthSquared() < 1e-10f) {
            val ref = if (abs(targetDir.y) < 0.9f) Vec3.UP else Vec3.UNIT_X
            bendDir = targetDir.cross(ref)
        }
        bendDir = bendDir.normalized()

        val planeNormal = targetDir.cross(bendDir).normalized()

        // Solved world-space mid and end joint positions
        val solvedMid = rootPos + (targetDir * (cos(alpha) * l1)) + (bendDir * (sin(alpha) * l1))
        val solvedEnd = rootPos + (targetDir * clampedDist)

        // Build orthonormal bone frames (+Y along bone, +Z along planeNormal)
        val upperDir = (solvedMid - rootPos).normalized()
        val lowerDir = (solvedEnd - solvedMid).normalized()

        val rootQuat = basisToQuaternion(upperDir, planeNormal)
        val lowerWorldQuat = basisToQuaternion(lowerDir, planeNormal)
        val midLocalQuat = (rootQuat.conjugate() * lowerWorldQuat).normalized()

        return Pair(rootQuat.toEulerDegrees(), midLocalQuat.toEulerDegrees())
    }

    /**
     * Creates a new [NodeType.BONE] node configured for [scene] and attached to [parentId],
     * automatically positioning it at the parent bone's tail when the parent is also a bone.
     */
    fun addBone(
        scene: StudioScene,
        parentId: String?,
        name: String,
        length: Float
    ): SceneNode {
        val safeLength = length.coerceAtLeast(0.05f)
        val parentNode = parentId?.let { scene.findNode(it) }

        val initialPosition = if (parentNode != null && parentNode.type == NodeType.BONE) {
            val parentBone = parentNode.bone
            parentBone?.tailOffset ?: Vec3(0f, (parentBone?.length ?: 0.5f).coerceAtLeast(0.05f), 0f)
        } else {
            Vec3.ZERO
        }

        val boneName = name.ifBlank {
            "Bone_${scene.nodes.count { it.type == NodeType.BONE } + 1}"
        }

        return SceneNode(
            id = UUID.randomUUID().toString(),
            name = boneName,
            type = NodeType.BONE,
            parentId = parentNode?.id,
            transform = Transform(
                position = initialPosition,
                rotationDeg = Vec3.ZERO,
                scale = Vec3.ONE
            ),
            bone = BoneData(
                length = safeLength,
                headOffset = Vec3.ZERO,
                tailOffset = Vec3(0f, safeLength, 0f),
                rollDeg = 0f,
                restPosition = initialPosition,
                restRotationDeg = Vec3.ZERO
            )
        )
    }

    // -------------------------------------------------------------------------
    // Internal Math Helpers
    // -------------------------------------------------------------------------

    private fun computeWorldMatrix(node: SceneNode, nodeById: Map<String, SceneNode>): Mat4 {
        val chain = ArrayList<SceneNode>(8)
        val visited = HashSet<String>(8)
        var current: SceneNode? = node
        while (current != null && visited.add(current.id)) {
            chain.add(current)
            current = current.parentId?.let { nodeById[it] }
        }
        var world = Mat4.identity()
        for (i in chain.lastIndex downTo 0) {
            world = world * transformToMat4(chain[i].transform)
        }
        return world
    }

    private fun computeRestWorldMatrix(node: SceneNode, nodeById: Map<String, SceneNode>): Mat4 {
        val chain = ArrayList<SceneNode>(8)
        val visited = HashSet<String>(8)
        var current: SceneNode? = node
        while (current != null && visited.add(current.id)) {
            chain.add(current)
            current = current.parentId?.let { nodeById[it] }
        }
        var world = Mat4.identity()
        for (i in chain.lastIndex downTo 0) {
            val n = chain[i]
            val boneData = n.bone
            val restTransform = if (boneData != null) {
                Transform(
                    position = boneData.restPosition,
                    rotationDeg = boneData.restRotationDeg,
                    scale = boneData.restScale
                )
            } else {
                n.transform
            }
            world = world * transformToMat4(restTransform)
        }
        return world
    }

    private fun transformToMat4(t: Transform): Mat4 {
        val q = Quat.fromEulerDegrees(t.rotationDeg.x, t.rotationDeg.y, t.rotationDeg.z)
        return Mat4.fromTRS(t.position, q, t.scale)
    }

    private fun pointToSegmentDistanceSquared(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val ap = p - a
        val abLenSq = ab.lengthSquared()
        if (abLenSq < 1e-8f) return ap.lengthSquared()
        val t = (ap.dot(ab) / abLenSq).coerceIn(0f, 1f)
        val closest = a + (ab * t)
        return p.distanceSquaredTo(closest)
    }

    private fun basisToQuaternion(yAxis: Vec3, zHint: Vec3): Quat {
        val y = if (yAxis.lengthSquared() > 1e-10f) yAxis.normalized() else Vec3.UP
        var x = y.cross(zHint)
        if (x.lengthSquared() < 1e-10f) {
            val fallback = if (abs(y.z) < 0.9f) Vec3.UNIT_Z else Vec3.UNIT_X
            x = y.cross(fallback)
        }
        x = x.normalized()
        val z = x.cross(y).normalized()

        // 3x3 rotation matrix columns: x, y, z
        val m00 = x.x; val m01 = y.x; val m02 = z.x
        val m10 = x.y; val m11 = y.y; val m12 = z.y
        val m20 = x.z; val m21 = y.z; val m22 = z.z

        val trace = m00 + m11 + m22
        val qx: Float
        val qy: Float
        val qz: Float
        val qw: Float

        if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            qw = 0.25f * s
            qx = (m21 - m12) / s
            qy = (m02 - m20) / s
            qz = (m10 - m01) / s
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            qw = (m21 - m12) / s
            qx = 0.25f * s
            qy = (m01 + m10) / s
            qz = (m02 + m20) / s
        } else if (m11 > m22) {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            qw = (m02 - m20) / s
            qx = (m01 + m10) / s
            qy = 0.25f * s
            qz = (m12 + m21) / s
        } else {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            qw = (m10 - m01) / s
            qx = (m02 + m20) / s
            qy = (m12 + m21) / s
            qz = 0.25f * s
        }

        return Quat(qx, qy, qz, qw).normalized()
    }
}
