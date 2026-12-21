package com.logosforgestudios.romodel.engine.math

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val MATH_EPSILON = 1e-6f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val RAD_TO_DEG = (180.0 / PI).toFloat()

/** 2D floating-point vector. */
data class Vec2(val x: Float = 0f, val y: Float = 0f) {

    operator fun plus(o: Vec2): Vec2 = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2): Vec2 = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float): Vec2 = Vec2(x * s, y * s)
    operator fun times(o: Vec2): Vec2 = Vec2(x * o.x, y * o.y)
    operator fun div(s: Float): Vec2 = Vec2(x / s, y / s)
    operator fun div(o: Vec2): Vec2 = Vec2(x / o.x, y / o.y)
    operator fun unaryMinus(): Vec2 = Vec2(-x, -y)

    fun dot(o: Vec2): Float = x * o.x + y * o.y
    fun lengthSquared(): Float = x * x + y * y
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec2 {
        val len = length()
        return if (len > MATH_EPSILON) Vec2(x / len, y / len) else ZERO
    }

    fun distanceTo(o: Vec2): Float = (this - o).length()
    fun lerp(target: Vec2, t: Float): Vec2 = Vec2(x + (target.x - x) * t, y + (target.y - y) * t)
    fun toFloatArray(): FloatArray = floatArrayOf(x, y)

    companion object {
        val ZERO = Vec2(0f, 0f)
        val ONE = Vec2(1f, 1f)
        val UNIT_X = Vec2(1f, 0f)
        val UNIT_Y = Vec2(0f, 1f)
    }
}

/** 3D floating-point vector. */
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {

    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float): Vec3 = Vec3(x * s, y * s, z * s)
    operator fun times(o: Vec3): Vec3 = Vec3(x * o.x, y * o.y, z * o.z)
    operator fun div(s: Float): Vec3 = Vec3(x / s, y / s, z / s)
    operator fun div(o: Vec3): Vec3 = Vec3(x / o.x, y / o.y, z / o.z)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun dot(o: Vec3): Float = x * o.x + y * o.y + z * o.z

    fun cross(o: Vec3): Vec3 = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > MATH_EPSILON) Vec3(x / len, y / len, z / len) else ZERO
    }

    fun distanceSquaredTo(o: Vec3): Float = (this - o).lengthSquared()
    fun distanceTo(o: Vec3): Float = sqrt(distanceSquaredTo(o))

    fun lerp(target: Vec3, t: Float): Vec3 = Vec3(
        x + (target.x - x) * t,
        y + (target.y - y) * t,
        z + (target.z - z) * t
    )

    fun min(o: Vec3): Vec3 = Vec3(min(x, o.x), min(y, o.y), min(z, o.z))
    fun max(o: Vec3): Vec3 = Vec3(max(x, o.x), max(y, o.y), max(z, o.z))
    fun absVec(): Vec3 = Vec3(abs(x), abs(y), abs(z))
    fun toFloatArray(): FloatArray = floatArrayOf(x, y, z)

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val ONE = Vec3(1f, 1f, 1f)
        val UNIT_X = Vec3(1f, 0f, 0f)
        val UNIT_Y = Vec3(0f, 1f, 0f)
        val UNIT_Z = Vec3(0f, 0f, 1f)
        val UP = Vec3(0f, 1f, 0f)
        val DOWN = Vec3(0f, -1f, 0f)
        val RIGHT = Vec3(1f, 0f, 0f)
        val LEFT = Vec3(-1f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
        val BACK = Vec3(0f, 0f, 1f)
    }
}

/** 4D floating-point homogeneous vector. */
data class Vec4(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f, val w: Float = 1f) {

    operator fun plus(o: Vec4): Vec4 = Vec4(x + o.x, y + o.y, z + o.z, w + o.w)
    operator fun minus(o: Vec4): Vec4 = Vec4(x - o.x, y - o.y, z - o.z, w - o.w)
    operator fun times(s: Float): Vec4 = Vec4(x * s, y * s, z * s, w * s)
    operator fun times(o: Vec4): Vec4 = Vec4(x * o.x, y * o.y, z * o.z, w * o.w)
    operator fun div(s: Float): Vec4 = Vec4(x / s, y / s, z / s, w / s)
    operator fun unaryMinus(): Vec4 = Vec4(-x, -y, -z, -w)

    fun dot(o: Vec4): Float = x * o.x + y * o.y + z * o.z + w * o.w
    fun lengthSquared(): Float = x * x + y * y + z * z + w * w
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec4 {
        val len = length()
        return if (len > MATH_EPSILON) Vec4(x / len, y / len, z / len, w / len) else ZERO
    }

    fun xyz(): Vec3 = Vec3(x, y, z)
    fun toFloatArray(): FloatArray = floatArrayOf(x, y, z, w)

    companion object {
        val ZERO = Vec4(0f, 0f, 0f, 0f)
        val ONE = Vec4(1f, 1f, 1f, 1f)
    }
}

/** Unit quaternion representing 3D orientation (x, y, z, w). */
data class Quat(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f
) {

    /** Hamilton product (composes rotations: this followed by o). */
    operator fun times(o: Quat): Quat = Quat(
        x = w * o.x + x * o.w + y * o.z - z * o.y,
        y = w * o.y - x * o.z + y * o.w + z * o.x,
        z = w * o.z + x * o.y - y * o.x + z * o.w,
        w = w * o.w - x * o.x - y * o.y - z * o.z
    )

    /** Rotates a 3D vector by this unit quaternion. */
    operator fun times(v: Vec3): Vec3 {
        val qVec = Vec3(x, y, z)
        val t = qVec.cross(v) * 2f
        return v + (t * w) + qVec.cross(t)
    }

    fun dot(o: Quat): Float = x * o.x + y * o.y + z * o.z + w * o.w
    fun lengthSquared(): Float = x * x + y * y + z * z + w * w
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Quat {
        val len = length()
        return if (len > MATH_EPSILON) Quat(x / len, y / len, z / len, w / len) else IDENTITY
    }

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    fun inverse(): Quat {
        val lenSq = lengthSquared()
        return if (lenSq > MATH_EPSILON) {
            val inv = 1f / lenSq
            Quat(-x * inv, -y * inv, -z * inv, w * inv)
        } else {
            IDENTITY
        }
    }

    /** Returns intrinsic XYZ Euler angles (pitch, yaw, roll) in radians. */
    fun toEulerRadians(): Vec3 {
        val sinrCosp = 2f * (w * x + y * z)
        val cosrCosp = 1f - 2f * (x * x + y * y)
        val pitch = atan2(sinrCosp, cosrCosp)

        val sinp = (2f * (w * y - z * x)).coerceIn(-1f, 1f)
        val yaw = asin(sinp)

        val sinyCosp = 2f * (w * z + x * y)
        val cosyCosp = 1f - 2f * (y * y + z * z)
        val roll = atan2(sinyCosp, cosyCosp)

        return Vec3(pitch, yaw, roll)
    }

    fun toEulerDegrees(): Vec3 = toEulerRadians() * RAD_TO_DEG

    fun toMat4(): Mat4 {
        val q = normalized()
        val xx = q.x * q.x
        val yy = q.y * q.y
        val zz = q.z * q.z
        val xy = q.x * q.y
        val xz = q.x * q.z
        val yz = q.y * q.z
        val wx = q.w * q.x
        val wy = q.w * q.y
        val wz = q.w * q.z

        // Column-major OpenGL layout
        return Mat4(
            floatArrayOf(
                1f - 2f * (yy + zz), 2f * (xy + wz),      2f * (xz - wy),      0f,
                2f * (xy - wz),      1f - 2f * (xx + zz), 2f * (yz + wx),      0f,
                2f * (xz + wy),      2f * (yz - wx),      1f - 2f * (xx + yy), 0f,
                0f,                  0f,                  0f,                  1f
            )
        )
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, angleRadians: Float): Quat {
            val n = axis.normalized()
            if (n.lengthSquared() <= MATH_EPSILON) return IDENTITY
            val half = angleRadians * 0.5f
            val s = sin(half)
            return Quat(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
        }

        fun fromEulerRadians(pitchRad: Float, yawRad: Float, rollRad: Float): Quat {
            val hx = pitchRad * 0.5f
            val hy = yawRad * 0.5f
            val hz = rollRad * 0.5f

            val cx = cos(hx)
            val sx = sin(hx)
            val cy = cos(hy)
            val sy = sin(hy)
            val cz = cos(hz)
            val sz = sin(hz)

            return Quat(
                x = sx * cy * cz - cx * sy * sz,
                y = cx * sy * cz + sx * cy * sz,
                z = cx * cy * sz - sx * sy * cz,
                w = cx * cy * cz + sx * sy * sz
            ).normalized()
        }

        fun fromEulerDegrees(pitchDeg: Float, yawDeg: Float, rollDeg: Float): Quat =
            fromEulerRadians(pitchDeg * DEG_TO_RAD, yawDeg * DEG_TO_RAD, rollDeg * DEG_TO_RAD)

        fun slerp(a: Quat, b: Quat, t: Float): Quat {
            var cosTheta = a.dot(b)
            var bx = b.x
            var by = b.y
            var bz = b.z
            var bw = b.w

            if (cosTheta < 0f) {
                cosTheta = -cosTheta
                bx = -bx
                by = -by
                bz = -bz
                bw = -bw
            }

            if (cosTheta > 0.9995f) {
                return Quat(
                    a.x + (bx - a.x) * t,
                    a.y + (by - a.y) * t,
                    a.z + (bz - a.z) * t,
                    a.w + (bw - a.w) * t
                ).normalized()
            }

            val theta = acos(cosTheta.coerceIn(-1f, 1f))
            val sinTheta = sin(theta)
            val wa = sin((1f - t) * theta) / sinTheta
            val wb = sin(t * theta) / sinTheta

            return Quat(
                a.x * wa + bx * wb,
                a.y * wa + by * wb,
                a.z * wa + bz * wb,
                a.w * wa + bw * wb
            ).normalized()
        }
    }
}

/**
 * 4x4 matrix stored in column-major OpenGL order (`m[col * 4 + row]`).
 */
class Mat4(val m: FloatArray = identityArray()) {

    init {
        require(m.size == 16) { "Mat4 requires exactly 16 elements, got ${m.size}" }
    }

    operator fun get(row: Int, col: Int): Float = m[col * 4 + row]

    operator fun times(o: Mat4): Mat4 {
        val r = FloatArray(16)
        for (col in 0 until 4) {
            val c4 = col * 4
            val b0 = o.m[c4]
            val b1 = o.m[c4 + 1]
            val b2 = o.m[c4 + 2]
            val b3 = o.m[c4 + 3]
            for (row in 0 until 4) {
                r[c4 + row] =
                    m[row] * b0 +
                    m[4 + row] * b1 +
                    m[8 + row] * b2 +
                    m[12 + row] * b3
            }
        }
        return Mat4(r)
    }

    operator fun times(v: Vec4): Vec4 = Vec4(
        x = m[0] * v.x + m[4] * v.y + m[8] * v.z + m[12] * v.w,
        y = m[1] * v.x + m[5] * v.y + m[9] * v.z + m[13] * v.w,
        z = m[2] * v.x + m[6] * v.y + m[10] * v.z + m[14] * v.w,
        w = m[3] * v.x + m[7] * v.y + m[11] * v.z + m[15] * v.w
    )

    /** Transforms a 3D point (w = 1) with perspective divide when needed. */
    fun transformPoint(v: Vec3): Vec3 {
        val x = m[0] * v.x + m[4] * v.y + m[8] * v.z + m[12]
        val y = m[1] * v.x + m[5] * v.y + m[9] * v.z + m[13]
        val z = m[2] * v.x + m[6] * v.y + m[10] * v.z + m[14]
        val w = m[3] * v.x + m[7] * v.y + m[11] * v.z + m[15]
        return if (abs(w) > MATH_EPSILON && abs(w - 1f) > MATH_EPSILON) {
            val invW = 1f / w
            Vec3(x * invW, y * invW, z * invW)
        } else {
            Vec3(x, y, z)
        }
    }

    /** Transforms a 3D direction vector (w = 0, ignoring translation). */
    fun transformDir(v: Vec3): Vec3 = Vec3(
        x = m[0] * v.x + m[4] * v.y + m[8] * v.z,
        y = m[1] * v.x + m[5] * v.y + m[9] * v.z,
        z = m[2] * v.x + m[6] * v.y + m[10] * v.z
    )

    fun transpose(): Mat4 = Mat4(
        floatArrayOf(
            m[0], m[4], m[8],  m[12],
            m[1], m[5], m[9],  m[13],
            m[2], m[6], m[10], m[14],
            m[3], m[7], m[11], m[15]
        )
    )

    fun determinant(): Float {
        val a00 = m[0];  val a01 = m[1];  val a02 = m[2];  val a03 = m[3]
        val a10 = m[4];  val a11 = m[5];  val a12 = m[6];  val a13 = m[7]
        val a20 = m[8];  val a21 = m[9];  val a22 = m[10]; val a23 = m[11]
        val a30 = m[12]; val a31 = m[13]; val a32 = m[14]; val a33 = m[15]

        val b00 = a00 * a11 - a01 * a10
        val b01 = a00 * a12 - a02 * a10
        val b02 = a00 * a13 - a03 * a10
        val b03 = a01 * a12 - a02 * a11
        val b04 = a01 * a13 - a03 * a11
        val b05 = a02 * a13 - a03 * a12
        val b06 = a20 * a31 - a21 * a30
        val b07 = a20 * a32 - a22 * a30
        val b08 = a20 * a33 - a23 * a30
        val b09 = a21 * a32 - a22 * a31
        val b10 = a21 * a33 - a23 * a31
        val b11 = a22 * a33 - a23 * a32

        return b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06
    }

    /** Full 4x4 matrix inversion; returns identity if matrix is singular. */
    fun inverse(): Mat4 {
        val a00 = m[0];  val a01 = m[1];  val a02 = m[2];  val a03 = m[3]
        val a10 = m[4];  val a11 = m[5];  val a12 = m[6];  val a13 = m[7]
        val a20 = m[8];  val a21 = m[9];  val a22 = m[10]; val a23 = m[11]
        val a30 = m[12]; val a31 = m[13]; val a32 = m[14]; val a33 = m[15]

        val b00 = a00 * a11 - a01 * a10
        val b01 = a00 * a12 - a02 * a10
        val b02 = a00 * a13 - a03 * a10
        val b03 = a01 * a12 - a02 * a11
        val b04 = a01 * a13 - a03 * a11
        val b05 = a02 * a13 - a03 * a12
        val b06 = a20 * a31 - a21 * a30
        val b07 = a20 * a32 - a22 * a30
        val b08 = a20 * a33 - a23 * a30
        val b09 = a21 * a32 - a22 * a31
        val b10 = a21 * a33 - a23 * a31
        val b11 = a22 * a33 - a23 * a32

        val det = b00 * b11 - b01 * b10 + b02 * b09 + b03 * b08 - b04 * b07 + b05 * b06
        if (abs(det) <= 1e-12f) {
            return identity()
        }
        val invDet = 1f / det

        return Mat4(
            floatArrayOf(
                (a11 * b11 - a12 * b10 + a13 * b09) * invDet,
                (a02 * b10 - a01 * b11 - a03 * b09) * invDet,
                (a31 * b05 - a32 * b04 + a33 * b03) * invDet,
                (a22 * b04 - a21 * b05 - a23 * b03) * invDet,

                (a12 * b08 - a10 * b11 - a13 * b07) * invDet,
                (a00 * b11 - a02 * b08 + a03 * b07) * invDet,
                (a32 * b02 - a30 * b05 - a33 * b01) * invDet,
                (a20 * b05 - a22 * b02 + a23 * b01) * invDet,

                (a10 * b10 - a11 * b08 + a13 * b06) * invDet,
                (a01 * b08 - a00 * b10 - a03 * b06) * invDet,
                (a30 * b04 - a31 * b02 + a33 * b00) * invDet,
                (a21 * b02 - a20 * b04 - a23 * b00) * invDet,

                (a11 * b07 - a10 * b09 - a12 * b06) * invDet,
                (a00 * b09 - a01 * b07 + a02 * b06) * invDet,
                (a31 * b01 - a30 * b03 - a32 * b00) * invDet,
                (a20 * b03 - a21 * b01 + a22 * b00) * invDet
            )
        )
    }

    fun toFloatArray(): FloatArray = m.copyOf()

    override fun equals(other: Any?): Boolean =
        this === other || (other is Mat4 && m.contentEquals(other.m))

    override fun hashCode(): Int = m.contentHashCode()

    override fun toString(): String = "Mat4(${m.contentToString()})"

    companion object {
        private fun identityArray(): FloatArray = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )

        fun identity(): Mat4 = Mat4(identityArray())

        fun translation(x: Float, y: Float, z: Float): Mat4 = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                x,  y,  z,  1f
            )
        )

        fun translation(t: Vec3): Mat4 = translation(t.x, t.y, t.z)

        fun scale(x: Float, y: Float, z: Float): Mat4 = Mat4(
            floatArrayOf(
                x,  0f, 0f, 0f,
                0f, y,  0f, 0f,
                0f, 0f, z,  0f,
                0f, 0f, 0f, 1f
            )
        )

        fun scale(s: Vec3): Mat4 = scale(s.x, s.y, s.z)

        fun rotation(q: Quat): Mat4 = q.toMat4()

        fun rotationX(angleRadians: Float): Mat4 {
            val c = cos(angleRadians)
            val s = sin(angleRadians)
            return Mat4(
                floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, c,  s,  0f,
                    0f, -s, c,  0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun rotationY(angleRadians: Float): Mat4 {
            val c = cos(angleRadians)
            val s = sin(angleRadians)
            return Mat4(
                floatArrayOf(
                    c,  0f, -s, 0f,
                    0f, 1f, 0f, 0f,
                    s,  0f, c,  0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun rotationZ(angleRadians: Float): Mat4 {
            val c = cos(angleRadians)
            val s = sin(angleRadians)
            return Mat4(
                floatArrayOf(
                    c,  s,  0f, 0f,
                    -s, c,  0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f
                )
            )
        }

        fun rotationAxis(axis: Vec3, angleRadians: Float): Mat4 =
            Quat.fromAxisAngle(axis, angleRadians).toMat4()

        /** Builds a column-major TRS transform matrix: T * R * S. */
        fun fromTRS(translation: Vec3, rotation: Quat, scale: Vec3): Mat4 {
            val q = rotation.normalized()
            val xx = q.x * q.x
            val yy = q.y * q.y
            val zz = q.z * q.z
            val xy = q.x * q.y
            val xz = q.x * q.z
            val yz = q.y * q.z
            val wx = q.w * q.x
            val wy = q.w * q.y
            val wz = q.w * q.z

            val sx = scale.x
            val sy = scale.y
            val sz = scale.z

            return Mat4(
                floatArrayOf(
                    (1f - 2f * (yy + zz)) * sx, (2f * (xy + wz)) * sx,      (2f * (xz - wy)) * sx,      0f,
                    (2f * (xy - wz)) * sy,      (1f - 2f * (xx + zz)) * sy, (2f * (yz + wx)) * sy,      0f,
                    (2f * (xz + wy)) * sz,      (2f * (yz - wx)) * sz,      (1f - 2f * (xx + yy)) * sz, 0f,
                    translation.x,              translation.y,              translation.z,              1f
                )
            )
        }

        /** Right-handed OpenGL perspective projection matrix (NDC z in [-1, 1]). */
        fun perspective(fovYRadians: Float, aspect: Float, near: Float, far: Float): Mat4 {
            val f = 1f / tan(fovYRadians * 0.5f)
            val safeAspect = if (abs(aspect) > MATH_EPSILON) aspect else 1f
            val rangeInv = 1f / (near - far)

            return Mat4(
                floatArrayOf(
                    f / safeAspect, 0f, 0f,                        0f,
                    0f,             f,  0f,                        0f,
                    0f,             0f, (far + near) * rangeInv,  -1f,
                    0f,             0f, 2f * far * near * rangeInv, 0f
                )
            )
        }

        /** Right-handed OpenGL orthographic projection matrix. */
        fun ortho(
            left: Float,
            right: Float,
            bottom: Float,
            top: Float,
            near: Float,
            far: Float
        ): Mat4 {
            val rl = right - left
            val tb = top - bottom
            val fn = far - near
            return Mat4(
                floatArrayOf(
                    2f / rl,              0f,                   0f,                  0f,
                    0f,                   2f / tb,              0f,                  0f,
                    0f,                   0f,                  -2f / fn,             0f,
                    -(right + left) / rl, -(top + bottom) / tb, -(far + near) / fn,  1f
                )
            )
        }

        /** Right-handed OpenGL camera view matrix looking from [eye] toward [target]. */
        fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): Mat4 {
            val f = (target - eye).normalized()
            if (f.lengthSquared() <= MATH_EPSILON) {
                return translation(-eye.x, -eye.y, -eye.z)
            }
            var s = f.cross(up).normalized()
            if (s.lengthSquared() <= MATH_EPSILON) {
                val fallbackUp = if (abs(f.y) < 0.99f) Vec3.UP else Vec3.UNIT_X
                s = f.cross(fallbackUp).normalized()
            }
            val u = s.cross(f)

            return Mat4(
                floatArrayOf(
                    s.x,         u.x,        -f.x,        0f,
                    s.y,         u.y,        -f.y,        0f,
                    s.z,         u.z,        -f.z,        0f,
                    -s.dot(eye), -u.dot(eye), f.dot(eye), 1f
                )
            )
        }
    }
}

/** 3D ray defined by an origin and direction. */
data class Ray(val origin: Vec3, val direction: Vec3) {

    fun pointAt(t: Float): Vec3 = origin + direction * t

    fun normalized(): Ray = Ray(origin, direction.normalized())
}

/** Axis-aligned bounding box in 3D space. */
data class AABB(val min: Vec3, val max: Vec3) {

    val center: Vec3
        get() = (min + max) * 0.5f

    val size: Vec3
        get() = max - min

    val extents: Vec3
        get() = size * 0.5f

    fun contains(point: Vec3): Boolean =
        point.x in min.x..max.x &&
            point.y in min.y..max.y &&
            point.z in min.z..max.z

    fun expand(point: Vec3): AABB = AABB(min.min(point), max.max(point))

    fun merge(other: AABB): AABB = AABB(min.min(other.min), max.max(other.max))

    /** Transforms all 8 corners by [matrix] and returns the enclosing world-space AABB. */
    fun transformed(matrix: Mat4): AABB {
        val corners = arrayOf(
            Vec3(min.x, min.y, min.z),
            Vec3(max.x, min.y, min.z),
            Vec3(min.x, max.y, min.z),
            Vec3(max.x, max.y, min.z),
            Vec3(min.x, min.y, max.z),
            Vec3(max.x, min.y, max.z),
            Vec3(min.x, max.y, max.z),
            Vec3(max.x, max.y, max.z)
        )
        var outMin = Vec3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        var outMax = Vec3(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (c in corners) {
            val t = matrix.transformPoint(c)
            outMin = outMin.min(t)
            outMax = outMax.max(t)
        }
        return AABB(outMin, outMax)
    }

    /**
     * Slab-method ray-AABB intersection test.
     * Returns nearest non-negative hit distance along [ray], 0f if ray starts inside the box,
     * or -1f if there is no intersection.
     */
    fun intersectsRay(ray: Ray): Float {
        val dir = ray.direction
        val orig = ray.origin

        var tMin = Float.NEGATIVE_INFINITY
        var tMax = Float.POSITIVE_INFINITY

        // X slab
        if (abs(dir.x) < MATH_EPSILON) {
            if (orig.x < min.x || orig.x > max.x) return -1f
        } else {
            val invD = 1f / dir.x
            var t1 = (min.x - orig.x) * invD
            var t2 = (max.x - orig.x) * invD
            if (t1 > t2) {
                val tmp = t1; t1 = t2; t2 = tmp
            }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        // Y slab
        if (abs(dir.y) < MATH_EPSILON) {
            if (orig.y < min.y || orig.y > max.y) return -1f
        } else {
            val invD = 1f / dir.y
            var t1 = (min.y - orig.y) * invD
            var t2 = (max.y - orig.y) * invD
            if (t1 > t2) {
                val tmp = t1; t1 = t2; t2 = tmp
            }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        // Z slab
        if (abs(dir.z) < MATH_EPSILON) {
            if (orig.z < min.z || orig.z > max.z) return -1f
        } else {
            val invD = 1f / dir.z
            var t1 = (min.z - orig.z) * invD
            var t2 = (max.z - orig.z) * invD
            if (t1 > t2) {
                val tmp = t1; t1 = t2; t2 = tmp
            }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return -1f
        }

        if (tMax < 0f) return -1f
        return if (tMin >= 0f) tMin else 0f
    }

    companion object {
        val EMPTY = AABB(
            Vec3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            Vec3(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        )

        fun fromPoints(vertices: FloatArray): AABB {
            if (vertices.size < 3) return AABB(Vec3.ZERO, Vec3.ZERO)
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY

            var i = 0
            while (i + 2 < vertices.size) {
                val x = vertices[i]
                val y = vertices[i + 1]
                val z = vertices[i + 2]
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (z < minZ) minZ = z
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (z > maxZ) maxZ = z
                i += 3
            }
            return AABB(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
        }
    }
}
