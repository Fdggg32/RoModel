package com.logosforgestudios.romodel.engine.undo

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene

/** Track editable scene state without rolling back project identity or save timestamps. */
private data class SceneSnapshot(val label: String, val scene: StudioScene)

class UndoManager(
    maxSteps: Int = DEFAULT_MAX_STEPS
) {
    private val undoStack = ArrayDeque<SceneSnapshot>()
    private val redoStack = ArrayDeque<SceneSnapshot>()

    /** Lowering the limit drops the oldest steps at once. */
    var maxSteps: Int = maxSteps
        set(value) {
            field = value.coerceAtLeast(1)
            trimToLimit(undoStack)
            trimToLimit(redoStack)
        }

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoLabel: String?
        get() = undoStack.lastOrNull()?.label

    val redoLabel: String?
        get() = redoStack.lastOrNull()?.label

    fun pushSnapshot(label: String, scene: StudioScene) {
        undoStack.addLast(createSnapshot(label, scene))
        trimToLimit(undoStack)
        redoStack.clear()
    }

    fun undo(scene: StudioScene) = restore(scene, undoStack, redoStack)

    fun redo(scene: StudioScene) = restore(scene, redoStack, undoStack)

    private fun restore(
        scene: StudioScene,
        source: ArrayDeque<SceneSnapshot>,
        destination: ArrayDeque<SceneSnapshot>
    ): StudioScene? {
        val target = source.removeLastOrNull() ?: return null
        destination.addLast(createSnapshot(target.label, scene))
        trimToLimit(destination)
        return target.scene.copy(metadata = scene.metadata)
    }

    /**
     * Clears all undo and redo history.
     */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    // -------------------------------------------------------------------------
    // Deep Copy Helpers
    // -------------------------------------------------------------------------

    private fun trimToLimit(stack: ArrayDeque<SceneSnapshot>) {
        val limit = maxSteps.coerceAtLeast(1)
        while (stack.size > limit) {
            stack.removeFirst()
        }
    }

    private fun createSnapshot(label: String, scene: StudioScene) = SceneSnapshot(
        label, scene.copy(
            nodes = scene.nodes.map(::snapshotOf),
            clips = scene.clips.map(::deepCopyClip),
            ambientColor = scene.ambientColor.copyOf(),
            backgroundColor = scene.backgroundColor.copyOf(),
            postProcess = scene.postProcess.deepCopy()
        )
    )

    /** Mesh arrays are never written after creation, so snapshots share them instead of copying. */
    private fun snapshotOf(node: SceneNode): SceneNode = node.copy(mesh = null).deepCopy().copy(mesh = node.mesh)

    private fun deepCopyClip(clip: AnimationClip): AnimationClip = clip.copy(
        tracks = clip.tracks.map { track ->
            track.copy(
                keyframes = track.keyframes.map { kf ->
                    kf.copy(value = Vec3(kf.value.x, kf.value.y, kf.value.z))
                }
            )
        }
    )

    companion object {
        const val DEFAULT_MAX_STEPS = 40
    }
}
