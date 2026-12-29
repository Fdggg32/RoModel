package com.logosforgestudios.romodel.engine.io

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.logosforgestudios.romodel.engine.scene.PostProcessSettings
import com.logosforgestudios.romodel.engine.scene.ToneMappingMode
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProjectStorageTest {

    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    private fun create(template: String = "Studio Turntable") =
        ProjectStorage.createProjectFromTemplate(app, "Test", template, UnitSystem.METERS)

    @Test
    fun everyTemplateSurvivesSaveAndOpen() {
        for (template in listOf("Blank", "Studio Turntable", "R6 Character Stage", "Low-Poly Terrain")) {
            val scene = create(template)
            val loaded = ProjectStorage.loadProject(app, scene.metadata.id)!!
            assertEquals(template, scene.nodes.size, loaded.nodes.size)
            for ((a, b) in scene.nodes.zip(loaded.nodes)) {
                val at = "$template/${a.name}: "
                assertEquals(at + "transform", a.transform, b.transform)
                assertEquals(at + "light", a.light, b.light)
                assertEquals(at + "bone", a.bone, b.bone)
                assertEquals(at + "material", a.material.toString(), b.material.copy(
                    baseColor = a.material.baseColor, emissiveColor = a.material.emissiveColor
                ).toString())
                assertArrayEquals(at + "baseColor", a.material.baseColor, b.material.baseColor, 1e-6f)
                assertArrayEquals(at + "emissive", a.material.emissiveColor, b.material.emissiveColor, 1e-6f)
                assertArrayEquals(at + "vertices", a.mesh?.vertices ?: FloatArray(0), b.mesh?.vertices ?: FloatArray(0), 0f)
                assertArrayEquals(at + "normals", a.mesh?.normals ?: FloatArray(0), b.mesh?.normals ?: FloatArray(0), 0f)
                assertArrayEquals(at + "uvs", a.mesh?.uvs ?: FloatArray(0), b.mesh?.uvs ?: FloatArray(0), 0f)
                assertArrayEquals(at + "indices", a.mesh?.indices ?: IntArray(0), b.mesh?.indices ?: IntArray(0))
                assertEquals(at + "weights", a.mesh?.weights, b.mesh?.weights)
                assertEquals(at + "rest of node", a.copy(mesh = null, material = b.material, transform = b.transform), b.copy(mesh = null))
            }
            assertEquals(template, scene.clips, loaded.clips)
        }
    }

    @Test
    fun postProcessingIsSaved() {
        val scene = create()
        val settings = PostProcessSettings(
            toneMapping = ToneMappingMode.AGX,
            exposure = 1.7f,
            bloomEnabled = false,
            msaaSampleCount = 8,
            fogColor = floatArrayOf(0.1f, 0.2f, 0.3f)
        )
        ProjectStorage.saveProject(app, scene.copy(postProcess = settings))
        assertEquals(settings, ProjectStorage.loadProject(app, scene.metadata.id)!!.postProcess)
    }

    @Test
    fun damagedProjectOpensItsPreviousVersionAndStaysListed() {
        val scene = create()
        val id = scene.metadata.id
        ProjectStorage.saveProject(app, scene) // second save makes a backup
        ProjectStorage.projectFile(app, id).writeText("{ broken")
        assertNotNull(ProjectStorage.loadProject(app, id))
        assertTrue(ProjectStorage.listProjects(app).any { it.id == id })
        // saving over the damaged file must keep the good backup
        ProjectStorage.saveProject(app, scene)
        assertTrue(ProjectStorage.isReadableProject(SafeFiles.backupOf(ProjectStorage.projectFile(app, id))))
    }

    @Test
    fun deletingRemovesTheBackupToo() {
        val scene = create()
        ProjectStorage.saveProject(app, scene)
        ProjectStorage.deleteProject(app, scene.metadata.id)
        assertEquals(null, ProjectStorage.loadProject(app, scene.metadata.id))
    }

    @Test
    fun failedWriteLeavesTheOldFile() {
        val target = File(folder.root, "a.romodel")
        SafeFiles.write(target, "old".toByteArray())
        // a non-empty directory where the backup belongs makes the replacement fail
        File(SafeFiles.backupOf(target), "x").apply { parentFile!!.mkdirs() }.writeText("x")
        assertThrows(IOException::class.java) { SafeFiles.write(target, "new".toByteArray()) }
        assertArrayEquals("old".toByteArray(), target.readBytes())
        assertTrue(folder.root.list()!!.none { it.endsWith(".tmp") })
    }

    @Test
    fun incompleteJsonAndInvalidGeometryUseBackupButEmptySceneIsValid() {
        val scene = create()
        val id = scene.metadata.id
        val file = ProjectStorage.projectFile(app, id)
        ProjectStorage.saveProject(app, scene)
        val root = org.json.JSONObject(file.readText())
        val original = root.remove("nodes") as org.json.JSONArray
        fun reject() {
            file.writeText(root.toString())
            assertEquals(OpenSource.BACKUP, ProjectStorage.openProject(app, id)?.source)
            assertTrue(ProjectStorage.listProjects(app).any { it.id == id })
        }
        reject()
        root.put("nodes", "wrong")
        reject()
        root.put("nodes", original)
        val mesh = (0 until original.length()).map { original.getJSONObject(it) }
            .first { it.has("mesh") }.getJSONObject("mesh")
        mesh.getJSONArray("indices").put(0, -1)
        reject()
        root.put("nodes", org.json.JSONArray())
        file.writeText(root.toString())
        assertEquals(OpenSource.SAVED, ProjectStorage.openProject(app, id)?.source)
        assertTrue(ProjectStorage.loadProject(app, id)!!.nodes.isEmpty())
    }

    @Test
    fun legacyProjectUsesItsActualFileForOpenAndDelete() {
        val scene = create("Blank")
        val id = scene.metadata.id
        val file = ProjectStorage.projectFile(app, id)
        val legacy = File(file.parentFile, "$id.rublend")
        assertTrue(file.renameTo(legacy))
        assertEquals(id, ProjectStorage.loadProject(app, id)?.metadata?.id)
        ProjectStorage.deleteProject(app, id)
        assertTrue(!legacy.exists())
    }

    @Test
    fun cloudArchiveRestoresTextureWithoutOriginalAndSkipsOlderVersions() {
        val scene = create()
        val id = scene.metadata.id
        val source = File(ProjectStorage.texturesDir(app), "initial.png")
        source.parentFile!!.mkdirs()
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        source.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        val image = source.readBytes()
        val uri = android.net.Uri.fromFile(source).toString()
        val nodes = scene.nodes.map { it.copy(material = it.material.copy(albedoTextureUri = uri)) }
        ProjectStorage.saveProject(app, scene.copy(nodes = nodes))
        val file = ProjectStorage.projectFile(app, id)
        val archive = ProjectBackup.pack(app, file)
        assertEquals(1, org.json.JSONObject(archive.toString(Charsets.UTF_8))
            .getJSONObject("embeddedTextureFiles").length())
        assertTrue(source.delete())
        ProjectStorage.deleteProject(app, id)
        assertTrue(ProjectBackup.restore(app, id, archive))
        val restored = ProjectStorage.loadProject(app, id)!!
        val local = android.net.Uri.parse(restored.nodes.first().material.albedoTextureUri!!)
        assertArrayEquals(image, File(local.path!!).readBytes())
        assertTrue(!file.readText().contains("embeddedTextureFiles"))
        val old = org.json.JSONObject(archive.toString(Charsets.UTF_8))
        old.getJSONObject("metadata").put("modifiedAtEpochMs", 1L)
        val before = file.readBytes()
        assertTrue(!ProjectBackup.restore(app, id, old.toString().toByteArray()))
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun cloudRestoreRefusesBrokenSceneWithoutReplacingLocal() {
        val id = create().metadata.id
        val file = ProjectStorage.projectFile(app, id)
        val before = file.readBytes()
        val broken = org.json.JSONObject(file.readText())
        broken.remove("nodes")
        assertThrows(org.json.JSONException::class.java) {
            ProjectBackup.restore(app, id, broken.toString().toByteArray())
        }
        assertArrayEquals(before, file.readBytes())
    }
}
