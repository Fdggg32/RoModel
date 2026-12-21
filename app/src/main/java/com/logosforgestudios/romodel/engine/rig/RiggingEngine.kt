package com.logosforgestudios.romodel.engine.rig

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
        val meshWorld = computeWorldMatrix(meshNode, nodeById)

        // Precompute world-space head/tail segment for every bone in the rig
        val boneHeads = Array(bones.size) { Vec3.ZERO }
        val boneTails = Array(bones.size) { Vec3.ZERO }

        for (b in bones.indices) {
            val bone = bones[b]
            val boneWorld = computeWorldMatrix(bone, nodeById)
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
     * Evaluates Linear Blend Skinning (LBS) for [baseMesh] using the current pose of [bones]
     * relative to their rest pose in [scene], returning a new [FloatArray] of deformed vertex
     * positions `(x, y, z, ...)`.
     */
    fun evaluateLinearBlendSkinning(
        baseMesh: MeshData,
        bones: List<SceneNode>,
        scene: StudioScene
    ): FloatArray {
        val srcVertices = baseMesh.vertices
        if (srcVertices.isEmpty()) return FloatArray(0)
        if (bones.isEmpty() || baseMesh.weights.isEmpty()) {
            return srcVertices.copyOf()
        }

        val nodeById = scene.nodes.associateBy { it.id }
        val skinMatrixByBoneId = HashMap<String, Mat4>(bones.size * 2)

        for (bone in bones) {
            val currentWorld = computeWorldMatrix(bone, nodeById)
            val restWorld = computeRestWorldMatrix(bone, nodeById)
            skinMatrixByBoneId[bone.id] = currentWorld * restWorld.inverse()
        }

        val vertexCount = baseMesh.vertexCount
        val deformed = FloatArray(srcVertices.size)

        for (v in 0 until vertexCount) {
            val baseIdx = v * 3
            val px = srcVertices[baseIdx]
            val py = srcVertices[baseIdx + 1]
            val pz = srcVertices[baseIdx + 2]

            val influences = baseMesh.weights[v]
            if (influences.isNullOrEmpty()) {
                deformed[baseIdx] = px
                deformed[baseIdx + 1] = py
                deformed[baseIdx + 2] = pz
                continue
            }

            var outX = 0f
            var outY = 0f
            var outZ = 0f
            var totalWeight = 0f
            val basePoint = Vec3(px, py, pz)

            for (vw in influences) {
                val w = vw.weight
                if (w <= 1e-6f) continue
                val skinMat = skinMatrixByBoneId[vw.boneId] ?: continue

                val transformed = skinMat.transformPoint(basePoint)
                outX += transformed.x * w
                outY += transformed.y * w
                outZ += transformed.z * w
                totalWeight += w
            }

            if (totalWeight > 1e-5f) {
                val invW = 1f / totalWeight
                deformed[baseIdx] = outX * invW
                deformed[baseIdx + 1] = outY * invW
                deformed[baseIdx + 2] = outZ * invW
            } else {
                deformed[baseIdx] = px
                deformed[baseIdx + 1] = py
                deformed[baseIdx + 2] = pz
            }
        }

        return deformed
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
                    scale = Vec3.ONE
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
