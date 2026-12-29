package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UndoMemoryTest {

    private val vm = newViewModel().apply {
        addPrimitive("cube")
        addPrimitive("uvsphere")
    }
    private val scene get() = vm.uiState.value.scene
    private val selected get() = scene.findNode(vm.uiState.value.selectedNodeId!!)!!

    @Test
    fun undoAndRedoShareMeshArrays() {
        val meshes = scene.nodes.mapNotNull { it.mesh }
        vm.applyGizmoDelta(0, 0.5f)
        vm.commitGizmoDrag()
        repeat(3) {
            vm.undo()
            scene.nodes.mapNotNull { it.mesh }.zip(meshes).forEach { (now, before) -> assertSame(before, now) }
            vm.redo()
            scene.nodes.mapNotNull { it.mesh }.zip(meshes).forEach { (now, before) -> assertSame(before, now) }
        }
    }

    @Test
    fun aHeldSliderIsOneUndoStep() {
        val original = selected.material.roughness
        vm.setSliderActive(true)
        for (i in 1..30) {
            vm.setSliderActive(true)
            vm.updateMaterial { it.copy(roughness = i / 100f) }
        }
        vm.setSliderActive(false)
        vm.undo()
        assertEquals(original, selected.material.roughness, 0f)
        vm.redo()
        assertEquals(0.3f, selected.material.roughness, 1e-6f)
    }

    @Test
    fun separateEditsStaySeparateSteps() {
        val original = selected.material.metallic
        vm.updateMaterial { it.copy(metallic = 0.4f) }
        vm.updateMaterial { it.copy(metallic = 0.8f) }
        vm.undo()
        assertEquals(0.4f, selected.material.metallic, 0f)
        vm.undo()
        assertEquals(original, selected.material.metallic, 0f)
    }

    @Test
    fun environmentAndEffectsRoundTripThroughHistory() {
        val before = scene
        vm.applyEnvironmentPreset(com.logosforgestudios.romodel.engine.scene.EnvironmentPreset.SUNSET_WARM)
        val after = scene
        vm.togglePostProcessEnabled()
        vm.undo()
        assertEquals(after.postProcess, scene.postProcess)
        vm.undo()
        assertEquals(before.postProcess, scene.postProcess)
        org.junit.Assert.assertArrayEquals(before.ambientColor, scene.ambientColor, 0f)
        org.junit.Assert.assertArrayEquals(before.backgroundColor, scene.backgroundColor, 0f)
        vm.redo()
        assertEquals(after.postProcess, scene.postProcess)
        org.junit.Assert.assertArrayEquals(after.backgroundColor, scene.backgroundColor, 0f)
        vm.redo()
        assertEquals(!after.postProcess.enabled, scene.postProcess.enabled)
    }
}
