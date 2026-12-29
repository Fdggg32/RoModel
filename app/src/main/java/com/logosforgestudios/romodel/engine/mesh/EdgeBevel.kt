package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import kotlin.math.acos
import kotlin.math.sin

/**
 * Bevels chosen edges with a rounded profile of `segments` strips. Faces are the quads and
 * triangles [LoopCut] infers. The older [MeshOperations.bevelMesh] stays as it was.
 */
object EdgeBevel {

    /** Faces meeting at more than this angle (30 degrees) count as a sharp edge. */
    private const val SHARP_DOT = 0.866f

    /**
     * [edges] are render vertex pairs; empty means every sharp edge. [widthFraction] is relative to
     * the shortest bevelled edge. Returns null if the bevel cannot be built cleanly.
     */
    fun bevel(mesh: MeshData, edges: List<Pair<Int, Int>>, segments: Int, widthFraction: Float = 0.15f): MeshData? {
        if (!widthFraction.isFinite() || segments !in 1..12 || mesh.triangleCount == 0) return null
        if (edges.any { it.first !in 0 until mesh.vertexCount || it.second !in 0 until mesh.vertexCount }) return null
        return Builder(mesh, segments).run(edges, widthFraction)
    }

    private class Builder(val mesh: MeshData, val segments: Int) {
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        val faces = LoopCut.faces(mesh, topology)
        fun id(v: Int) = topology.vertexOf(v)
        fun position(v: Int) = ElementEditing.position(mesh.vertices, v)
        fun key(a: Int, b: Int): Long = (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()

        /** Position of every topological vertex. */
        val original = arrayOfNulls<Vec3>(topology.vertexCount).also { points ->
            for (v in 0 until mesh.vertexCount) if (points[id(v)] == null) points[id(v)] = position(v)
        }

        fun faceNormal(face: LoopCut.Face): Vec3 {
            var sum = Vec3.ZERO
            for (i in face.corners.indices) {
                sum += position(face.corners[i]).cross(position(face.corners[(i + 1) % face.corners.size]))
            }
            return sum.normalized()
        }

        // New vertices. A "spot" is a position; several render vertices can share one.
        val spots = ArrayList<Vec3>()
        val owner = HashMap<Int, Int>()
        val spotOf = ArrayList<Int>()
        val blends = ArrayList<Map<Int, Float>>()
        val normals = ArrayList<Vec3?>()

        fun spot(point: Vec3, vertex: Int): Int {
            spots.add(point)
            val id = topology.vertexCount + spots.size - 1
            owner[id] = vertex
            return id
        }

        fun vertex(spot: Int, blend: Map<Int, Float>, normal: Vec3?): Int {
            spotOf.add(spot)
            blends.add(blend)
            normals.add(normal)
            return mesh.vertexCount + spotOf.size - 1
        }

        fun spotAt(v: Int) = if (v < mesh.vertexCount) id(v) else spotOf[v - mesh.vertexCount]
        fun pointAt(v: Int) = if (v < mesh.vertexCount) position(v) else spots[spotAt(v) - topology.vertexCount]
        fun blendOf(v: Int) = if (v < mesh.vertexCount) mapOf(v to 1f) else blends[v - mesh.vertexCount]

        fun mix(a: Map<Int, Float>, b: Map<Int, Float>, t: Float): Map<Int, Float> {
            val result = LinkedHashMap<Int, Float>()
            for ((v, w) in a) result.merge(v, w * (1f - t), Float::plus)
            for ((v, w) in b) result.merge(v, w * t, Float::plus)
            return result
        }

        fun run(picked: List<Pair<Int, Int>>, widthFraction: Float): MeshData? {
            val around = HashMap<Long, MutableList<LoopCut.Face>>()
            for (face in faces) {
                val c = face.corners
                for (i in c.indices) around.getOrPut(key(id(c[i]), id(c[(i + 1) % c.size]))) { ArrayList(2) }.add(face)
            }
            val bevelled: Set<Long> = if (picked.isEmpty()) {
                around.filterValues { it.size == 2 && faceNormal(it[0]).dot(faceNormal(it[1])) < SHARP_DOT }.keys
            } else {
                // Quad diagonals and open borders are not edges that can be bevelled.
                val keys = picked.mapTo(LinkedHashSet()) { key(id(it.first), id(it.second)) }
                if (keys.any { around[it]?.size != 2 }) return null
                keys
            }
            if (bevelled.isEmpty()) return null

            fun lengthOf(edge: Long) =
                (original[(edge shr 32).toInt()]!! - original[edge.toInt()]!!).length()
            val width = bevelled.minOf { lengthOf(it) } * widthFraction.coerceIn(0.01f, 0.4f)
            val touched = bevelled.flatMapTo(HashSet()) { listOf((it shr 32).toInt(), it.toInt()) }

            // How far to slide along an unbevelled edge next to a bevelled one.
            val slides = HashMap<Pair<Int, Long>, MutableList<Float>>()
            for (face in faces) {
                val c = face.corners
                val n = c.size
                for (i in 0 until n) {
                    val v = id(c[i])
                    if (v !in touched) continue
                    val before = id(c[(i + n - 1) % n])
                    val after = id(c[(i + 1) % n])
                    val entering = key(before, v) in bevelled
                    val leaving = key(v, after) in bevelled
                    if (entering == leaving) continue
                    val other = if (entering) after else before
                    val along = original[other]!! - original[v]!!
                    val edge = original[if (entering) before else after]!! - original[v]!!
                    val sine = along.normalized().cross(edge.normalized()).length()
                    if (sine < 0.05f) return null
                    slides.getOrPut(v to key(v, other)) { ArrayList(2) }
                        .add((width / sine).coerceAtMost(along.length() * 0.45f))
                }
            }
            val slideSpot = HashMap<Pair<Int, Long>, Pair<Int, Float>>() // spot and fraction of the edge
            for ((at, values) in slides) {
                val (v, edge) = at
                val other = if ((edge shr 32).toInt() == v) edge.toInt() else (edge shr 32).toInt()
                val along = original[other]!! - original[v]!!
                val t = values.sum() / values.size / along.length()
                slideSpot[at] = spot(original[v]!! + along * t, v) to t
            }

            // Every face corner at a touched vertex becomes one or two new vertices.
            val corners = faces.map { face ->
                val c = face.corners
                val n = c.size
                val normal = faceNormal(face)
                Array(n) { i ->
                    val here = c[i]
                    val v = id(here)
                    if (v !in touched) return@Array listOf(here)
                    val before = c[(i + n - 1) % n]
                    val after = c[(i + 1) % n]
                    val entering = key(id(before), v) in bevelled
                    val leaving = key(v, id(after)) in bevelled
                    val own = mesh.normals.takeIf { it.size > here * 3 + 2 }
                        ?.let { ElementEditing.position(it, here) } ?: normal

                    fun slid(towards: Int): Int {
                        val (spot, t) = slideSpot[v to key(v, id(towards))] ?: return here
                        return vertex(spot, mix(mapOf(here to 1f), mapOf(towards to 1f), t), own)
                    }

                    when {
                        entering && leaving -> {
                            val first = position(before) - position(here)
                            val second = position(after) - position(here)
                            val sine = first.normalized().cross(second.normalized()).length()
                            val offset: Vec3
                            val blend: Map<Int, Float>
                            if (sine < 0.05f) {
                                offset = normal.cross(second.normalized()) * width
                                blend = mapOf(here to 1f)
                            } else {
                                val s = (width / sine).coerceAtMost(minOf(first.length(), second.length()) * 0.45f)
                                // A reflex corner offsets the other way.
                                val sign = if (second.cross(first).dot(normal) >= 0f) 1f else -1f
                                offset = (first.normalized() + second.normalized()) * (s * sign)
                                val a = sign * s / first.length()
                                val b = sign * s / second.length()
                                blend = mapOf(here to 1f - a - b, before to a, after to b)
                            }
                            listOf(vertex(spot(position(here) + offset, v), blend, own))
                        }
                        entering -> listOf(slid(after))
                        leaving -> listOf(slid(before))
                        else -> listOf(slid(before), slid(after)).distinctBy { spotAt(it) }
                    }
                }
            }

            // Rounded cross-section at both ends of every bevelled edge, then the strip between.
            val triangles = ArrayList<IntArray>()
            val rounded = ArrayList<IntArray>() // triangles whose new vertices get smooth normals
            val profiles = HashMap<Pair<Int, Set<Int>>, IntArray>()
            for (edge in bevelled) {
                val (left, right) = around.getValue(edge)
                val l = left.corners
                val i = l.indices.first { key(id(l[it]), id(l[(it + 1) % l.size])) == edge }
                val u = id(l[i])
                val v = id(l[(i + 1) % l.size])
                fun side(face: LoopCut.Face, vertex: Int, other: Int): Int {
                    val f = faces.indexOf(face)
                    val at = face.corners.indices.first { id(face.corners[it]) == vertex }
                    val next = id(face.corners[(at + 1) % face.corners.size])
                    val list = corners[f][at]
                    // The vertex on the side of the bevelled edge.
                    return if (next == other) list.last() else list.first()
                }

                fun profile(vertex: Int, other: Int): IntArray {
                    val a = side(left, vertex, other)
                    val b = side(right, vertex, other)
                    val pa = pointAt(a)
                    val pb = pointAt(b)
                    val line = (original[other]!! - original[vertex]!!).normalized()
                    val control = original[vertex]!! + line * ((pa + pb) * 0.5f - original[vertex]!!).dot(line)
                    val angle = acos((pa - control).normalized().dot((pb - control).normalized()).coerceIn(-1f, 1f))
                    val weight = sin(angle / 2f)
                    val result = IntArray(segments + 1)
                    result[0] = a
                    result[segments] = b
                    // Two bevels running straight through a vertex share one cross-section.
                    val ends = vertex to setOf(spotAt(a), spotAt(b))
                    val shared = profiles[ends]
                    for (k in 1 until segments) {
                        val s = k.toFloat() / segments
                        if (shared != null) {
                            val j = if (spotAt(shared[0]) == spotAt(a)) k else segments - k
                            result[k] = vertex(spotAt(shared[j]), mix(blendOf(a), blendOf(b), s), null)
                            continue
                        }
                        val wa = (1f - s) * (1f - s)
                        val wc = 2f * s * (1f - s) * weight
                        val wb = s * s
                        val point = (pa * wa + control * wc + pb * wb) / (wa + wc + wb)
                        result[k] = vertex(spot(point, vertex), mix(blendOf(a), blendOf(b), s), null)
                    }
                    if (shared == null) profiles[ends] = result
                    return result
                }

                val atU = profile(u, v)
                val atV = profile(v, u)
                for (k in 0 until segments) {
                    rounded.add(intArrayOf(atV[k], atU[k], atU[k + 1]))
                    rounded.add(intArrayOf(atV[k], atU[k + 1], atV[k + 1]))
                }
            }

            // The faces themselves.
            faces.forEachIndexed { f, face ->
                val changed = face.corners.indices.any { corners[f][it] != listOf(face.corners[it]) }
                if (!changed) {
                    for (t in face.triangles) triangles.add(IntArray(3) { mesh.indices[t * 3 + it] })
                    return@forEachIndexed
                }
                val polygon = ArrayList<Int>()
                face.corners.indices.forEach { i ->
                    val list = corners[f][i]
                    polygon.add(list.first())
                    if (list.size == 2) {
                        // Where a single bevel ends, this face follows its round profile.
                        val v = id(face.corners[i])
                        val profile = profiles[v to setOf(spotAt(list[0]), spotAt(list[1]))]
                        if (profile != null) {
                            val inner = profile.copyOfRange(1, segments).toList()
                            polygon.addAll(if (spotAt(profile[0]) == spotAt(list[0])) inner else inner.reversed())
                        }
                        polygon.add(list.last())
                    }
                }
                val ears = MergeDissolve.triangulate(polygon.map { pointAt(it) }) ?: return null
                for (ear in ears) triangles.add(IntArray(3) { polygon[ear[it]] })
            }

            // Fill the holes left at the bevelled vertices. Border vertices stay open.
            val borders = topology.boundaryLoops().flatMapTo(HashSet()) { loop -> loop.map { topology.origin(it) } }
            val half = HashMap<Pair<Int, Int>, IntArray>()
            for (t in triangles + rounded) for (k in 0 until 3) {
                half[spotAt(t[k]) to spotAt(t[(k + 1) % 3])] = intArrayOf(t[k], t[(k + 1) % 3])
            }
            val open = HashMap<Int, IntArray>() // spot to the unmatched edge ending there
            for ((ends, edge) in half) {
                val (a, b) = ends
                val v = owner[a] ?: a
                if (v !in touched || v in borders || (owner[b] ?: b) != v) continue
                if ((b to a) !in half && open.put(b, edge) != null) return null
            }
            val done = HashSet<Int>()
            for (start in open.keys.toList()) {
                if (start in done) continue
                val loop = ArrayList<Int>() // against the open edges, so the fill winds correctly
                var at = start
                while (done.add(at)) {
                    val edge = open[at] ?: return null
                    loop.add(edge[1])
                    at = spotAt(edge[0])
                }
                if (at != start || loop.size < 3) return null
                fill(loop, owner[start] ?: start, around, rounded)
            }

            return assemble(triangles, rounded)
        }

        /** Closes one corner: flat for a chamfer, otherwise domed like the sphere the faces touch. */
        fun fill(loop: List<Int>, v: Int, around: Map<Long, List<LoopCut.Face>>, out: MutableList<IntArray>) {
            val n = loop.size
            if (n == 3 && segments == 1) {
                out.add(intArrayOf(loop[0], loop[1], loop[2]))
                return
            }
            var centre = Vec3.ZERO
            var blend: Map<Int, Float> = emptyMap()
            for ((i, w) in loop.withIndex()) {
                centre += pointAt(w)
                blend = mix(blend, blendOf(w), 1f / (i + 1))
            }
            centre = centre / n.toFloat()

            // Least squares sphere touching the adjacent faces where the loop meets them.
            val touching = loop.mapNotNull { w ->
                val normal = if (w < mesh.vertexCount) null else normals[w - mesh.vertexCount]
                normal?.let { pointAt(w) to it }
            }
            var sphere: Pair<Vec3, Float>? = null
            if (segments > 1 && touching.size >= 3) {
                var p = Vec3.ZERO
                var m = Vec3.ZERO
                for ((point, normal) in touching) {
                    p += point
                    m += normal
                }
                p = p / touching.size.toFloat()
                m = m / touching.size.toFloat()
                var top = 0f
                var bottom = 0f
                for ((point, normal) in touching) {
                    top += (point - p).dot(normal - m)
                    bottom += (normal - m).lengthSquared()
                }
                if (bottom > 1e-6f) sphere = (p - m * (top / bottom)) to (top / bottom)
            }
            fun dome(point: Vec3): Vec3 {
                val (middle, radius) = sphere ?: return point
                val from = point - middle
                return if (from.length() < 1e-6f) point else middle + from.normalized() * radius
            }

            val apex = dome(centre)
            val rings = if (sphere == null) 1 else maxOf(1, segments / 2)
            var outer = loop.toIntArray()
            for (ring in 1 until rings) {
                val s = ring.toFloat() / rings
                val inner = IntArray(n) { i ->
                    val point = dome(pointAt(loop[i]) * (1f - s) + apex * s)
                    vertex(spot(point, v), mix(blendOf(loop[i]), blend, s), null)
                }
                for (i in 0 until n) {
                    val j = (i + 1) % n
                    out.add(intArrayOf(outer[i], outer[j], inner[j]))
                    out.add(intArrayOf(outer[i], inner[j], inner[i]))
                }
                outer = inner
            }
            val top = vertex(spot(apex, v), blend, null)
            for (i in 0 until n) out.add(intArrayOf(outer[i], outer[(i + 1) % n], top))
        }

        fun assemble(flat: List<IntArray>, rounded: List<IntArray>): MeshData? {
            fun normalOf(t: IntArray) = (pointAt(t[1]) - pointAt(t[0])).cross(pointAt(t[2]) - pointAt(t[0]))
            val smooth = HashMap<Int, Vec3>()
            for (t in rounded) {
                val n = normalOf(t)
                for (v in t) smooth[spotAt(v)] = (smooth[spotAt(v)] ?: Vec3.ZERO) + n
            }
            val triangles = ArrayList(flat)
            for (t in rounded) {
                if (segments > 1) {
                    triangles.add(t)
                    continue
                }
                // A chamfer is flat shaded.
                val n = normalOf(t).normalized()
                triangles.add(IntArray(3) { vertex(spotAt(t[it]), blendOf(t[it]), n) })
            }

            val old = mesh.vertexCount
            val count = old + spotOf.size
            fun grow(data: FloatArray, stride: Int) = FloatArray(count * stride) {
                val v = it / stride
                val c = it % stride
                if (v < old) {
                    data.getOrElse(it) { 0f }
                } else {
                    var sum = 0f
                    for ((from, w) in blends[v - old]) sum += data.getOrElse(from * stride + c) { 0f } * w
                    sum
                }
            }
            val vertices = grow(mesh.vertices, 3)
            val grownNormals = grow(mesh.normals, 3)
            val weights = LinkedHashMap(mesh.weights)
            for (v in old until count) {
                val p = pointAt(v)
                val n = normals[v - old] ?: (smooth[spotAt(v)] ?: Vec3.UP).normalized()
                for (c in 0 until 3) {
                    vertices[v * 3 + c] = floatArrayOf(p.x, p.y, p.z)[c]
                    grownNormals[v * 3 + c] = floatArrayOf(n.x, n.y, n.z)[c]
                }
                val total = LinkedHashMap<String, Float>()
                for ((from, share) in blends[v - old]) {
                    for (w in mesh.weights[from].orEmpty()) total.merge(w.boneId, w.weight * share, Float::plus)
                }
                val sum = total.values.sum()
                if (sum > 1e-6f) weights[v] = total.map { VertexWeight(it.key, it.value / sum) }
            }
            val extended = mesh.copy(
                vertices = vertices,
                normals = grownNormals,
                uvs = grow(mesh.uvs, 2),
                vertexColors = mesh.vertexColors?.let { grow(it, it.size / old) },
                weights = weights
            )
            val result = MergeDissolve.finish(mesh, extended, triangles, emptySet()) ?: return null
            val after = HalfEdgeMesh.fromMeshData(result)
            if (after.degenerateTriangleCount > topology.degenerateTriangleCount) return null
            if (topology.isClosedManifold && !after.isClosedManifold) return null
            return result
        }
    }
}
