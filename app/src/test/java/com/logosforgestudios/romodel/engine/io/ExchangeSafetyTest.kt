package com.logosforgestudios.romodel.engine.io

import android.app.Application
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.AnimationTrack
import com.logosforgestudios.romodel.engine.scene.Keyframe
import com.logosforgestudios.romodel.engine.scene.EasingType
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.scene.MaterialData
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ExchangeSafetyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun actualReadLimitWorksAtBoundaryForBothStreamMethods() {
        val input = ImportLimits.bounded(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3)
        assertEquals(1, input.read())
        assertArrayEquals(byteArrayOf(2, 3), input.readBytes())
        assertThrows(IllegalArgumentException::class.java) {
            ImportLimits.bounded(ByteArrayInputStream(ByteArray(5)), 4).readBytes()
        }
    }

    @Test
    fun xmlAcceptsRobloxButRejectsDoctypeAndExcessiveDepth() {
        val valid = "<roblox><Item class=\"Part\"/></roblox>"
        assertEquals(1, ImportLimits.xml(valid.byteInputStream()).getElementsByTagName("Item").length)
        assertThrows(IllegalArgumentException::class.java) {
            ImportLimits.xml(("<!DOCTYPE roblox>" + valid).byteInputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            ImportLimits.xml(("<x>".repeat(65) + "</x>".repeat(65)).byteInputStream())
        }
    }

    @Test
    fun rejectsBadNumbersAndReferencesButKeepsNegativeObjIndices() {
        val obj = "v 0 0 0\nv 1 0 0\nv 0 1 0\nf -3 -2 -1"
        assertEquals(1, ModelExchange.importObj(obj.byteInputStream(), "a.obj").triangleCount)
        assertThrows(IllegalStateException::class.java) {
            ModelExchange.importObj(obj.replace("1 0 0", "NaN 0 0").byteInputStream(), "bad.obj")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ModelExchange.importObj(obj.replace("-3", "-4").byteInputStream(), "bad.obj")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ModelExchange.importStl(ByteArray(90))
        }
        val stl = ByteBuffer.allocate(134).order(ByteOrder.LITTLE_ENDIAN)
        stl.putInt(80, 1)
        stl.putFloat(96, Float.POSITIVE_INFINITY)
        assertThrows(IllegalArgumentException::class.java) { ModelExchange.importStl(stl.array()) }
    }

    @Test
    fun exportedGlbHasEmbeddedPngAndVertexColors() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val source = folder.newFile("texture.png")
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.RED)
        source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val box = PrimitiveGenerator.createBox(1f, 1f, 1f)
        val scene = StudioScene(nodes = listOf(SceneNode(
            name = "cube",
            mesh = box.copy(vertexColors = FloatArray(box.vertexCount * 4) { 0.75f }),
            material = MaterialData(albedoTextureUri = Uri.fromFile(source).toString())
        )))
        val output = File(folder.root, "textured.glb")
        val bytes = ModelExchange.exportGlb(scene, output, app).readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val length = buffer.getInt(12)
        val json = JSONObject(String(bytes, 20, length, Charsets.UTF_8))
        val color = json.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives")
            .getJSONObject(0).getJSONObject("attributes").getInt("COLOR_0")
        val accessor = json.getJSONArray("accessors").getJSONObject(color)
        assertEquals("VEC4", accessor.getString("type"))
        assertEquals(box.vertexCount, accessor.getInt("count"))
        val image = json.getJSONArray("images").getJSONObject(0)
        assertEquals("image/png", image.getString("mimeType"))
        val view = json.getJSONArray("bufferViews").getJSONObject(image.getInt("bufferView"))
        val start = 28 + length + view.optInt("byteOffset", 0)
        assertArrayEquals(byteArrayOf(-119, 80, 78, 71), bytes.copyOfRange(start, start + 4))
    }

    @Test
    fun glbSamplesEasingAndPreservesHeldMotion() {
        val keys = listOf(Keyframe(0f, Vec3.ZERO, EasingType.EASE_IN), Keyframe(1f, Vec3.ONE))
        val track = AnimationTrack("object", "position", keys)
        val sampled = ModelExchange.exportKeys(track, 24)
        assertEquals(25, sampled.size)
        assertEquals(0.125f, sampled[12].value.x, 0.00001f)
        val hold = listOf(keys.first().copy(easing = EasingType.STEP), keys.last())
        assertEquals(hold, ModelExchange.exportKeys(track.copy(keyframes = hold), 24))
    }

    @Test fun viewportEncodesOnlyTheEditedMeshAndHasExactChunkLengths() {
        val box = PrimitiveGenerator.createBox(2f, 2f, 2f)
        val scene = StudioScene(nodes = List(32) { SceneNode(id = "n$it", name = "box", mesh = box) })
        val plan = com.logosforgestudios.romodel.engine.render.ViewportPlan()
        plan.update(scene, false) {}
        while (plan.pendingCount > 0) plan.take()
        val edited = scene.copy(nodes = scene.nodes.map {
            if (it.id == "n4") it.copy(material = it.material.copy(roughness = 0.25f)) else it
        })
        plan.update(edited, true) {}
        fun encode(grid: Boolean): ByteArray {
            val snapshot = com.logosforgestudios.romodel.engine.render.ViewportPlan.snapshot(edited, plan.take())
            val bytes = ModelExchange.exportGlbToBytes(snapshot, useNodeIdsAsNames = true, includeStudioGrid = grid)
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(bytes.size, header.getInt(8))
            val length = header.getInt(12)
            assertEquals(bytes.size, 28 + length + header.getInt(20 + length))
            val json = JSONObject(String(bytes, 20, length, Charsets.UTF_8))
            assertFalse(json.has("animations"))
            val nodes = json.getJSONArray("nodes")
            assertEquals(1, nodes.length())
            assertEquals(if (grid) "__ROMODEL_FLOOR_GRID__" else "part0", nodes.getJSONObject(0).getString("name"))
            return bytes
        }
        val part = encode(false)
        val full = ModelExchange.exportGlbToBytes(edited)
        assertTrue("part=${part.size} full=${full.size}", part.size * 10 < full.size)
        encode(true)
    }
}
