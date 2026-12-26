package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PersistenceViewModelTest {

    @Test
    fun savingAfterAFailedOpenDoesNotOverwriteTheUnreadableFile() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val file = ProjectStorage.projectFile(app, "damaged")
        file.parentFile!!.mkdirs()
        file.writeText("{ broken")

        val vm = newViewModel()
        val before = vm.uiState.value.sceneVersion
        vm.loadProject("damaged")
        await("load") { vm.uiState.value.sceneVersion > before }
        assertNotEquals("damaged", vm.uiState.value.scene.metadata.id)
        vm.saveProject()
        await("save") { ProjectStorage.projectFile(app, vm.uiState.value.scene.metadata.id).exists() }
        assertEquals("{ broken", file.readText())
    }
}
