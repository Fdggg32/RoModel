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
            assertEquals(template, scene.nodes, loaded.nodes)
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
}
