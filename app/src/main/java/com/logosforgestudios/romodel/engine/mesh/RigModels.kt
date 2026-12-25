package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import java.io.DataInputStream
import java.util.zip.InflaterInputStream

/** Body parts of the bundled character models, measured in studs around each part's centre. */
internal object RigModels {

    class Part(val offset: Vec3, private val positions: FloatArray, private val normals: FloatArray, private val indices: IntArray) {
        fun mesh(stud: Float): MeshData = MeshData(
            vertices = FloatArray(positions.size) { positions[it] * stud },
            normals = normals.copyOf(),
            uvs = FloatArray(positions.size / 3 * 2),
            indices = indices.copyOf()
        )
    }

    private val r6 by lazy { load("r6") }
    private val r15 by lazy { load("r15") }

    fun r6(name: String): Part = r6.getValue(name)

    fun r15(name: String): Part = r15.getValue(name)

    private fun load(rig: String): Map<String, Part> {
        val stream = checkNotNull(RigModels::class.java.getResourceAsStream("/rigs/" + rig + ".bin"))
        return DataInputStream(InflaterInputStream(stream).buffered()).use { input ->
            val parts = HashMap<String, Part>()
            repeat(input.readInt()) {
                val name = input.readUTF()
                val offset = Vec3(input.readFloat(), input.readFloat(), input.readFloat())
                val count = input.readInt()
                val positions = FloatArray(count * 3) { input.readFloat() }
                val normals = FloatArray(count * 3) { input.readFloat() }
                val indices = IntArray(input.readInt()) { input.readUnsignedShort() }
                parts[name] = Part(offset, positions, normals, indices)
            }
            parts
        }
    }
}
