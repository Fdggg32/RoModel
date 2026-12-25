package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.MaterialData
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import java.util.UUID
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object PrimitiveGenerator {

    private const val TWO_PI = (PI * 2.0).toFloat()

    private class MeshBuilder(initialVerts: Int = 64, initialIndices: Int = 128) {
        private var verts = FloatArray(initialVerts * 3)
        private var norms = FloatArray(initialVerts * 3)
        private var uvs = FloatArray(initialVerts * 2)
        private var inds = IntArray(initialIndices)
        var vertexCount = 0
            private set
        var indexCount = 0
            private set

        fun addVertex(
            x: Float, y: Float, z: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float
        ): Int {
            val idx = vertexCount
            if ((idx + 1) * 3 > verts.size) {
                val newCap = max(verts.size * 2, (idx + 16) * 3)
                verts = verts.copyOf(newCap)
                norms = norms.copyOf(newCap)
            }
            if ((idx + 1) * 2 > uvs.size) {
                uvs = uvs.copyOf(max(uvs.size * 2, (idx + 16) * 2))
            }
            val p3 = idx * 3
            verts[p3] = x; verts[p3 + 1] = y; verts[p3 + 2] = z
            norms[p3] = nx; norms[p3 + 1] = ny; norms[p3 + 2] = nz
            val p2 = idx * 2
            uvs[p2] = u; uvs[p2 + 1] = v
            vertexCount++
            return idx
        }

        fun addTriangle(a: Int, b: Int, c: Int) {
            if (indexCount + 3 > inds.size) {
                inds = inds.copyOf(max(inds.size * 2, indexCount + 48))
            }
            inds[indexCount++] = a
            inds[indexCount++] = b
            inds[indexCount++] = c
        }

        fun addQuad(a: Int, b: Int, c: Int, d: Int) {
            addTriangle(a, b, c)
            addTriangle(a, c, d)
        }

        fun build(): MeshData = MeshData(
            vertices = verts.copyOf(vertexCount * 3),
            normals = norms.copyOf(vertexCount * 3),
            uvs = uvs.copyOf(vertexCount * 2),
            indices = inds.copyOf(indexCount)
        )
    }

    fun createCube(size: Float = 1.0f): MeshData = createBox(size, size, size)

    fun createBox(width: Float, height: Float, depth: Float): MeshData {
        val hx = width * 0.5f
        val hy = height * 0.5f
        val hz = depth * 0.5f
        val b = MeshBuilder(24, 36)

        fun face(
            p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
            nx: Float, ny: Float, nz: Float
        ) {
            val i0 = b.addVertex(p0[0], p0[1], p0[2], nx, ny, nz, 0f, 0f)
            val i1 = b.addVertex(p1[0], p1[1], p1[2], nx, ny, nz, 1f, 0f)
            val i2 = b.addVertex(p2[0], p2[1], p2[2], nx, ny, nz, 1f, 1f)
            val i3 = b.addVertex(p3[0], p3[1], p3[2], nx, ny, nz, 0f, 1f)
            b.addQuad(i0, i1, i2, i3)
        }

        // +Z Front
        face(floatArrayOf(-hx, -hy, hz), floatArrayOf(hx, -hy, hz), floatArrayOf(hx, hy, hz), floatArrayOf(-hx, hy, hz), 0f, 0f, 1f)
        // -Z Back
        face(floatArrayOf(hx, -hy, -hz), floatArrayOf(-hx, -hy, -hz), floatArrayOf(-hx, hy, -hz), floatArrayOf(hx, hy, -hz), 0f, 0f, -1f)
        // +X Right
        face(floatArrayOf(hx, -hy, hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, hy, -hz), floatArrayOf(hx, hy, hz), 1f, 0f, 0f)
        // -X Left
        face(floatArrayOf(-hx, -hy, -hz), floatArrayOf(-hx, -hy, hz), floatArrayOf(-hx, hy, hz), floatArrayOf(-hx, hy, -hz), -1f, 0f, 0f)
        // +Y Top
        face(floatArrayOf(-hx, hy, hz), floatArrayOf(hx, hy, hz), floatArrayOf(hx, hy, -hz), floatArrayOf(-hx, hy, -hz), 0f, 1f, 0f)
        // -Y Bottom
        face(floatArrayOf(-hx, -hy, -hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, -hy, hz), floatArrayOf(-hx, -hy, hz), 0f, -1f, 0f)

        return b.build()
    }

    fun createBeveledBox(
        width: Float,
        height: Float,
        depth: Float,
        bevel: Float = 0.025f
    ): MeshData {
        val hx = width * 0.5f
        val hy = height * 0.5f
        val hz = depth * 0.5f
        val r = min(bevel, min(hx, min(hy, hz)) * 0.45f)
        if (r <= 1e-5f) return createBox(width, height, depth)

        val ix = hx - r
        val iy = hy - r
        val iz = hz - r

        // 2-step bevel on each side + 1 flat center span = 5 intervals (6 grid lines per axis)
        fun axisGrid(h: Float, ih: Float): FloatArray = floatArrayOf(
            -h,
            -ih - (h - ih) * 0.5f,
            -ih,
            ih,
            ih + (h - ih) * 0.5f,
            h
        )

        val gx = axisGrid(hx, ix)
        val gy = axisGrid(hy, iy)
        val gz = axisGrid(hz, iz)
        val steps = gx.size // 6
        val b = MeshBuilder(6 * steps * steps, 6 * (steps - 1) * (steps - 1) * 6)

        fun addBeveledFace(
            fixedAxis: Int, // 0=X, 1=Y, 2=Z
            fixedSign: Float,
            uAxis: Int,
            uSign: Float,
            vAxis: Int,
            vSign: Float
        ) {
            val baseIdx = b.vertexCount
            val grids = arrayOf(gx, gy, gz)
            val fixedVal = grids[fixedAxis][if (fixedSign > 0f) steps - 1 else 0]
            val p = FloatArray(3)
            for (iv in 0 until steps) {
                val vRaw = grids[vAxis][if (vSign > 0f) iv else steps - 1 - iv]
                val vTex = iv.toFloat() / (steps - 1)
                for (iu in 0 until steps) {
                    val uRaw = grids[uAxis][if (uSign > 0f) iu else steps - 1 - iu]
                    val uTex = iu.toFloat() / (steps - 1)
                    p[fixedAxis] = fixedVal
                    p[uAxis] = uRaw
                    p[vAxis] = vRaw

                    val cx = p[0].coerceIn(-ix, ix)
                    val cy = p[1].coerceIn(-iy, iy)
                    val cz = p[2].coerceIn(-iz, iz)
                    val dx = p[0] - cx
                    val dy = p[1] - cy
                    val dz = p[2] - cz
                    val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
                    val nx = dx / len
                    val ny = dy / len
                    val nz = dz / len
                    b.addVertex(
                        cx + nx * r,
                        cy + ny * r,
                        cz + nz * r,
                        nx,
                        ny,
                        nz,
                        uTex,
                        vTex
                    )
                }
            }
            for (iv in 0 until steps - 1) {
                for (iu in 0 until steps - 1) {
                    val i0 = baseIdx + iv * steps + iu
                    val i1 = i0 + 1
                    val i2 = i0 + steps + 1
                    val i3 = i0 + steps
                    b.addQuad(i0, i1, i2, i3)
                }
            }
        }

        // +Z (u=+X, v=+Y), -Z (u=-X, v=+Y)
        addBeveledFace(2, 1f, 0, 1f, 1, 1f)
        addBeveledFace(2, -1f, 0, -1f, 1, 1f)
        // +X (u=-Z, v=+Y), -X (u=+Z, v=+Y)
        addBeveledFace(0, 1f, 2, -1f, 1, 1f)
        addBeveledFace(0, -1f, 2, 1f, 1, 1f)
        // +Y (u=+X, v=-Z), -Y (u=+X, v=+Z)
        addBeveledFace(1, 1f, 0, 1f, 2, -1f)
        addBeveledFace(1, -1f, 0, 1f, 2, 1f)

        return b.build()
    }

    fun createR6HeadMesh(
        diameter: Float = 1.25f * 0.35f,
        height: Float = 1.2f * 0.35f,
        segments: Int = 24
    ): MeshData {
        val segs = max(8, segments)
        val radius = diameter * 0.5f
        val halfH = height * 0.5f
        val bevel = min(radius * 0.32f, halfH * 0.45f)
        val innerR = radius - bevel
        val cylHalfH = halfH - bevel
        val bevelRings = 5

        // Profile rings from top (+Y) to bottom (-Y): (y, ringRadius, ny, nr)
        val profile = ArrayList<FloatArray>(bevelRings * 2 + 4)
        // Top center
        profile.add(floatArrayOf(halfH, 0f, 1f, 0f))
        // Top bevel dome: phi from 0 to pi/2
        for (i in 0..bevelRings) {
            val phi = (i.toDouble() / bevelRings) * (PI * 0.5)
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()
            profile.add(floatArrayOf(cylHalfH + bevel * cosPhi, innerR + bevel * sinPhi, cosPhi, sinPhi))
        }
        // Bottom bevel dome: phi from pi/2 to pi
        for (i in 0..bevelRings) {
            val phi = (PI * 0.5) + (i.toDouble() / bevelRings) * (PI * 0.5)
            val sinPhi = sin(phi).toFloat()
            val cosPhi = cos(phi).toFloat()
            profile.add(floatArrayOf(-cylHalfH + bevel * cosPhi, innerR + bevel * sinPhi, cosPhi, sinPhi))
        }
        // Bottom center
        profile.add(floatArrayOf(-halfH, 0f, -1f, 0f))

        val b = MeshBuilder(profile.size * (segs + 1), (profile.size - 1) * segs * 6)
        for (ring in profile) {
            val y = ring[0]
            val ringR = ring[1]
            val ny = ring[2]
            val nr = ring[3]
            val v = (y + halfH) / max(height, 1e-6f)
            for (s in 0..segs) {
                val u = s.toFloat() / segs
                // Wrap seam angle cleanly to 0.0 so u=0 and u=1 share identical positions & unit normals
                val theta = if (s == segs) 0.0 else (s.toDouble() / segs) * (PI * 2.0)
                val ct = cos(theta).toFloat()
                val st = sin(theta).toFloat()
                var nx = nr * ct
                var nY = ny
                var nz = nr * st
                val nLen = sqrt(nx * nx + nY * nY + nz * nz).coerceAtLeast(1e-6f)
                nx /= nLen
                nY /= nLen
                nz /= nLen
                b.addVertex(ringR * ct, y, ringR * st, nx, nY, nz, u, v)
            }
        }

        val stride = segs + 1
        for (r in 0 until profile.size - 1) {
            for (s in 0 until segs) {
                val a = r * stride + s
                val bIdx = a + 1
                val c = (r + 1) * stride + s
                val d = c + 1
                if (r != 0) b.addTriangle(a, bIdx, c)
                if (r != profile.size - 2) b.addTriangle(bIdx, d, c)
            }
        }
        return b.build()
    }

    fun createUVSphere(radius: Float = 0.5f, segments: Int = 24, rings: Int = 16): MeshData {
        val segs = max(3, segments)
        val rgs = max(2, rings)
        val b = MeshBuilder((rgs + 1) * (segs + 1), rgs * segs * 6)

        for (r in 0..rgs) {
            val v = r.toFloat() / rgs
            val phi = when (r) {
                0 -> 0.0
                rgs -> PI
                else -> (r.toDouble() / rgs) * PI
            }
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)
            for (s in 0..segs) {
                val u = s.toFloat() / segs
                // Wrap seam angle to exact 0.0 so u=0 and u=1 have identical smooth unit normals
                val theta = if (s == segs) 0.0 else (s.toDouble() / segs) * (PI * 2.0)
                var nx = (sinPhi * cos(theta)).toFloat()
                var ny = cosPhi.toFloat()
                var nz = (sinPhi * sin(theta)).toFloat()
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= nLen
                ny /= nLen
                nz /= nLen
                b.addVertex(nx * radius, ny * radius, nz * radius, nx, ny, nz, u, 1f - v)
            }
        }

        val stride = segs + 1
        for (r in 0 until rgs) {
            for (s in 0 until segs) {
                val a = r * stride + s
                val bIdx = a + 1
                val c = (r + 1) * stride + s
                val d = c + 1
                if (r != 0) b.addTriangle(a, bIdx, c)
                if (r != rgs - 1) b.addTriangle(bIdx, d, c)
            }
        }
        return b.build()
    }

    fun createIcoSphere(radius: Float = 0.5f, subdivisions: Int = 2): MeshData {
        val subs = subdivisions.coerceIn(0, 5)
        val t = (1.0f + sqrt(5.0f)) * 0.5f
        val positions = ArrayList<FloatArray>(12)

        fun addUnit(x: Float, y: Float, z: Float): Int {
            val len = sqrt(x * x + y * y + z * z)
            val inv = if (len > 1e-8f) 1f / len else 1f
            positions.add(floatArrayOf(x * inv, y * inv, z * inv))
            return positions.size - 1
        }

        addUnit(-1f, t, 0f); addUnit(1f, t, 0f); addUnit(-1f, -t, 0f); addUnit(1f, -t, 0f)
        addUnit(0f, -1f, t); addUnit(0f, 1f, t); addUnit(0f, -1f, -t); addUnit(0f, 1f, -t)
        addUnit(t, 0f, -1f); addUnit(t, 0f, 1f); addUnit(-t, 0f, -1f); addUnit(-t, 0f, 1f)

        var faces = listOf(
            intArrayOf(0, 11, 5), intArrayOf(0, 5, 1), intArrayOf(0, 1, 7), intArrayOf(0, 7, 10), intArrayOf(0, 10, 11),
            intArrayOf(1, 5, 9), intArrayOf(5, 11, 4), intArrayOf(11, 10, 2), intArrayOf(10, 7, 6), intArrayOf(7, 1, 8),
            intArrayOf(3, 9, 4), intArrayOf(3, 4, 2), intArrayOf(3, 2, 6), intArrayOf(3, 6, 8), intArrayOf(3, 8, 9),
            intArrayOf(4, 9, 5), intArrayOf(2, 4, 11), intArrayOf(6, 2, 10), intArrayOf(8, 6, 7), intArrayOf(9, 8, 1)
        )

        repeat(subs) {
            val midCache = HashMap<Long, Int>()
            fun midpoint(a: Int, bIdx: Int): Int {
                val lo = min(a, bIdx).toLong()
                val hi = max(a, bIdx).toLong()
                val key = (lo shl 32) or hi
                return midCache.getOrPut(key) {
                    val pa = positions[a]
                    val pb = positions[bIdx]
                    addUnit((pa[0] + pb[0]) * 0.5f, (pa[1] + pb[1]) * 0.5f, (pa[2] + pb[2]) * 0.5f)
                }
            }

            val next = ArrayList<IntArray>(faces.size * 4)
            for (f in faces) {
                val a = f[0]; val bIdx = f[1]; val c = f[2]
                val ab = midpoint(a, bIdx)
                val bc = midpoint(bIdx, c)
                val ca = midpoint(c, a)
                next.add(intArrayOf(a, ab, ca))
                next.add(intArrayOf(bIdx, bc, ab))
                next.add(intArrayOf(c, ca, bc))
                next.add(intArrayOf(ab, bc, ca))
            }
            faces = next
        }

        val b = MeshBuilder(positions.size, faces.size * 3)
        for (p in positions) {
            val nx = p[0]; val ny = p[1]; val nz = p[2]
            val u = 0.5f + atan2(nz, nx) / TWO_PI
            val v = 0.5f - asin(ny.coerceIn(-1f, 1f)) / PI.toFloat()
            b.addVertex(nx * radius, ny * radius, nz * radius, nx, ny, nz, u, v)
        }
        for (f in faces) {
            b.addTriangle(f[0], f[1], f[2])
        }
        return b.build()
    }

    fun createCylinder(
        radius: Float = 0.5f,
        height: Float = 1.0f,
        segments: Int = 24,
        capped: Boolean = true
    ): MeshData {
        val segs = max(3, segments)
        val halfH = height * 0.5f
        val b = MeshBuilder((segs + 1) * 4 + 2, segs * 12)

        // Side wall (analytic smooth normals; seam wrapped to exact 0.0 at s == segs)
        val sideStart = b.vertexCount
        for (s in 0..segs) {
            val u = s.toFloat() / segs
            val theta = if (s == segs) 0.0 else (s.toDouble() / segs) * (PI * 2.0)
            var nx = cos(theta).toFloat()
            var nz = sin(theta).toFloat()
            val nLen = sqrt(nx * nx + nz * nz).coerceAtLeast(1e-6f)
            nx /= nLen
            nz /= nLen
            val x = nx * radius
            val z = nz * radius
            b.addVertex(x, -halfH, z, nx, 0f, nz, u, 0f)
            b.addVertex(x, halfH, z, nx, 0f, nz, u, 1f)
        }
        for (s in 0 until segs) {
            val i0 = sideStart + s * 2
            val i1 = i0 + 1
            val i2 = i0 + 2
            val i3 = i0 + 3
            // Outward CCW winding matching analytic outward side normals
            b.addTriangle(i0, i1, i3)
            b.addTriangle(i0, i3, i2)
        }

        if (capped) {
            // Top cap (+Y)
            val topCenter = b.addVertex(0f, halfH, 0f, 0f, 1f, 0f, 0.5f, 0.5f)
            val topRingStart = b.vertexCount
            for (s in 0..segs) {
                val theta = if (s == segs) 0.0 else (s.toDouble() / segs) * (PI * 2.0)
                val cx = cos(theta).toFloat()
                val cz = sin(theta).toFloat()
                b.addVertex(cx * radius, halfH, cz * radius, 0f, 1f, 0f, 0.5f + cx * 0.5f, 0.5f + cz * 0.5f)
            }
            for (s in 0 until segs) {
                b.addTriangle(topCenter, topRingStart + s + 1, topRingStart + s)
            }

            // Bottom cap (-Y)
            val botCenter = b.addVertex(0f, -halfH, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
            val botRingStart = b.vertexCount
            for (s in 0..segs) {
                val theta = if (s == segs) 0.0 else (s.toDouble() / segs) * (PI * 2.0)
                val cx = cos(theta).toFloat()
                val cz = sin(theta).toFloat()
                b.addVertex(cx * radius, -halfH, cz * radius, 0f, -1f, 0f, 0.5f + cx * 0.5f, 0.5f + cz * 0.5f)
            }
            for (s in 0 until segs) {
                b.addTriangle(botCenter, botRingStart + s, botRingStart + s + 1)
            }
        }
        return b.build()
    }

    fun createCone(
        radius: Float = 0.5f,
        height: Float = 1.0f,
        segments: Int = 24,
        capped: Boolean = true
    ): MeshData {
        val segs = max(3, segments)
        val halfH = height * 0.5f
        val slopeLen = sqrt(radius * radius + height * height).coerceAtLeast(1e-6f)
        val slopeY = radius / slopeLen
        val slopeR = height / slopeLen
        val b = MeshBuilder(segs * 4 + 4, segs * 6)

        for (s in 0 until segs) {
            val u0 = s.toFloat() / segs
            val u1 = (s + 1).toFloat() / segs
            val t0 = u0 * TWO_PI
            val t1 = u1 * TWO_PI
            val tm = (t0 + t1) * 0.5f

            val c0 = cos(t0); val s0 = sin(t0)
            val c1 = cos(t1); val s1 = sin(t1)
            val cm = cos(tm); val sm = sin(tm)

            val apex = b.addVertex(0f, halfH, 0f, cm * slopeR, slopeY, sm * slopeR, (u0 + u1) * 0.5f, 1f)
            val v0 = b.addVertex(c0 * radius, -halfH, s0 * radius, c0 * slopeR, slopeY, s0 * slopeR, u0, 0f)
            val v1 = b.addVertex(c1 * radius, -halfH, s1 * radius, c1 * slopeR, slopeY, s1 * slopeR, u1, 0f)
            b.addTriangle(apex, v1, v0)
        }

        if (capped) {
            val botCenter = b.addVertex(0f, -halfH, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
            val ringStart = b.vertexCount
            for (s in 0..segs) {
                val theta = (s.toFloat() / segs) * TWO_PI
                val cx = cos(theta); val cz = sin(theta)
                b.addVertex(cx * radius, -halfH, cz * radius, 0f, -1f, 0f, 0.5f + cx * 0.5f, 0.5f + cz * 0.5f)
            }
            for (s in 0 until segs) {
                b.addTriangle(botCenter, ringStart + s, ringStart + s + 1)
            }
        }
        return b.build()
    }

    fun createTorus(
        majorRadius: Float = 0.5f,
        minorRadius: Float = 0.2f,
        majorSegments: Int = 32,
        minorSegments: Int = 16
    ): MeshData {
        val majSeg = max(3, majorSegments)
        val minSeg = max(3, minorSegments)
        val b = MeshBuilder((majSeg + 1) * (minSeg + 1), majSeg * minSeg * 6)

        for (i in 0..majSeg) {
            val u = i.toFloat() / majSeg
            // Wrap seam angles cleanly to 0.0 so u=0/u=1 and v=0/v=1 share identical smooth unit normals
            val phi = if (i == majSeg) 0.0 else (i.toDouble() / majSeg) * (PI * 2.0)
            val cosPhi = cos(phi)
            val sinPhi = sin(phi)

            for (j in 0..minSeg) {
                val v = j.toFloat() / minSeg
                val theta = if (j == minSeg) 0.0 else (j.toDouble() / minSeg) * (PI * 2.0)
                val cosTheta = cos(theta)
                val sinTheta = sin(theta)

                val r = majorRadius + minorRadius * cosTheta
                val x = (r * cosPhi).toFloat()
                val y = (minorRadius * sinTheta).toFloat()
                val z = (r * sinPhi).toFloat()

                var nx = (cosTheta * cosPhi).toFloat()
                var ny = sinTheta.toFloat()
                var nz = (cosTheta * sinPhi).toFloat()
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
                nx /= nLen
                ny /= nLen
                nz /= nLen
                b.addVertex(x, y, z, nx, ny, nz, u, v)
            }
        }

        val stride = minSeg + 1
        for (i in 0 until majSeg) {
            for (j in 0 until minSeg) {
                val a = i * stride + j
                val bIdx = (i + 1) * stride + j
                val c = (i + 1) * stride + (j + 1)
                val d = i * stride + (j + 1)
                // Outward CCW winding matching analytic outward torus normals
                b.addQuad(a, d, c, bIdx)
            }
        }
        return b.build()
    }

    fun createPlane(
        width: Float = 2.0f,
        depth: Float = 2.0f,
        subdivisionsX: Int = 1,
        subdivisionsZ: Int = 1
    ): MeshData {
        val sx = max(1, subdivisionsX)
        val sz = max(1, subdivisionsZ)
        val b = MeshBuilder((sx + 1) * (sz + 1), sx * sz * 6)

        for (iz in 0..sz) {
            val v = iz.toFloat() / sz
            val z = (v - 0.5f) * depth
            for (ix in 0..sx) {
                val u = ix.toFloat() / sx
                val x = (u - 0.5f) * width
                b.addVertex(x, 0f, z, 0f, 1f, 0f, u, v)
            }
        }

        val stride = sx + 1
        for (iz in 0 until sz) {
            for (ix in 0 until sx) {
                val a = iz * stride + ix
                val bIdx = a + 1
                val c = (iz + 1) * stride + ix
                val d = c + 1
                b.addTriangle(a, c, bIdx)
                b.addTriangle(bIdx, c, d)
            }
        }
        return b.build()
    }

    fun createCapsule(
        radius: Float = 0.35f,
        height: Float = 1.4f,
        segments: Int = 24,
        hemisphereRings: Int = 8
    ): MeshData {
        val segs = max(4, segments)
        val hemi = max(2, hemisphereRings)
        val cylHeight = max(0f, height - 2f * radius)
        val halfCyl = cylHeight * 0.5f
        val totalHeight = cylHeight + 2f * radius
        val totalRings = hemi * 2 + 1
        val b = MeshBuilder((totalRings + 1) * (segs + 1), totalRings * segs * 6)

        val ringData = ArrayList<Triple<Float, Float, Float>>(totalRings + 1)
        // Top hemisphere (phi from 0 to pi/2)
        for (r in 0..hemi) {
            val phi = (r.toFloat() / hemi) * (PI.toFloat() * 0.5f)
            val y = halfCyl + radius * cos(phi)
            val ringR = radius * sin(phi)
            val ny = cos(phi)
            ringData.add(Triple(y, ringR, ny))
        }
        // Bottom hemisphere (phi from pi/2 to pi)
        for (r in 0..hemi) {
            val phi = (PI.toFloat() * 0.5f) + (r.toFloat() / hemi) * (PI.toFloat() * 0.5f)
            val y = -halfCyl + radius * cos(phi)
            val ringR = radius * sin(phi)
            val ny = cos(phi)
            ringData.add(Triple(y, ringR, ny))
        }

        for (ring in ringData) {
            val y = ring.first
            val ringR = ring.second
            val ny = ring.third
            val sinPhi = sqrt(max(0f, 1f - ny * ny))
            val v = (y + totalHeight * 0.5f) / max(totalHeight, 1e-6f)
            for (s in 0..segs) {
                val u = s.toFloat() / segs
                val theta = u * TWO_PI
                val ct = cos(theta)
                val st = sin(theta)
                b.addVertex(ringR * ct, y, ringR * st, sinPhi * ct, ny, sinPhi * st, u, v)
            }
        }

        val stride = segs + 1
        for (r in 0 until ringData.size - 1) {
            for (s in 0 until segs) {
                val a = r * stride + s
                val bIdx = a + 1
                val c = (r + 1) * stride + s
                val d = c + 1
                b.addTriangle(a, bIdx, c)
                b.addTriangle(bIdx, d, c)
            }
        }
        return b.build()
    }

    fun createPyramid(baseSize: Float = 1.0f, height: Float = 1.0f): MeshData {
        val h = baseSize * 0.5f
        val halfY = height * 0.5f
        val apex = floatArrayOf(0f, halfY, 0f)
        val c0 = floatArrayOf(-h, -halfY, h)
        val c1 = floatArrayOf(h, -halfY, h)
        val c2 = floatArrayOf(h, -halfY, -h)
        val c3 = floatArrayOf(-h, -halfY, -h)

        val b = MeshBuilder(16, 18)

        fun addTriFace(p0: FloatArray, p1: FloatArray, p2: FloatArray) {
            val e1x = p1[0] - p0[0]; val e1y = p1[1] - p0[1]; val e1z = p1[2] - p0[2]
            val e2x = p2[0] - p0[0]; val e2y = p2[1] - p0[1]; val e2z = p2[2] - p0[2]
            var nx = e1y * e2z - e1z * e2y
            var ny = e1z * e2x - e1x * e2z
            var nz = e1x * e2y - e1y * e2x
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
            nx /= len; ny /= len; nz /= len
            val i0 = b.addVertex(p0[0], p0[1], p0[2], nx, ny, nz, 0f, 0f)
            val i1 = b.addVertex(p1[0], p1[1], p1[2], nx, ny, nz, 1f, 0f)
            val i2 = b.addVertex(p2[0], p2[1], p2[2], nx, ny, nz, 0.5f, 1f)
            b.addTriangle(i0, i1, i2)
        }

        addTriFace(c0, c1, apex)
        addTriFace(c1, c2, apex)
        addTriFace(c2, c3, apex)
        addTriFace(c3, c0, apex)

        // Base (-Y)
        val b0 = b.addVertex(c3[0], c3[1], c3[2], 0f, -1f, 0f, 0f, 0f)
        val b1 = b.addVertex(c2[0], c2[1], c2[2], 0f, -1f, 0f, 1f, 0f)
        val b2 = b.addVertex(c1[0], c1[1], c1[2], 0f, -1f, 0f, 1f, 1f)
        val b3 = b.addVertex(c0[0], c0[1], c0[2], 0f, -1f, 0f, 0f, 1f)
        b.addQuad(b0, b1, b2, b3)

        return b.build()
    }

    fun createTerrainGrid(
        rows: Int = 32,
        cols: Int = 32,
        size: Float = 10.0f,
        seed: Long = 42L,
        heightScale: Float = 1.5f
    ): MeshData {
        val rCount = max(2, rows)
        val cCount = max(2, cols)
        val b = MeshBuilder((rCount + 1) * (cCount + 1), rCount * cCount * 6)

        for (r in 0..rCount) {
            val v = r.toFloat() / rCount
            val z = (v - 0.5f) * size
            for (c in 0..cCount) {
                val u = c.toFloat() / cCount
                val x = (u - 0.5f) * size
                val h = fbm2D(u * 4.0f, v * 4.0f, seed) * heightScale
                b.addVertex(x, h, z, 0f, 1f, 0f, u, v)
            }
        }

        val stride = cCount + 1
        for (r in 0 until rCount) {
            for (c in 0 until cCount) {
                val a = r * stride + c
                val bIdx = a + 1
                val cIdx = (r + 1) * stride + c
                val d = cIdx + 1
                b.addTriangle(a, cIdx, bIdx)
                b.addTriangle(bIdx, cIdx, d)
            }
        }
        return b.build().recomputeNormals()
    }

    // -------------------------------------------------------------------------
    // Custom Parts Procedural Generators
    // -------------------------------------------------------------------------

    private fun addFlatQuad(
        b: MeshBuilder,
        p0: FloatArray,
        p1: FloatArray,
        p2: FloatArray,
        p3: FloatArray,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f
    ) {
        val e1x = p1[0] - p0[0]; val e1y = p1[1] - p0[1]; val e1z = p1[2] - p0[2]
        val e2x = p2[0] - p0[0]; val e2y = p2[1] - p0[1]; val e2z = p2[2] - p0[2]
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= len; ny /= len; nz /= len
        val i0 = b.addVertex(p0[0], p0[1], p0[2], nx, ny, nz, u0, v0)
        val i1 = b.addVertex(p1[0], p1[1], p1[2], nx, ny, nz, u1, v0)
        val i2 = b.addVertex(p2[0], p2[1], p2[2], nx, ny, nz, u1, v1)
        val i3 = b.addVertex(p3[0], p3[1], p3[2], nx, ny, nz, u0, v1)
        b.addQuad(i0, i1, i2, i3)
    }

    private fun addFlatTri(
        b: MeshBuilder,
        p0: FloatArray,
        p1: FloatArray,
        p2: FloatArray,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 0f,
        u2: Float = 0.5f,
        v2: Float = 1f
    ) {
        val e1x = p1[0] - p0[0]; val e1y = p1[1] - p0[1]; val e1z = p1[2] - p0[2]
        val e2x = p2[0] - p0[0]; val e2y = p2[1] - p0[1]; val e2z = p2[2] - p0[2]
        var nx = e1y * e2z - e1z * e2y
        var ny = e1z * e2x - e1x * e2z
        var nz = e1x * e2y - e1y * e2x
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= len; ny /= len; nz /= len
        val i0 = b.addVertex(p0[0], p0[1], p0[2], nx, ny, nz, u0, v0)
        val i1 = b.addVertex(p1[0], p1[1], p1[2], nx, ny, nz, u1, v1)
        val i2 = b.addVertex(p2[0], p2[1], p2[2], nx, ny, nz, u2, v2)
        b.addTriangle(i0, i1, i2)
    }

    private fun addAxisBox(
        b: MeshBuilder,
        minX: Float,
        minY: Float,
        minZ: Float,
        maxX: Float,
        maxY: Float,
        maxZ: Float
    ) {
        // +Z Front
        addFlatQuad(b, floatArrayOf(minX, minY, maxZ), floatArrayOf(maxX, minY, maxZ), floatArrayOf(maxX, maxY, maxZ), floatArrayOf(minX, maxY, maxZ))
        // -Z Back
        addFlatQuad(b, floatArrayOf(maxX, minY, minZ), floatArrayOf(minX, minY, minZ), floatArrayOf(minX, maxY, minZ), floatArrayOf(maxX, maxY, minZ))
        // +X Right
        addFlatQuad(b, floatArrayOf(maxX, minY, maxZ), floatArrayOf(maxX, minY, minZ), floatArrayOf(maxX, maxY, minZ), floatArrayOf(maxX, maxY, maxZ))
        // -X Left
        addFlatQuad(b, floatArrayOf(minX, minY, minZ), floatArrayOf(minX, minY, maxZ), floatArrayOf(minX, maxY, maxZ), floatArrayOf(minX, maxY, minZ))
        // +Y Top
        addFlatQuad(b, floatArrayOf(minX, maxY, maxZ), floatArrayOf(maxX, maxY, maxZ), floatArrayOf(maxX, maxY, minZ), floatArrayOf(minX, maxY, minZ))
        // -Y Bottom
        addFlatQuad(b, floatArrayOf(minX, minY, minZ), floatArrayOf(maxX, minY, minZ), floatArrayOf(maxX, minY, maxZ), floatArrayOf(minX, minY, maxZ))
    }

    private fun scaleMeshNonUniform(mesh: MeshData, sx: Float, sy: Float, sz: Float): MeshData {
        val safeX = sx.coerceAtLeast(1e-4f)
        val safeY = sy.coerceAtLeast(1e-4f)
        val safeZ = sz.coerceAtLeast(1e-4f)
        val verts = mesh.vertices.copyOf()
        val norms = mesh.normals.copyOf()
        val invX = 1f / safeX
        val invY = 1f / safeY
        val invZ = 1f / safeZ
        var i = 0
        while (i + 2 < verts.size) {
            verts[i] *= safeX
            verts[i + 1] *= safeY
            verts[i + 2] *= safeZ

            val nx = norms[i] * invX
            val ny = norms[i + 1] * invY
            val nz = norms[i + 2] * invZ
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                val invLen = 1f / len
                norms[i] = nx * invLen
                norms[i + 1] = ny * invLen
                norms[i + 2] = nz * invLen
            }
            i += 3
        }
        return mesh.copy(vertices = verts, normals = norms)
    }

    fun createWedge(width: Float = 1.4f, height: Float = 1.0f, depth: Float = 1.4f): MeshData {
        val hx = width.coerceAtLeast(0.05f) * 0.5f
        val hy = height.coerceAtLeast(0.05f) * 0.5f
        val hz = depth.coerceAtLeast(0.05f) * 0.5f
        val b = MeshBuilder(18, 24)

        val fbl = floatArrayOf(-hx, -hy, hz)
        val fbr = floatArrayOf(hx, -hy, hz)
        val bbl = floatArrayOf(-hx, -hy, -hz)
        val bbr = floatArrayOf(hx, -hy, -hz)
        val btl = floatArrayOf(-hx, hy, -hz)
        val btr = floatArrayOf(hx, hy, -hz)

        // Bottom (-Y)
        addFlatQuad(b, bbl, bbr, fbr, fbl)
        // Back (-Z)
        addFlatQuad(b, bbr, bbl, btl, btr)
        // Sloped ramp (+Y, +Z)
        addFlatQuad(b, fbl, fbr, btr, btl)
        // Right side (+X)
        addFlatTri(b, fbr, bbr, btr, 0f, 0f, 1f, 0f, 1f, 1f)
        // Left side (-X)
        addFlatTri(b, bbl, fbl, btl, 0f, 0f, 1f, 0f, 0f, 1f)

        return b.build()
    }

    fun createCornerWedge(width: Float = 1.4f, height: Float = 1.0f, depth: Float = 1.4f): MeshData {
        val hx = width.coerceAtLeast(0.05f) * 0.5f
        val hy = height.coerceAtLeast(0.05f) * 0.5f
        val hz = depth.coerceAtLeast(0.05f) * 0.5f
        val b = MeshBuilder(16, 18)

        val b0 = floatArrayOf(-hx, -hy, -hz)
        val b1 = floatArrayOf(hx, -hy, -hz)
        val b2 = floatArrayOf(hx, -hy, hz)
        val b3 = floatArrayOf(-hx, -hy, hz)
        val top = floatArrayOf(hx, hy, -hz)

        // Base (-Y)
        addFlatQuad(b, b0, b1, b2, b3)
        // Back vertical face (-Z)
        addFlatTri(b, b1, b0, top, 0f, 0f, 1f, 0f, 0f, 1f)
        // Right vertical face (+X)
        addFlatTri(b, b2, b1, top, 0f, 0f, 1f, 0f, 1f, 1f)
        // Front sloped face (+Z, +Y)
        addFlatTri(b, b3, b2, top, 0f, 0f, 1f, 0f, 1f, 1f)
        // Left sloped face (-X, +Y)
        addFlatTri(b, b0, b3, top, 0f, 0f, 1f, 0f, 0f, 1f)

        return b.build()
    }

    fun createArch(
        width: Float = 2.0f,
        height: Float = 2.0f,
        depth: Float = 0.6f,
        thickness: Float = 0.35f,
        segments: Int = 14
    ): MeshData {
        val w = width.coerceAtLeast(0.2f)
        val h = height.coerceAtLeast(0.2f)
        val d = depth.coerceAtLeast(0.05f)
        val segs = max(4, segments)

        val outerRx = w * 0.5f
        val outerRy = min(outerRx, h)
        val t = thickness.coerceIn(0.04f, min(outerRx * 0.85f, outerRy * 0.85f))
        val innerRx = (outerRx - t).coerceAtLeast(0.04f)
        val innerRy = (outerRy - t).coerceAtLeast(0.04f)
        val hy = h * 0.5f
        val hz = d * 0.5f
        val springY = hy - outerRy
        val hasPillars = (springY - (-hy)) > 1e-4f

        val outerPts = ArrayList<FloatArray>(segs + 3)
        val innerPts = ArrayList<FloatArray>(segs + 3)

        if (hasPillars) {
            outerPts.add(floatArrayOf(outerRx, -hy))
            innerPts.add(floatArrayOf(innerRx, -hy))
        }
        for (i in 0..segs) {
            val theta = (i.toFloat() / segs) * PI.toFloat()
            val c = cos(theta)
            val s = sin(theta)
            outerPts.add(floatArrayOf(c * outerRx, springY + s * outerRy))
            innerPts.add(floatArrayOf(c * innerRx, springY + s * innerRy))
        }
        if (hasPillars) {
            outerPts.add(floatArrayOf(-outerRx, -hy))
            innerPts.add(floatArrayOf(-innerRx, -hy))
        }

        val count = outerPts.size - 1
        val b = MeshBuilder(count * 16 + 8, count * 24 + 12)

        for (k in 0 until count) {
            val u0 = k.toFloat() / count
            val u1 = (k + 1).toFloat() / count
            val o0 = outerPts[k]
            val o1 = outerPts[k + 1]
            val i0 = innerPts[k]
            val i1 = innerPts[k + 1]

            val o0f = floatArrayOf(o0[0], o0[1], hz)
            val o1f = floatArrayOf(o1[0], o1[1], hz)
            val i0f = floatArrayOf(i0[0], i0[1], hz)
            val i1f = floatArrayOf(i1[0], i1[1], hz)

            val o0b = floatArrayOf(o0[0], o0[1], -hz)
            val o1b = floatArrayOf(o1[0], o1[1], -hz)
            val i0b = floatArrayOf(i0[0], i0[1], -hz)
            val i1b = floatArrayOf(i1[0], i1[1], -hz)

            // Front (+Z)
            addFlatQuad(b, i0f, o0f, o1f, i1f, u0, 0f, u1, 1f)
            // Back (-Z)
            addFlatQuad(b, o0b, i0b, i1b, o1b, u0, 0f, u1, 1f)
            // Outer rim
            addFlatQuad(b, o0f, o0b, o1b, o1f, u0, 0f, u1, 1f)
            // Inner rim
            addFlatQuad(b, i0b, i0f, i1f, i1b, u0, 0f, u1, 1f)
        }

        // Right foot bottom cap (-Y)
        val fO = outerPts.first()
        val fI = innerPts.first()
        addFlatQuad(
            b,
            floatArrayOf(fI[0], fI[1], -hz),
            floatArrayOf(fO[0], fO[1], -hz),
            floatArrayOf(fO[0], fO[1], hz),
            floatArrayOf(fI[0], fI[1], hz)
        )

        // Left foot bottom cap (-Y)
        val lO = outerPts.last()
        val lI = innerPts.last()
        addFlatQuad(
            b,
            floatArrayOf(lO[0], lO[1], -hz),
            floatArrayOf(lI[0], lI[1], -hz),
            floatArrayOf(lI[0], lI[1], hz),
            floatArrayOf(lO[0], lO[1], hz)
        )

        return b.build()
    }

    fun createStairs(
        width: Float = 1.6f,
        height: Float = 1.4f,
        depth: Float = 2.0f,
        steps: Int = 6
    ): MeshData {
        val w = width.coerceAtLeast(0.1f)
        val h = height.coerceAtLeast(0.1f)
        val d = depth.coerceAtLeast(0.1f)
        val n = steps.coerceIn(2, 32)
        val hx = w * 0.5f
        val hy = h * 0.5f
        val hz = d * 0.5f
        val stepH = h / n
        val stepD = d / n

        val b = MeshBuilder(n * 24, n * 36)
        for (i in 0 until n) {
            val topY = -hy + (i + 1) * stepH
            val maxZ = hz - i * stepD
            val minZ = hz - (i + 1) * stepD
            addAxisBox(b, -hx, -hy, minZ, hx, topY, maxZ)
        }
        return b.build()
    }

    fun createPipe(
        outerRadius: Float = 0.6f,
        innerRadius: Float = 0.4f,
        height: Float = 1.6f,
        segments: Int = 24
    ): MeshData {
        val segs = max(6, segments)
        val rOut = outerRadius.coerceAtLeast(0.05f)
        val rIn = innerRadius.coerceIn(0.01f, rOut * 0.94f)
        val halfH = height.coerceAtLeast(0.05f) * 0.5f
        val b = MeshBuilder((segs + 1) * 8, segs * 24)

        // Outer wall (outward CCW)
        val outerStart = b.vertexCount
        for (s in 0..segs) {
            val u = s.toFloat() / segs
            val theta = u * TWO_PI
            val cx = cos(theta)
            val cz = sin(theta)
            b.addVertex(cx * rOut, -halfH, cz * rOut, cx, 0f, cz, u, 0f)
            b.addVertex(cx * rOut, halfH, cz * rOut, cx, 0f, cz, u, 1f)
        }
        for (s in 0 until segs) {
            val i0 = outerStart + s * 2
            val i1 = i0 + 1
            val i2 = i0 + 2
            val i3 = i0 + 3
            b.addTriangle(i0, i1, i3)
            b.addTriangle(i0, i3, i2)
        }

        // Inner wall (inward-facing toward bore center)
        val innerStart = b.vertexCount
        for (s in 0..segs) {
            val u = s.toFloat() / segs
            val theta = u * TWO_PI
            val cx = cos(theta)
            val cz = sin(theta)
            b.addVertex(cx * rIn, -halfH, cz * rIn, -cx, 0f, -cz, u, 0f)
            b.addVertex(cx * rIn, halfH, cz * rIn, -cx, 0f, -cz, u, 1f)
        }
        for (s in 0 until segs) {
            val i0 = innerStart + s * 2
            val i1 = i0 + 1
            val i2 = i0 + 2
            val i3 = i0 + 3
            b.addTriangle(i0, i2, i3)
            b.addTriangle(i0, i3, i1)
        }

        // Top annular cap (+Y)
        val topStart = b.vertexCount
        for (s in 0..segs) {
            val u = s.toFloat() / segs
            val theta = u * TWO_PI
            val cx = cos(theta)
            val cz = sin(theta)
            b.addVertex(cx * rIn, halfH, cz * rIn, 0f, 1f, 0f, u, 0f)
            b.addVertex(cx * rOut, halfH, cz * rOut, 0f, 1f, 0f, u, 1f)
        }
        for (s in 0 until segs) {
            val in0 = topStart + s * 2
            val out0 = in0 + 1
            val in1 = in0 + 2
            val out1 = in0 + 3
            b.addQuad(in0, in1, out1, out0)
        }

        // Bottom annular cap (-Y)
        val botStart = b.vertexCount
        for (s in 0..segs) {
            val u = s.toFloat() / segs
            val theta = u * TWO_PI
            val cx = cos(theta)
            val cz = sin(theta)
            b.addVertex(cx * rIn, -halfH, cz * rIn, 0f, -1f, 0f, u, 0f)
            b.addVertex(cx * rOut, -halfH, cz * rOut, 0f, -1f, 0f, u, 1f)
        }
        for (s in 0 until segs) {
            val in0 = botStart + s * 2
            val out0 = in0 + 1
            val in1 = in0 + 2
            val out1 = in0 + 3
            b.addQuad(in0, out0, out1, in1)
        }

        return b.build()
    }

    fun createGear(radius: Float = 0.8f, thickness: Float = 0.25f, teeth: Int = 12): MeshData {
        val toothCount = teeth.coerceIn(5, 48)
        val outerR = radius.coerceAtLeast(0.1f)
        val rootR = outerR * 0.78f
        val boreR = outerR * 0.28f
        val halfT = thickness.coerceAtLeast(0.02f) * 0.5f

        val totalSteps = toothCount * 4
        val ox = FloatArray(totalSteps)
        val oz = FloatArray(totalSteps)
        val bx = FloatArray(totalSteps)
        val bz = FloatArray(totalSteps)

        val da = TWO_PI / toothCount
        for (t in 0 until toothCount) {
            val baseAngle = t * da
            val angles = floatArrayOf(
                baseAngle,
                baseAngle + da * 0.18f,
                baseAngle + da * 0.52f,
                baseAngle + da * 0.70f
            )
            val radii = floatArrayOf(rootR, outerR, outerR, rootR)
            for (sub in 0 until 4) {
                val idx = t * 4 + sub
                val a = angles[sub]
                val c = cos(a)
                val s = sin(a)
                ox[idx] = c * radii[sub]
                oz[idx] = s * radii[sub]
                bx[idx] = c * boreR
                bz[idx] = s * boreR
            }
        }

        val b = MeshBuilder(totalSteps * 16, totalSteps * 24)
        for (i in 0 until totalSteps) {
            val next = (i + 1) % totalSteps
            val u0 = i.toFloat() / totalSteps
            val u1 = (i + 1).toFloat() / totalSteps

            val o0Bot = floatArrayOf(ox[i], -halfT, oz[i])
            val o0Top = floatArrayOf(ox[i], halfT, oz[i])
            val o1Bot = floatArrayOf(ox[next], -halfT, oz[next])
            val o1Top = floatArrayOf(ox[next], halfT, oz[next])

            val b0Bot = floatArrayOf(bx[i], -halfT, bz[i])
            val b0Top = floatArrayOf(bx[i], halfT, bz[i])
            val b1Bot = floatArrayOf(bx[next], -halfT, bz[next])
            val b1Top = floatArrayOf(bx[next], halfT, bz[next])

            // Top face (+Y)
            addFlatQuad(b, b0Top, b1Top, o1Top, o0Top, u0, 0f, u1, 1f)
            // Bottom face (-Y)
            addFlatQuad(b, b0Bot, o0Bot, o1Bot, b1Bot, u0, 0f, u1, 1f)
            // Outer tooth rim
            addFlatQuad(b, o0Bot, o0Top, o1Top, o1Bot, u0, 0f, u1, 1f)
            // Inner bore rim
            addFlatQuad(b, b0Bot, b1Bot, b1Top, b0Top, u0, 0f, u1, 1f)
        }

        return b.build()
    }

    fun createHollowBox(
        width: Float = 1.6f,
        height: Float = 1.4f,
        depth: Float = 1.6f,
        wallThickness: Float = 0.16f
    ): MeshData {
        val w = width.coerceAtLeast(0.15f)
        val h = height.coerceAtLeast(0.15f)
        val d = depth.coerceAtLeast(0.15f)
        val hx = w * 0.5f
        val hy = h * 0.5f
        val hz = d * 0.5f
        val t = wallThickness.coerceIn(0.02f, min(min(hx, hy), hz) * 0.8f)

        val b = MeshBuilder(120, 180)
        // Floor (-Y)
        addAxisBox(b, -hx, -hy, -hz, hx, -hy + t, hz)
        // Ceiling (+Y)
        addAxisBox(b, -hx, hy - t, -hz, hx, hy, hz)
        // Back wall (-Z)
        addAxisBox(b, -hx, -hy + t, -hz, hx, hy - t, -hz + t)
        // Left wall (-X)
        addAxisBox(b, -hx, -hy + t, -hz + t, -hx + t, hy - t, hz)
        // Right wall (+X)
        addAxisBox(b, hx - t, -hy + t, -hz + t, hx, hy - t, hz)

        return b.build()
    }

    fun createCustomPart(
        shape: String,
        width: Float = 1.4f,
        height: Float = 1.2f,
        depth: Float = 1.4f,
        segments: Int = 16,
        wallThickness: Float = 0.2f
    ): MeshData {
        val w = width.coerceAtLeast(0.05f)
        val h = height.coerceAtLeast(0.05f)
        val d = depth.coerceAtLeast(0.05f)
        val segs = segments.coerceIn(4, 64)
        val wt = wallThickness.coerceAtLeast(0.02f)

        return when (shape.trim().lowercase().replace(" ", "").replace("_", "")) {
            "box", "cube" -> createBox(w, h, d)
            "wedge" -> createWedge(w, h, d)
            "cornerwedge" -> createCornerWedge(w, h, d)
            "arch" -> createArch(width = w, height = h, depth = d, thickness = wt, segments = segs)
            "stairs" -> createStairs(width = w, height = h, depth = d, steps = segs.coerceIn(2, 24))
            "pipe" -> {
                val minSpan = min(w, d).coerceAtLeast(0.1f)
                val relWall = (wt / minSpan).coerceIn(0.05f, 0.44f)
                val unitPipe = createPipe(
                    outerRadius = 0.5f,
                    innerRadius = (0.5f - relWall).coerceAtLeast(0.06f),
                    height = 1.0f,
                    segments = segs
                )
                scaleMeshNonUniform(unitPipe, w, h, d)
            }
            "gear" -> {
                val unitGear = createGear(
                    radius = 0.5f,
                    thickness = 1.0f,
                    teeth = segs.coerceIn(5, 36)
                )
                scaleMeshNonUniform(unitGear, w, h, d)
            }
            "hollowbox" -> createHollowBox(width = w, height = h, depth = d, wallThickness = wt)
            "cylinder" -> {
                val unitCyl = createCylinder(radius = 0.5f, height = 1.0f, segments = segs)
                scaleMeshNonUniform(unitCyl, w, h, d)
            }
            "sphere" -> {
                val unitSphere = createUVSphere(radius = 0.5f, segments = segs, rings = max(8, segs / 2))
                scaleMeshNonUniform(unitSphere, w, h, d)
            }
            else -> createBox(w, h, d)
        }
    }

    private fun hash2D(ix: Int, iz: Int, seed: Long): Float {
        var n = ix.toLong() * 374761393L + iz.toLong() * 668265263L + seed * 1442695041L
        n = (n xor (n ushr 13)) * 1274126177L
        n = n xor (n ushr 16)
        return ((n and 0x7FFFFFFFL).toDouble() / 0x7FFFFFFFL.toDouble()).toFloat() * 2f - 1f
    }

    private fun valueNoise2D(x: Float, z: Float, seed: Long): Float {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fz = z - iz
        val ux = fx * fx * (3f - 2f * fx)
        val uz = fz * fz * (3f - 2f * fz)
        val v00 = hash2D(ix, iz, seed)
        val v10 = hash2D(ix + 1, iz, seed)
        val v01 = hash2D(ix, iz + 1, seed)
        val v11 = hash2D(ix + 1, iz + 1, seed)
        val nx0 = v00 + (v10 - v00) * ux
        val nx1 = v01 + (v11 - v01) * ux
        return nx0 + (nx1 - nx0) * uz
    }

    private fun fbm2D(x: Float, z: Float, seed: Long): Float {
        var total = 0f
        var amp = 0.55f
        var freq = 1.0f
        var norm = 0f
        for (oct in 0 until 4) {
            total += valueNoise2D(x * freq, z * freq, seed + oct * 97L) * amp
            norm += amp
            amp *= 0.5f
            freq *= 2.05f
        }
        return if (norm > 0f) total / norm else 0f
    }

    private fun bindMeshToBone(mesh: MeshData, boneId: String): MeshData {
        val singleWeight = listOf(VertexWeight(boneId = boneId, weight = 1.0f))
        val map = HashMap<Int, List<VertexWeight>>(mesh.vertexCount)
        for (i in 0 until mesh.vertexCount) {
            map[i] = singleWeight
        }
        return mesh.copy(weights = map)
    }

    private fun skinMaterial(name: String): MaterialData = MaterialData(
        name = name,
        baseColor = floatArrayOf(0.902f, 0.761f, 0.624f, 1.0f), // #E6C29F
        roughness = 0.58f,
        metallic = 0.0f
    )

    private fun torsoMaterial(name: String): MaterialData = MaterialData(
        name = name,
        baseColor = floatArrayOf(0.145f, 0.388f, 0.922f, 1.0f), // #2563EB
        roughness = 0.48f,
        metallic = 0.04f
    )

    private fun legMaterial(name: String): MaterialData = MaterialData(
        name = name,
        baseColor = floatArrayOf(0.169f, 0.227f, 0.306f, 1.0f), // #2B3A4E
        roughness = 0.56f,
        metallic = 0.04f
    )

    /**
     * Generates a full articulated R6 character hierarchy (root container + 7 bones + 6 body-part meshes)
     * with classic proportions (stud = 0.35m, feet at y = 0) and per-vertex skin weights.
     */
    fun createR6RigNodes(rigName: String = "R6Rig"): List<SceneNode> {
        val stud = 0.35f // 1 stud = 0.35m (~1.75m tall character)
        val nodes = ArrayList<SceneNode>(14)

        val rootContainerId = UUID.randomUUID().toString()
        nodes.add(
            SceneNode(
                id = rootContainerId,
                name = rigName,
                type = NodeType.EMPTY,
                parentId = null,
                transform = Transform(),
                metadata = mapOf("rigType" to "R6", "exportTarget" to "RuStudio", "studScale" to stud.toString())
            )
        )

        fun addBone(
            name: String,
            parentId: String,
            pos: Vec3,
            length: Float,
            tailOffset: Vec3,
            jointName: String
        ): String {
            val id = UUID.randomUUID().toString()
            nodes.add(
                SceneNode(
                    id = id,
                    name = name,
                    type = NodeType.BONE,
                    parentId = parentId,
                    transform = Transform(position = pos),
                    bone = BoneData(
                        length = length,
                        headOffset = Vec3.ZERO,
                        tailOffset = tailOffset,
                        restPosition = pos,
                        rigTag = "R6:$jointName"
                    ),
                    metadata = mapOf("rigType" to "R6", "jointName" to jointName)
                )
            )
            return id
        }

        fun addPartMesh(
            partName: String,
            boneId: String,
            sizeStuds: Vec3,
            localOffset: Vec3,
            material: MaterialData
        ) {
            val rawMesh = RigModels.r6(partName).mesh(stud)
            val weighted = bindMeshToBone(rawMesh, boneId)
            nodes.add(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = partName,
                    type = NodeType.MESH,
                    parentId = boneId,
                    transform = Transform(position = RigModels.r6(partName).offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),
                    mesh = weighted,
                    material = material,
                    metadata = mapOf(
                        "rigType" to "R6",
                        "rigPart" to partName,
                        "studSize" to "${sizeStuds.x},${sizeStuds.y},${sizeStuds.z}"
                    )
                )
            )
        }

        val hrpBoneId = addBone(
            name = "HumanoidRootPart",
            parentId = rootContainerId,
            pos = Vec3(0f, 3.0f * stud, 0f),
            length = 1.0f * stud,
            tailOffset = Vec3(0f, 1.0f * stud, 0f),
            jointName = "Root"
        )

        val torsoBoneId = addBone(
            name = "Torso_Bone",
            parentId = hrpBoneId,
            pos = Vec3.ZERO,
            length = 2.0f * stud,
            tailOffset = Vec3(0f, 1.0f * stud, 0f),
            jointName = "RootJoint"
        )
        addPartMesh("Torso", torsoBoneId, Vec3(2f, 2f, 1f), Vec3.ZERO, MaterialData(name = "R6_Torso", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val headBoneId = addBone(
            name = "Head_Bone",
            parentId = torsoBoneId,
            pos = Vec3(0f, 1.0f * stud, 0f),
            length = 1.2f * stud,
            tailOffset = Vec3(0f, 1.2f * stud, 0f),
            jointName = "Neck"
        )
        val headMesh = bindMeshToBone(
            RigModels.r6("Head").mesh(stud),
            headBoneId
        )
        nodes.add(
            SceneNode(
                id = UUID.randomUUID().toString(),
                name = "Head",
                type = NodeType.MESH,
                parentId = headBoneId,
                transform = Transform(position = RigModels.r6("Head").offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),
                mesh = headMesh,
                material = MaterialData(name = "R6_Head", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f),
                metadata = mapOf("rigType" to "R6", "rigPart" to "Head", "studSize" to "1.25,1.2,1.25")
            )
        )

        val rightArmBoneId = addBone(
            name = "RightArm_Bone",
            parentId = torsoBoneId,
            pos = Vec3(1.5f * stud, 0.5f * stud, 0f),
            length = 2.0f * stud,
            tailOffset = Vec3(0f, -1.5f * stud, 0f),
            jointName = "Right Shoulder"
        )
        addPartMesh("RightArm", rightArmBoneId, Vec3(1f, 2f, 1f), Vec3(0f, -0.5f * stud, 0f), MaterialData(name = "R6_RightArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val leftArmBoneId = addBone(
            name = "LeftArm_Bone",
            parentId = torsoBoneId,
            pos = Vec3(-1.5f * stud, 0.5f * stud, 0f),
            length = 2.0f * stud,
            tailOffset = Vec3(0f, -1.5f * stud, 0f),
            jointName = "Left Shoulder"
        )
        addPartMesh("LeftArm", leftArmBoneId, Vec3(1f, 2f, 1f), Vec3(0f, -0.5f * stud, 0f), MaterialData(name = "R6_LeftArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val rightLegBoneId = addBone(
            name = "RightLeg_Bone",
            parentId = torsoBoneId,
            pos = Vec3(0.5f * stud, -1.0f * stud, 0f),
            length = 2.0f * stud,
            tailOffset = Vec3(0f, -2.0f * stud, 0f),
            jointName = "Right Hip"
        )
        addPartMesh("RightLeg", rightLegBoneId, Vec3(1f, 2f, 1f), Vec3(0f, -1.0f * stud, 0f), MaterialData(name = "R6_RightLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val leftLegBoneId = addBone(
            name = "LeftLeg_Bone",
            parentId = torsoBoneId,
            pos = Vec3(-0.5f * stud, -1.0f * stud, 0f),
            length = 2.0f * stud,
            tailOffset = Vec3(0f, -2.0f * stud, 0f),
            jointName = "Left Hip"
        )
        addPartMesh("LeftLeg", leftLegBoneId, Vec3(1f, 2f, 1f), Vec3(0f, -1.0f * stud, 0f), MaterialData(name = "R6_LeftLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        return nodes
    }

    /**
     * Generates a full articulated 15-part R15 character hierarchy (root container + 16 bones + 15 body-part meshes)
     * with flush anatomical joints, feet resting cleanly at y = 0, and per-vertex skin weights.
     */
    fun createR15RigNodes(rigName: String = "R15Rig"): List<SceneNode> {
        val stud = 0.35f
        val nodes = ArrayList<SceneNode>(32)

        val rootContainerId = UUID.randomUUID().toString()
        nodes.add(
            SceneNode(
                id = rootContainerId,
                name = rigName,
                type = NodeType.EMPTY,
                parentId = null,
                transform = Transform(),
                metadata = mapOf("rigType" to "R15", "exportTarget" to "RuStudio", "studScale" to stud.toString())
            )
        )

        fun addBone(
            boneName: String,
            parentId: String,
            posStuds: Vec3,
            lengthStuds: Float,
            tailDir: Vec3,
            jointName: String
        ): String {
            val id = UUID.randomUUID().toString()
            val pos = Vec3(posStuds.x * stud, posStuds.y * stud, posStuds.z * stud)
            val tail = Vec3(tailDir.x * lengthStuds * stud, tailDir.y * lengthStuds * stud, tailDir.z * lengthStuds * stud)
            nodes.add(
                SceneNode(
                    id = id,
                    name = boneName,
                    type = NodeType.BONE,
                    parentId = parentId,
                    transform = Transform(position = pos),
                    bone = BoneData(
                        length = lengthStuds * stud,
                        headOffset = Vec3.ZERO,
                        tailOffset = tail,
                        restPosition = pos,
                        rigTag = "R15:$jointName"
                    ),
                    metadata = mapOf("rigType" to "R15", "jointName" to jointName)
                )
            )
            return id
        }

        fun addPart(
            partName: String,
            boneId: String,
            sizeStuds: Vec3,
            offsetStuds: Vec3,
            material: MaterialData,
            useR6Head: Boolean = false
        ) {
            val raw = RigModels.r15(partName).mesh(stud)
            val weighted = bindMeshToBone(raw, boneId)
            nodes.add(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = partName,
                    type = NodeType.MESH,
                    parentId = boneId,
                    transform = Transform(position = RigModels.r15(partName).offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),
                    mesh = weighted,
                    material = material,
                    metadata = mapOf(
                        "rigType" to "R15",
                        "rigPart" to partName,
                        "studSize" to "${sizeStuds.x},${sizeStuds.y},${sizeStuds.z}"
                    )
                )
            )
        }

        val hrpId = addBone("HumanoidRootPart", rootContainerId, Vec3(0f, 2.0f, 0f), 0.64f, Vec3(0f, 1f, 0f), "Root")

        // Spine (LowerTorso [2.36..3.00], UpperTorso [3.00..4.40], Head [4.40..5.60])
        val lowerTorsoId = addBone("LowerTorso_Bone", hrpId, Vec3(0f, 0f, 0f), 0.64f, Vec3(0f, 1f, 0f), "Root")
        addPart("LowerTorso", lowerTorsoId, Vec3(1.90f, 0.64f, 1.00f), Vec3(0f, 0.32f, 0f), MaterialData(name = "R15_LowerTorso", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val upperTorsoId = addBone("UpperTorso_Bone", lowerTorsoId, Vec3(0f, 0.45f, 0f), 1.40f, Vec3(0f, 1f, 0f), "Waist")
        addPart("UpperTorso", upperTorsoId, Vec3(2.00f, 1.40f, 1.05f), Vec3(0f, 0.70f, 0f), MaterialData(name = "R15_UpperTorso", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val headId = addBone("Head_Bone", upperTorsoId, Vec3(0f, 1.50f, 0f), 1.20f, Vec3(0f, 1f, 0f), "Neck")
        addPart("Head", headId, Vec3(1.25f, 1.20f, 1.25f), Vec3(0f, 0.60f, 0f), MaterialData(name = "R15_Head", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f), useR6Head = true)

        // Left Arm chain (Shoulder at top of UpperTorso, flush elbow & wrist)
        val lUpperArmId = addBone("LeftUpperArm_Bone", upperTorsoId, Vec3(-1.5f, 1.05f, 0f), 0.94f, Vec3(0f, -1f, 0f), "LeftShoulder")
        addPart("LeftUpperArm", lUpperArmId, Vec3(0.88f, 0.94f, 0.88f), Vec3(0f, -0.47f, 0f), MaterialData(name = "R15_LeftUpperArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val lLowerArmId = addBone("LeftLowerArm_Bone", lUpperArmId, Vec3(0f, -0.47f, 0f), 0.84f, Vec3(0f, -1f, 0f), "LeftElbow")
        addPart("LeftLowerArm", lLowerArmId, Vec3(0.82f, 0.84f, 0.82f), Vec3(0f, -0.42f, 0f), MaterialData(name = "R15_LeftLowerArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val lHandId = addBone("LeftHand_Bone", lLowerArmId, Vec3(0f, -0.75f, 0f), 0.34f, Vec3(0f, -1f, 0f), "LeftWrist")
        addPart("LeftHand", lHandId, Vec3(0.76f, 0.34f, 0.76f), Vec3(0f, -0.17f, 0f), MaterialData(name = "R15_LeftHand", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        // Right Arm chain
        val rUpperArmId = addBone("RightUpperArm_Bone", upperTorsoId, Vec3(1.5f, 1.05f, 0f), 0.94f, Vec3(0f, -1f, 0f), "RightShoulder")
        addPart("RightUpperArm", rUpperArmId, Vec3(0.88f, 0.94f, 0.88f), Vec3(0f, -0.47f, 0f), MaterialData(name = "R15_RightUpperArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val rLowerArmId = addBone("RightLowerArm_Bone", rUpperArmId, Vec3(0f, -0.47f, 0f), 0.84f, Vec3(0f, -1f, 0f), "RightElbow")
        addPart("RightLowerArm", rLowerArmId, Vec3(0.82f, 0.84f, 0.82f), Vec3(0f, -0.42f, 0f), MaterialData(name = "R15_RightLowerArm", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val rHandId = addBone("RightHand_Bone", rLowerArmId, Vec3(0f, -0.75f, 0f), 0.34f, Vec3(0f, -1f, 0f), "RightWrist")
        addPart("RightHand", rHandId, Vec3(0.76f, 0.34f, 0.76f), Vec3(0f, -0.17f, 0f), MaterialData(name = "R15_RightHand", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        // Left Leg chain (1.04 + 0.98 + 0.34 = 2.36 -> feet at y = 0.0)
        val lUpperLegId = addBone("LeftUpperLeg_Bone", lowerTorsoId, Vec3(-0.50f, 0f, 0f), 1.04f, Vec3(0f, -1f, 0f), "LeftHip")
        addPart("LeftUpperLeg", lUpperLegId, Vec3(0.92f, 1.04f, 0.92f), Vec3(0f, -0.52f, 0f), MaterialData(name = "R15_LeftUpperLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val lLowerLegId = addBone("LeftLowerLeg_Bone", lUpperLegId, Vec3(0f, -0.82f, 0f), 0.98f, Vec3(0f, -1f, 0f), "LeftKnee")
        addPart("LeftLowerLeg", lLowerLegId, Vec3(0.86f, 0.98f, 0.86f), Vec3(0f, -0.49f, 0f), MaterialData(name = "R15_LeftLowerLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val lFootId = addBone("LeftFoot_Bone", lLowerLegId, Vec3(0f, -0.93f, 0f), 0.34f, Vec3(0f, -1f, 0f), "LeftAnkle")
        addPart("LeftFoot", lFootId, Vec3(0.88f, 0.34f, 1.05f), Vec3(0f, -0.17f, 0.08f), MaterialData(name = "R15_LeftFoot", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        // Right Leg chain
        val rUpperLegId = addBone("RightUpperLeg_Bone", lowerTorsoId, Vec3(0.50f, 0f, 0f), 1.04f, Vec3(0f, -1f, 0f), "RightHip")
        addPart("RightUpperLeg", rUpperLegId, Vec3(0.92f, 1.04f, 0.92f), Vec3(0f, -0.52f, 0f), MaterialData(name = "R15_RightUpperLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val rLowerLegId = addBone("RightLowerLeg_Bone", rUpperLegId, Vec3(0f, -0.82f, 0f), 0.98f, Vec3(0f, -1f, 0f), "RightKnee")
        addPart("RightLowerLeg", rLowerLegId, Vec3(0.86f, 0.98f, 0.86f), Vec3(0f, -0.49f, 0f), MaterialData(name = "R15_RightLowerLeg", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        val rFootId = addBone("RightFoot_Bone", rLowerLegId, Vec3(0f, -0.93f, 0f), 0.34f, Vec3(0f, -1f, 0f), "RightAnkle")
        addPart("RightFoot", rFootId, Vec3(0.88f, 0.34f, 1.05f), Vec3(0f, -0.17f, 0.08f), MaterialData(name = "R15_RightFoot", baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f))

        return nodes
    }
}
