package com.logosforgestudios.romodel.nativebridge

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * JNI bridge to the `romodel_native` C++17 mesh processing library with
 * deterministic pure-Kotlin fallbacks for host unit tests and Compose previews.
 */
object NativeMeshEngine {

    const val BRUSH_GRAB: Int = 0
    const val BRUSH_INFLATE: Int = 1
    const val BRUSH_SMOOTH: Int = 2
    const val BRUSH_CREASE: Int = 3
    const val BRUSH_FLATTEN: Int = 4

    @Volatile
    var isNativeLoaded: Boolean = false

    init {
        isNativeLoaded = try {
            System.loadLibrary("romodel_native")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    // -------------------------------------------------------------------------
    // Exact JNI declarations matching romodel_native.cpp
    // -------------------------------------------------------------------------

    external fun nativeGetEngineInfo(): String

    external fun nativeSelfTest(): Boolean

    external fun nativeRecomputeNormals(vertices: FloatArray, indices: IntArray): FloatArray

    external fun nativeRaycastMesh(
        rayOrigin: FloatArray,
        rayDir: FloatArray,
        vertices: FloatArray,
        indices: IntArray
    ): Float

    external fun nativeApplySculptBrush(
        vertices: FloatArray,
        normals: FloatArray,
        hitPos: FloatArray,
        brushType: Int,
        radius: Float,
        strength: Float
    ): FloatArray

    // -------------------------------------------------------------------------
    // Safe public API with pure-Kotlin fallbacks
    // -------------------------------------------------------------------------

    fun getEngineInfo(): String {
        if (isNativeLoaded) {
            try {
                return nativeGetEngineInfo()
            } catch (_: UnsatisfiedLinkError) {
                isNativeLoaded = false
            }
        }
        return "RoModel NativeMeshEngine Kotlin-Fallback | JVM=${System.getProperty("java.vm.name") ?: "unknown"}"
    }

    fun selfTest(): Boolean {
        if (isNativeLoaded) {
            try {
                return nativeSelfTest()
            } catch (_: UnsatisfiedLinkError) {
                isNativeLoaded = false
            }
        }
        return fallbackSelfTest()
    }

    fun recomputeNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        if (isNativeLoaded) {
            try {
                return nativeRecomputeNormals(vertices, indices)
            } catch (_: UnsatisfiedLinkError) {
                isNativeLoaded = false
            }
        }
        return fallbackRecomputeNormals(vertices, indices)
    }

    fun raycastMesh(
        rayOrigin: FloatArray,
        rayDir: FloatArray,
        vertices: FloatArray,
        indices: IntArray
    ): Float {
        if (isNativeLoaded) {
            try {
                return nativeRaycastMesh(rayOrigin, rayDir, vertices, indices)
            } catch (_: UnsatisfiedLinkError) {
                isNativeLoaded = false
            }
        }
        return fallbackRaycastMesh(rayOrigin, rayDir, vertices, indices)
    }

    fun applySculptBrush(
        vertices: FloatArray,
        normals: FloatArray,
        hitPos: FloatArray,
        brushType: Int,
        radius: Float,
        strength: Float
    ): FloatArray {
        if (isNativeLoaded) {
            try {
                return nativeApplySculptBrush(vertices, normals, hitPos, brushType, radius, strength)
            } catch (_: UnsatisfiedLinkError) {
                isNativeLoaded = false
            }
        }
        return fallbackApplySculptBrush(vertices, normals, hitPos, brushType, radius, strength)
    }

    // -------------------------------------------------------------------------
    // Pure-Kotlin fallback implementations mirroring romodel_native.cpp
    // -------------------------------------------------------------------------

    private const val EPSILON = 1e-6f

    private fun smoothCubicFalloff(dist: Float, radius: Float): Float {
        if (dist >= radius || radius <= EPSILON) return 0f
        val u = (dist / radius).coerceIn(0f, 1f)
        return 1f - (u * u * (3f - 2f * u))
    }

    private fun intersectRayTriangle(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        v0x: Float, v0y: Float, v0z: Float,
        v1x: Float, v1y: Float, v1z: Float,
        v2x: Float, v2y: Float, v2z: Float
    ): Float {
        val e1x = v1x - v0x
        val e1y = v1y - v0y
        val e1z = v1z - v0z

        val e2x = v2x - v0x
        val e2y = v2y - v0y
        val e2z = v2z - v0z

        val px = dy * e2z - dz * e2y
        val py = dz * e2x - dx * e2z
        val pz = dx * e2y - dy * e2x

        val det = e1x * px + e1y * py + e1z * pz
        if (abs(det) < EPSILON) return -1f

        val invDet = 1f / det
        val tx = ox - v0x
        val ty = oy - v0y
        val tz = oz - v0z

        val u = (tx * px + ty * py + tz * pz) * invDet
        if (u < -EPSILON || u > 1f + EPSILON) return -1f

        val qx = ty * e1z - tz * e1y
        val qy = tz * e1x - tx * e1z
        val qz = tx * e1y - ty * e1x

        val v = (dx * qx + dy * qy + dz * qz) * invDet
        if (v < -EPSILON || (u + v) > 1f + EPSILON) return -1f

        val t = (e2x * qx + e2y * qy + e2z * qz) * invDet
        return if (t >= 0f) t else -1f
    }

    private fun fallbackSelfTest(): Boolean {
        val hitCenter = intersectRayTriangle(
            0f, 0f, 5f,
            0f, 0f, -1f,
            -1f, -1f, 0f,
            1f, -1f, 0f,
            0f, 1f, 0f
        )
        if (hitCenter < 0f || abs(hitCenter - 5f) > 1e-4f) return false

        val hitMiss = intersectRayTriangle(
            2.5f, 2.5f, 5f,
            0f, 0f, -1f,
            -1f, -1f, 0f,
            1f, -1f, 0f,
            0f, 1f, 0f
        )
        if (hitMiss >= 0f) return false

        val hitBehind = intersectRayTriangle(
            0f, 0f, 5f,
            0f, 0f, 1f,
            -1f, -1f, 0f,
            1f, -1f, 0f,
            0f, 1f, 0f
        )
        if (hitBehind >= 0f) return false

        val hitInterior = intersectRayTriangle(
            0.25f, -0.25f, 3f,
            0f, 0f, -1f,
            -1f, -1f, 0f,
            1f, -1f, 0f,
            0f, 1f, 0f
        )
        return hitInterior >= 0f && abs(hitInterior - 3f) <= 1e-4f
    }

    private fun fallbackRecomputeNormals(vertices: FloatArray, indices: IntArray): FloatArray {
        if (vertices.size < 3 || vertices.size % 3 != 0) return FloatArray(0)
        val vertexCount = vertices.size / 3
        val normals = FloatArray(vertices.size)

        var i = 0
        while (i + 2 < indices.size) {
            val i0 = indices[i]
            val i1 = indices[i + 1]
            val i2 = indices[i + 2]
            i += 3

            if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) {
                continue
            }

            val o0 = i0 * 3
            val o1 = i1 * 3
            val o2 = i2 * 3

            val e1x = vertices[o1] - vertices[o0]
            val e1y = vertices[o1 + 1] - vertices[o0 + 1]
            val e1z = vertices[o1 + 2] - vertices[o0 + 2]

            val e2x = vertices[o2] - vertices[o0]
            val e2y = vertices[o2 + 1] - vertices[o0 + 1]
            val e2z = vertices[o2 + 2] - vertices[o0 + 2]

            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x

            normals[o0] += nx
            normals[o0 + 1] += ny
            normals[o0 + 2] += nz

            normals[o1] += nx
            normals[o1 + 1] += ny
            normals[o1 + 2] += nz

            normals[o2] += nx
            normals[o2 + 1] += ny
            normals[o2 + 2] += nz
        }

        for (v in 0 until vertexCount) {
            val o = v * 3
            val nx = normals[o]
            val ny = normals[o + 1]
            val nz = normals[o + 2]
            val lenSq = nx * nx + ny * ny + nz * nz
            if (lenSq > 1e-12f) {
                val invLen = 1f / sqrt(lenSq)
                normals[o] = nx * invLen
                normals[o + 1] = ny * invLen
                normals[o + 2] = nz * invLen
            } else {
                normals[o] = 0f
                normals[o + 1] = 1f
                normals[o + 2] = 0f
            }
        }
        return normals
    }

    private fun fallbackRaycastMesh(
        rayOrigin: FloatArray,
        rayDir: FloatArray,
        vertices: FloatArray,
        indices: IntArray
    ): Float {
        if (rayOrigin.size < 3 || rayDir.size < 3 || vertices.size < 9 ||
            vertices.size % 3 != 0 || indices.size < 3
        ) {
            return -1f
        }

        val dirLenSq = rayDir[0] * rayDir[0] + rayDir[1] * rayDir[1] + rayDir[2] * rayDir[2]
        if (dirLenSq <= 1e-12f) return -1f
        val invDirLen = 1f / sqrt(dirLenSq)
        val dx = rayDir[0] * invDirLen
        val dy = rayDir[1] * invDirLen
        val dz = rayDir[2] * invDirLen

        val ox = rayOrigin[0]
        val oy = rayOrigin[1]
        val oz = rayOrigin[2]

        val vertexCount = vertices.size / 3
        var closestT = Float.MAX_VALUE
        var hasHit = false

        var i = 0
        while (i + 2 < indices.size) {
            val i0 = indices[i]
            val i1 = indices[i + 1]
            val i2 = indices[i + 2]
            i += 3

            if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) {
                continue
            }

            val o0 = i0 * 3
            val o1 = i1 * 3
            val o2 = i2 * 3

            val t = intersectRayTriangle(
                ox, oy, oz,
                dx, dy, dz,
                vertices[o0], vertices[o0 + 1], vertices[o0 + 2],
                vertices[o1], vertices[o1 + 1], vertices[o1 + 2],
                vertices[o2], vertices[o2 + 1], vertices[o2 + 2]
            )
            if (t >= 0f && t < closestT) {
                closestT = t
                hasHit = true
            }
        }
        return if (hasHit) closestT else -1f
    }

    private fun fallbackApplySculptBrush(
        vertices: FloatArray,
        normals: FloatArray,
        hitPos: FloatArray,
        brushType: Int,
        radius: Float,
        strength: Float
    ): FloatArray {
        if (vertices.size < 3 || vertices.size % 3 != 0 || normals.size < vertices.size || hitPos.size < 3) {
            return FloatArray(0)
        }

        val result = vertices.copyOf()
        if (radius <= EPSILON || abs(strength) <= 1e-7f) {
            return result
        }

        val vertexCount = vertices.size / 3
        val hx = hitPos[0]
        val hy = hitPos[1]
        val hz = hitPos[2]
        val radiusSq = radius * radius

        val affectedIdx = IntArray(vertexCount)
        val affectedW = FloatArray(vertexCount)
        var affectedCount = 0

        var sumPx = 0f
        var sumPy = 0f
        var sumPz = 0f
        var sumNx = 0f
        var sumNy = 0f
        var sumNz = 0f
        var totalWeight = 0f

        for (v in 0 until vertexCount) {
            val o = v * 3
            val dx = vertices[o] - hx
            val dy = vertices[o + 1] - hy
            val dz = vertices[o + 2] - hz
            val dSq = dx * dx + dy * dy + dz * dz
            if (dSq >= radiusSq) continue

            val w = smoothCubicFalloff(sqrt(dSq), radius)
            if (w <= 0f) continue

            affectedIdx[affectedCount] = v
            affectedW[affectedCount] = w
            affectedCount++

            sumPx += vertices[o] * w
            sumPy += vertices[o + 1] * w
            sumPz += vertices[o + 2] * w
            sumNx += normals[o] * w
            sumNy += normals[o + 1] * w
            sumNz += normals[o + 2] * w
            totalWeight += w
        }

        if (affectedCount == 0 || totalWeight <= EPSILON) {
            return result
        }

        val cx = sumPx / totalWeight
        val cy = sumPy / totalWeight
        val cz = sumPz / totalWeight

        val avgNormLenSq = sumNx * sumNx + sumNy * sumNy + sumNz * sumNz
        val avgNx: Float
        val avgNy: Float
        val avgNz: Float
        if (avgNormLenSq > 1e-12f) {
            val inv = 1f / sqrt(avgNormLenSq)
            avgNx = sumNx * inv
            avgNy = sumNy * inv
            avgNz = sumNz * inv
        } else {
            avgNx = 0f
            avgNy = 1f
            avgNz = 0f
        }

        when (brushType) {
            BRUSH_GRAB -> {
                for (i in 0 until affectedCount) {
                    val o = affectedIdx[i] * 3
                    val delta = strength * affectedW[i]
                    result[o] += avgNx * delta
                    result[o + 1] += avgNy * delta
                    result[o + 2] += avgNz * delta
                }
            }

            BRUSH_INFLATE -> {
                for (i in 0 until affectedCount) {
                    val o = affectedIdx[i] * 3
                    var nx = normals[o]
                    var ny = normals[o + 1]
                    var nz = normals[o + 2]
                    val lenSq = nx * nx + ny * ny + nz * nz
                    if (lenSq > 1e-12f) {
                        val inv = 1f / sqrt(lenSq)
                        nx *= inv
                        ny *= inv
                        nz *= inv
                    } else {
                        nx = avgNx
                        ny = avgNy
                        nz = avgNz
                    }
                    val delta = strength * affectedW[i]
                    result[o] += nx * delta
                    result[o + 1] += ny * delta
                    result[o + 2] += nz * delta
                }
            }

            BRUSH_SMOOTH -> {
                val neighborRadius = radius * 0.65f
                val neighborRadiusSq = neighborRadius * neighborRadius

                for (i in 0 until affectedCount) {
                    val oi = affectedIdx[i] * 3
                    val pix = vertices[oi]
                    val piy = vertices[oi + 1]
                    val piz = vertices[oi + 2]

                    var avgX = 0f
                    var avgY = 0f
                    var avgZ = 0f
                    var nWeightSum = 0f

                    for (j in 0 until affectedCount) {
                        if (i == j) continue
                        val oj = affectedIdx[j] * 3
                        val ddx = vertices[oj] - pix
                        val ddy = vertices[oj + 1] - piy
                        val ddz = vertices[oj + 2] - piz
                        val dSq = ddx * ddx + ddy * ddy + ddz * ddz
                        if (dSq < neighborRadiusSq) {
                            val nw = smoothCubicFalloff(sqrt(dSq), neighborRadius)
                            avgX += vertices[oj] * nw
                            avgY += vertices[oj + 1] * nw
                            avgZ += vertices[oj + 2] * nw
                            nWeightSum += nw
                        }
                    }

                    val tx = if (nWeightSum > EPSILON) avgX / nWeightSum else cx
                    val ty = if (nWeightSum > EPSILON) avgY / nWeightSum else cy
                    val tz = if (nWeightSum > EPSILON) avgZ / nWeightSum else cz

                    val blend = min(1f, max(0f, abs(strength) * affectedW[i]))
                    result[oi] = pix + (tx - pix) * blend
                    result[oi + 1] = piy + (ty - piy) * blend
                    result[oi + 2] = piz + (tz - piz) * blend
                }
            }

            BRUSH_CREASE -> {
                for (i in 0 until affectedCount) {
                    val o = affectedIdx[i] * 3
                    val w = affectedW[i]
                    val px = vertices[o]
                    val py = vertices[o + 1]
                    val pz = vertices[o + 2]

                    var nx = normals[o]
                    var ny = normals[o + 1]
                    var nz = normals[o + 2]
                    val lenSq = nx * nx + ny * ny + nz * nz
                    if (lenSq > 1e-12f) {
                        val inv = 1f / sqrt(lenSq)
                        nx *= inv
                        ny *= inv
                        nz *= inv
                    } else {
                        nx = avgNx
                        ny = avgNy
                        nz = avgNz
                    }

                    val toX = hx - px
                    val toY = hy - py
                    val toZ = hz - pz
                    val dotN = toX * nx + toY * ny + toZ * nz
                    val tanX = toX - nx * dotN
                    val tanY = toY - ny * dotN
                    val tanZ = toZ - nz * dotN

                    val pinch = (strength * w * 0.35f).coerceIn(-0.5f, 0.5f)
                    val indent = strength * w * 0.5f

                    result[o] = px + tanX * pinch - nx * indent
                    result[o + 1] = py + tanY * pinch - ny * indent
                    result[o + 2] = pz + tanZ * pinch - nz * indent
                }
            }

            BRUSH_FLATTEN -> {
                for (i in 0 until affectedCount) {
                    val o = affectedIdx[i] * 3
                    val px = vertices[o]
                    val py = vertices[o + 1]
                    val pz = vertices[o + 2]
                    val signedDist = (px - cx) * avgNx + (py - cy) * avgNy + (pz - cz) * avgNz
                    val factor = min(1f, max(0f, abs(strength) * affectedW[i]))
                    result[o] = px - avgNx * (signedDist * factor)
                    result[o + 1] = py - avgNy * (signedDist * factor)
                    result[o + 2] = pz - avgNz * (signedDist * factor)
                }
            }
        }

        return result
    }
}
