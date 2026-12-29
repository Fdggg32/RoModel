package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.logosforgestudios.romodel.engine.io.OpenSource
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AutosaveRecoveryTest {

    private lateinit var app: Application
    private lateinit var projectId: String

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        projectId = ProjectStorage.createProjectFromTemplate(app, "R", "Studio Turntable", UnitSystem.METERS).metadata.id
    }

    private val file get() = ProjectStorage.projectFile(app, projectId)
    private val recovery get() = ProjectStorage.recoveryFile(app, projectId)

    private fun open(): StudioViewModel {
        val vm = newViewModel()
        vm.loadProject(projectId)
        await("load") { vm.uiState.value.scene.metadata.id == projectId }
        return vm
    }

    private fun StudioViewModel.moveSelected(x: Float) {
        Thread.sleep(5) // the snapshot must be newer than the saved file
        updateTransform(pos = Vec3(x, 0f, 0f))
    }

    private fun savedX(nodeId: String) =
        ProjectStorage.loadProject(app, projectId)!!.findNode(nodeId)!!.transform.position.x

    @Test
    fun unsavedEditsAreRecoveredAfterAKill() {
        val vm = open()
        val node = vm.uiState.value.selectedNodeId!!
        vm.moveSelected(7f)
        advance(16_000) // the periodic snapshot runs by itself
        await("snapshot") { recovery.exists() }

        assertEquals(OpenSource.RECOVERY, ProjectStorage.openProject(app, projectId)!!.source)
        assertEquals(7f, open().uiState.value.scene.findNode(node)!!.transform.position.x, 0f)
    }

    @Test
    fun savingRemovesTheRecoverySnapshot() {
        val vm = open()
        vm.moveSelected(3f)
        vm.writeRecoverySnapshot()
        await("snapshot") { recovery.exists() }
        vm.saveProject()
        await("saved") { !recovery.exists() }
        assertEquals(OpenSource.SAVED, ProjectStorage.openProject(app, projectId)!!.source)
        assertEquals(3f, savedX(vm.uiState.value.selectedNodeId!!), 0f)
    }

    @Test
    fun autosaveSkipsAnUnchangedProject() {
        val vm = open()
        val before = file.readText()
        vm.saveProject(silent = true)
        vm.writeRecoverySnapshot()
        advance(100)
        Thread.sleep(200)
        assertEquals(before, file.readText())
        assertFalse(recovery.exists())
    }

    @Test
    fun autosaveWritesAChangedProject() {
        val vm = open()
        val node = vm.uiState.value.selectedNodeId!!
        vm.moveSelected(4f)
        vm.saveProject(silent = true)
        await("autosave") { savedX(node) == 4f }
    }

    @Test
    fun nothingIsWrittenBeforeAProjectIsOpen() {
        val count = ProjectStorage.listProjects(app).size
        val vm = newViewModel()
        vm.saveProject()
        vm.writeRecoverySnapshot()
        Thread.sleep(200)
        advance(100)
        assertEquals(count, ProjectStorage.listProjects(app).size)
    }

    @Test
    fun failedSaveKeepsEditorOpenAndAllowsRetry() {
        val vm = open()
        val node = vm.uiState.value.selectedNodeId!!
        vm.moveSelected(8f)
        val blocker = java.io.File(file.path + ".bak/blocker")
        blocker.parentFile!!.mkdirs()
        blocker.writeText("busy")
        var closed = false
        vm.closeProject { closed = true }
        await("failed save") { vm.uiState.value.statusMessage.orEmpty().startsWith("تعذر حفظ") }
        assertFalse(closed)
        assertTrue(blocker.delete())
        assertTrue(blocker.parentFile!!.delete())
        vm.closeProject { closed = true }
        await("close after retry") { closed }
        assertEquals(8f, savedX(node), 0f)
    }
}
