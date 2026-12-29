package com.logosforgestudios.romodel.ui.studio

import android.app.Application
import com.logosforgestudios.romodel.engine.math.Vec3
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
class AnimationViewModelTest {

    private lateinit var vm: StudioViewModel
    private lateinit var id: String

    private val state get() = vm.uiState.value
    private val clip get() = state.scene.clips.first { it.id == state.scene.activeClipId || state.scene.activeClipId == null }
    private val x get() = state.scene.findNode(id)!!.transform.position.x
    private val keyCount get() = clip.tracks.filter { it.nodeId == id }.sumOf { it.keyframes.size }

    @Before
    fun setUp() {
        vm = newViewModel()
        id = state.selectedNodeId!!
    }

    /** x = 0 at frame 0 and x = 10 at the last frame. */
    private fun keyTwoPoses(): Int {
        val last = state.totalFrames
        vm.updateTransform(pos = Vec3(0f, 0f, 0f))
        vm.insertKeyframe()
        vm.setFrame(last.toFloat())
        vm.updateTransform(pos = Vec3(10f, 0f, 0f))
        vm.insertKeyframe()
        return last
    }

    @Test
    fun insertedKeyframesDriveTheScene() {
        val last = keyTwoPoses()
        assertEquals(6, keyCount)
        vm.setFrame(0f)
        assertEquals(0f, x, 0.01f)
        vm.setFrame(last / 2f)
        assertEquals(5f, x, 0.2f)
        vm.setFrame(last.toFloat())
        assertEquals(10f, x, 0.01f)
    }

    @Test
    fun deleteKeyframeCanBeUndone() {
        keyTwoPoses()
        vm.deleteKeyframe()
        assertEquals(3, keyCount)
        vm.undo()
        assertEquals(6, keyCount)
        vm.redo()
        assertEquals(3, keyCount)
    }

    @Test
    fun deletingWhereThereIsNoKeyDoesNotAddAnUndoStep() {
        keyTwoPoses()
        vm.setFrame(7f)
        vm.deleteKeyframe()
        vm.undo() // must undo the last insert, not an empty delete
        assertEquals(3, keyCount)
    }

    @Test
    fun playbackUpdatesTheScene() {
        keyTwoPoses()
        vm.setFrame(0f)
        vm.togglePlay()
        advance(1000)
        assertTrue(state.isPlaying)
        assertTrue("frame ${state.currentFrame}", state.currentFrame > 0f)
        assertTrue("x $x", x > 0f)
        vm.togglePlay()
        assertFalse(state.isPlaying)
    }

    @Test
    fun playingAFinishedOneShotClipStartsAgain() {
        val last = keyTwoPoses()
        vm.toggleClipLoop()
        vm.setFrame(last.toFloat())
        vm.togglePlay()
        advance(500)
        assertTrue(state.isPlaying)
        assertTrue("frame ${state.currentFrame}", state.currentFrame < last)
        vm.togglePlay()
    }

    @Test
    fun changingFpsKeepsTheSameMoment() {
        val last = keyTwoPoses()
        vm.setFrame(last / 2f)
        val seconds = state.currentFrame / state.fps
        vm.setClipFps(state.fps / 2)
        assertEquals(seconds, state.currentFrame / state.fps, 0.05f)
    }

    @Test
    fun undoFpsKeepsPlaybackClockAndClipTogether() {
        val original = state.fps
        vm.setFrame(original.toFloat())
        vm.setClipFps(48)
        vm.undo()
        assertEquals(original, clip.fps)
        assertEquals(original, state.fps)
        assertEquals(1f, state.currentFrame / state.fps, 0.001f)
        vm.redo()
        assertEquals(48, clip.fps)
        assertEquals(48, state.fps)
    }
}
