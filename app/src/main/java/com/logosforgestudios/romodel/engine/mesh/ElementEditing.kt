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
    ): MeshElement? =
        pick(mesh, kind, world, tapX, tapY, radiusPx, eye, rayDirection, PickCache(), project)

    /** At most one welded mesh per viewport. Drop it as soon as its source leaves the scene. */
    internal class PickCache {
        @Volatile private var last: PickIndex? = null

        fun index(mesh: MeshData): PickIndex = last?.takeIf { it.mesh === mesh }
            ?: PickIndex(mesh).also { last = it }

        fun retain(scene: com.logosforgestudios.romodel.engine.scene.StudioScene) {
            val index = last ?: return
            if (scene.nodes.none { it.mesh === index.mesh }) last = null
        }
    }

    internal class PickIndex(val mesh: MeshData) {
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        val first = IntArray(topology.vertexCount) { -1 }
        val next = IntArray(mesh.vertexCount)

        init {
            for (v in mesh.vertexCount - 1 downTo 0) {
                val group = topology.vertexOf(v)
                next[v] = first[group]
                first[group] = v
            }
        }
    }

    internal fun pick(
        mesh: MeshData,
        kind: ElementKind,
        world: List<Vec3>,
        tapX: Float,
        tapY: Float,
        radiusPx: Float,
        eye: Vec3,
        rayDirection: Vec3,
        cache: PickCache,
        project: (Vec3) -> Pair<Float, Float>?
    ): MeshElement? {
        if (mesh.triangleCount == 0) return null
        val index = cache.index(mesh)
        val topology = index.topology
        fun element(vararg corners: Int): MeshElement {
            val selected = LinkedHashSet<Int>()
            for (corner in corners) {
                var v = index.first[topology.vertexOf(corner)]
                while (v >= 0) {
                    selected.add(v)
                    v = index.next[v]
                }
            }
            return MeshElement(kind, corners.toList(), selected)
        }

        return when (kind) {
            ElementKind.FACE -> {
                val hit = nearestTriangle(mesh, world, eye, rayDirection) ?: return null
                element(*faceAround(mesh, topology, world, hit.first))
            }
            ElementKind.VERTEX -> {
                val candidates = ArrayList<Pair<Float, Int>>()
                for (v in index.first) {
                    if (v < 0) continue
                    val p = project(world[v]) ?: continue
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
        val moved = mesh.copy(vertices = vertices)
        // Only normals next to the edit change, so custom normals elsewhere survive.
        val normals = mesh.normals.copyOf()
        val recomputed = moved.recomputeNormals().normals
        for (t in 0 until mesh.triangleCount) {
            val corners = IntArray(3) { mesh.indices[t * 3 + it] }
            if (corners.none { it in indices }) continue
            for (v in corners) for (c in 0 until 3) normals[v * 3 + c] = recomputed[v * 3 + c]
        }
        return moved.copy(normals = normals)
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
        for (other in 0 until mesh.triangleCount) {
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
    internal fun nearestTriangle(mesh: MeshData, world: List<Vec3>, origin: Vec3, direction: Vec3): Pair<Int, Float>? {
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
