package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import kotlin.math.abs
import kotlin.math.sqrt

enum class ElementKind { VERTEX, EDGE, FACE }

/**
 * A picked vertex, edge or face.
 *
 * [corners] are one render vertex per topological corner, in order, for drawing. [indices] are all
 * render vertices sharing those positions when picked, so moving them never opens a seam, and
 * vertices that later happen to coincide are not dragged along.
 */
data class MeshElement(val kind: ElementKind, val corners: List<Int>, val indices: Set<Int>)

/** Picking and transforming mesh elements. All positions given here are in world space. */
object ElementEditing {

    private const val MAX_OCCLUSION_CHECKS = 32

    private class Topology(val mesh: MeshData, val halfEdges: HalfEdgeMesh, val groups: Array<LinkedHashSet<Int>>)

    /** The last picked mesh's topology; mesh arrays are never written in place, so identity is enough. */
    @Volatile
    private var cached: Topology? = null

    private fun topologyOf(mesh: MeshData): Topology {
        cached?.let { if (it.mesh.vertices === mesh.vertices && it.mesh.indices === mesh.indices) return it }
        val halfEdges = HalfEdgeMesh.fromMeshData(mesh)
        val groups = Array(halfEdges.vertexCount) { LinkedHashSet<Int>() }
        for (v in 0 until mesh.vertexCount) groups[halfEdges.vertexOf(v)].add(v)
        return Topology(mesh, halfEdges, groups).also { cached = it }
    }

    /**
     * Element under the tap, or null. [project] returns screen x/y, or null behind the camera.
     * Elements hidden behind the surface are not picked.
     */
    fun pick(
        mesh: MeshData,
        kind: ElementKind,
        world: List<Vec3>,
        tapX: Float,
        tapY: Float,
        radiusPx: Float,
        eye: Vec3,
        rayDirection: Vec3,
        project: (Vec3) -> Pair<Float, Float>?
    ): MeshElement? {
        if (mesh.triangleCount == 0) return null
        val cache = topologyOf(mesh)
        val topology = cache.halfEdges
        val groups = cache.groups
        fun element(vararg corners: Int) = MeshElement(
            kind, corners.toList(), corners.flatMapTo(LinkedHashSet()) { groups[topology.vertexOf(it)] }
        )

        return when (kind) {
            ElementKind.FACE -> {
                val hit = nearestTriangle(mesh, world, eye, rayDirection) ?: return null
                element(*faceAround(mesh, topology, world, hit.first))
            }
            ElementKind.VERTEX -> {
                val screen = world.map(project)
                val candidates = ArrayList<Pair<Float, Int>>()
                for (group in groups) {
                    val v = group.firstOrNull() ?: continue
                    val p = screen[v] ?: continue
                    val d = distance(p.first - tapX, p.second - tapY)
                    if (d <= radiusPx) candidates.add(d to v)
                }
                candidates.sortedBy { it.first }.take(MAX_OCCLUSION_CHECKS)
                    .firstOrNull { visible(mesh, world, eye, world[it.second]) }
                    ?.let { element(it.second) }
            }
            ElementKind.EDGE -> {
                val screen = world.map(project)
                val candidates = ArrayList<Triple<Float, Vec3, IntArray>>()
                for (t in 0 until mesh.triangleCount) {
                    for (k in 0 until 3) {
                        val a = mesh.indices[t * 3 + k]
                        val b = mesh.indices[t * 3 + (k + 1) % 3]
                        val pa = screen[a] ?: continue
                        val pb = screen[b] ?: continue
                        val dx = pb.first - pa.first
                        val dy = pb.second - pa.second
                        val lengthSq = dx * dx + dy * dy
                        val s = if (lengthSq < 1e-6f) 0f else
                            (((tapX - pa.first) * dx + (tapY - pa.second) * dy) / lengthSq).coerceIn(0f, 1f)
                        val d = distance(pa.first + dx * s - tapX, pa.second + dy * s - tapY)
                        if (d <= radiusPx) {
                            val point = world[a] + (world[b] - world[a]) * s.coerceIn(0.05f, 0.95f)
                            candidates.add(Triple(d, point, intArrayOf(a, b)))
                        }
                    }
                }
                candidates.sortedBy { it.first }.take(MAX_OCCLUSION_CHECKS)
                    .firstOrNull { visible(mesh, world, eye, it.second) }
                    ?.let { element(*it.third) }
            }
        }
    }

    /** Replaces the position of every selected vertex with `map(position)`; UVs, colors and weights stay. */
    fun transform(mesh: MeshData, indices: Set<Int>, map: (Vec3) -> Vec3): MeshData {
        val vertices = mesh.vertices.copyOf()
        for (v in indices) {
            if (v !in 0 until mesh.vertexCount) continue
            val p = map(position(mesh.vertices, v))
            if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) return mesh
            vertices[v * 3] = p.x
            vertices[v * 3 + 1] = p.y
            vertices[v * 3 + 2] = p.z
        }
        return mesh.copy(vertices = vertices, normals = normalsAround(mesh, vertices, indices))
    }

    /**
     * Area-weighted normals, recomputed only for the corners of triangles that touch [moved]; every
     * other normal is kept, so custom normals elsewhere survive.
     */
    private fun normalsAround(mesh: MeshData, vertices: FloatArray, moved: Set<Int>): FloatArray {
        val triangles = mesh.indices
        val affected = BooleanArray(mesh.vertexCount)
        val isMoved = BooleanArray(mesh.vertexCount)
        for (v in moved) if (v in isMoved.indices) isMoved[v] = true
        for (i in 0 until mesh.triangleCount * 3 step 3) {
            val a = triangles[i]
            val b = triangles[i + 1]
            val c = triangles[i + 2]
            if (isMoved[a] || isMoved[b] || isMoved[c]) {
                affected[a] = true
                affected[b] = true
                affected[c] = true
            }
        }
        val normals = mesh.normals.copyOf()
        for (v in affected.indices) if (affected[v]) normals.fill(0f, v * 3, v * 3 + 3)
        for (i in 0 until mesh.triangleCount * 3 step 3) {
            val a = triangles[i]
            val b = triangles[i + 1]
            val c = triangles[i + 2]
            if (!affected[a] && !affected[b] && !affected[c]) continue
            val ax = vertices[a * 3]
            val ay = vertices[a * 3 + 1]
            val az = vertices[a * 3 + 2]
            val e1x = vertices[b * 3] - ax
            val e1y = vertices[b * 3 + 1] - ay
            val e1z = vertices[b * 3 + 2] - az
            val e2x = vertices[c * 3] - ax
            val e2y = vertices[c * 3 + 1] - ay
            val e2z = vertices[c * 3 + 2] - az
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            if (affected[a]) { normals[a * 3] += nx; normals[a * 3 + 1] += ny; normals[a * 3 + 2] += nz }
            if (affected[b]) { normals[b * 3] += nx; normals[b * 3 + 1] += ny; normals[b * 3 + 2] += nz }
            if (affected[c]) { normals[c * 3] += nx; normals[c * 3 + 1] += ny; normals[c * 3 + 2] += nz }
        }
        for (v in affected.indices) {
            if (!affected[v]) continue
            val x = normals[v * 3]
            val y = normals[v * 3 + 1]
            val z = normals[v * 3 + 2]
            val length = sqrt(x * x + y * y + z * z)
            if (length > 1e-8f) {
                normals[v * 3] = x / length
                normals[v * 3 + 1] = y / length
                normals[v * 3 + 2] = z / length
            } else {
                normals[v * 3] = 0f
                normals[v * 3 + 1] = 1f
                normals[v * 3 + 2] = 0f
            }
        }
        return normals
    }

    fun position(vertices: FloatArray, v: Int): Vec3 = Vec3(vertices[v * 3], vertices[v * 3 + 1], vertices[v * 3 + 2])

    private fun distance(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)

    /**
     * A triangle together with its flat neighbour across the longest edge, when that edge is also
     * the neighbour's longest: the two halves of a quad.
     */
    private fun faceAround(mesh: MeshData, topology: HalfEdgeMesh, world: List<Vec3>, triangle: Int): IntArray {
        fun corner(t: Int, k: Int) = mesh.indices[t * 3 + k]
        fun id(t: Int, k: Int) = topology.vertexOf(corner(t, k))
        fun longest(t: Int): Int = (0 until 3).maxByOrNull {
            (world[corner(t, (it + 1) % 3)] - world[corner(t, it)]).length()
        }!!
        fun normal(t: Int): Vec3 =
            (world[corner(t, 1)] - world[corner(t, 0)]).cross(world[corner(t, 2)] - world[corner(t, 0)]).normalized()

        val own = IntArray(3) { corner(triangle, it) }
        val k = longest(triangle)
        val a = id(triangle, k)
        val b = id(triangle, (k + 1) % 3)
        // With no collapsed triangles the half-edge of this side is 3 * triangle + k, so its twin
        // names the neighbour directly. Otherwise (or on open or non-manifold edges) search.
        val twin = if (topology.degenerateTriangleCount == 0) topology.twin(triangle * 3 + k) else HalfEdgeMesh.NONE
        val candidates = if (twin != HalfEdgeMesh.NONE) twin / 3..twin / 3 else 0 until mesh.triangleCount
        for (other in candidates) {
            if (other == triangle) continue
            for (j in 0 until 3) {
                if (id(other, j) != b || id(other, (j + 1) % 3) != a) continue
                if (longest(other) != j || normal(triangle).dot(normal(other)) < 0.999f) return own
                return intArrayOf(
                    corner(triangle, (k + 1) % 3), corner(triangle, (k + 2) % 3),
                    corner(triangle, k), corner(other, (j + 2) % 3)
                )
            }
        }
        return own
    }

    internal fun visible(mesh: MeshData, world: List<Vec3>, eye: Vec3, point: Vec3): Boolean {
        val toPoint = point - eye
        val length = toPoint.length()
        if (length < 1e-6f) return true
        val hit = nearestTriangle(mesh, world, eye, toPoint / length) ?: return true
        return hit.second >= length * 0.999f
    }

    /** Nearest triangle hit by the ray (either side), with its distance. */
    private fun nearestTriangle(mesh: MeshData, world: List<Vec3>, origin: Vec3, direction: Vec3): Pair<Int, Float>? {
        var best = -1
        var bestT = Float.MAX_VALUE
        val dx = direction.x
        val dy = direction.y
        val dz = direction.z
        // Plain floats: this runs over every triangle for every candidate of a tap.
        for (t in 0 until mesh.triangleCount) {
            val a = world[mesh.indices[t * 3]]
            val b = world[mesh.indices[t * 3 + 1]]
            val c = world[mesh.indices[t * 3 + 2]]
            val e1x = b.x - a.x
            val e1y = b.y - a.y
            val e1z = b.z - a.z
            val e2x = c.x - a.x
            val e2y = c.y - a.y
            val e2z = c.z - a.z
            val px = dy * e2z - dz * e2y
            val py = dz * e2x - dx * e2z
            val pz = dx * e2y - dy * e2x
            val det = e1x * px + e1y * py + e1z * pz
            if (abs(det) < 1e-12f) continue
            val inv = 1f / det
            val sx = origin.x - a.x
            val sy = origin.y - a.y
            val sz = origin.z - a.z
            val u = (sx * px + sy * py + sz * pz) * inv
            if (u < -1e-5f || u > 1.00001f) continue
            val qx = sy * e1z - sz * e1y
            val qy = sz * e1x - sx * e1z
            val qz = sx * e1y - sy * e1x
            val v = (dx * qx + dy * qy + dz * qz) * inv
            if (v < -1e-5f || u + v > 1.00001f) continue
            val distance = (e2x * qx + e2y * qy + e2z * qz) * inv
            if (distance > 1e-5f && distance < bestT) {
                bestT = distance
                best = t
            }
        }
        return if (best < 0) null else best to bestT
    }
}
