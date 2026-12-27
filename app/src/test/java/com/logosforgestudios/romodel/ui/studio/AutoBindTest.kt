package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AutoBindTest {

    @Test
    fun autoBindStoresWeightsAndUndoRemovesThem() {
        val vm = newViewModel()
        vm.addPrimitive("cube")
        val cubeId = vm.uiState.value.selectedNodeId!!
        fun weights() = vm.uiState.value.scene.findNode(cubeId)!!.mesh!!.weights
        vm.addPrimitive("bone")
        vm.selectNode(cubeId)
        assertTrue(weights().isEmpty())

        vm.autoBindSelectedRig()
        val mesh = vm.uiState.value.scene.findNode(cubeId)!!.mesh!!
        assertEquals(mesh.vertexCount, mesh.weights.size)
        assertTrue(mesh.weights.values.all { w -> kotlin.math.abs(w.sumOf { it.weight.toDouble() } - 1.0) < 1e-4 })

        vm.undo()
        assertTrue(weights().isEmpty())
        vm.redo()
        assertEquals(mesh.vertexCount, weights().size)
    }
}
