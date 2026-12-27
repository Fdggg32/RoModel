package com.logosforgestudios.romodel.engine.undo

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene

/**
 * Immutable deep-copied snapshot of a [StudioScene]'s nodes and animation clips.
 */
data class SceneSnapshot(
    val label: String,
    val nodes: List<SceneNode>,
    val clips: List<AnimationClip>
)

/**
 * Bounded undo/redo history manager for RoModel scenes.
 * Stores deep-copied [SceneSnapshot] entries up to [maxSteps] (default 40) so subsequent
 * edits to meshes, transforms, rigs, or animation clips never mutate historical states.
 */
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

    /**
     * Deep-copies [scene]'s nodes and clips and pushes a [SceneSnapshot] onto the undo stack.
     * Clears the redo stack and evicts the oldest entry if the stack exceeds [maxSteps].
     */
    fun pushSnapshot(label: String, scene: StudioScene) {
        pushSnapshot(label, scene.nodes, scene.clips)
    }

    /**
     * Deep-copies [nodes] and [clips] and pushes a [SceneSnapshot] onto the undo stack.
     * Clears the redo stack and evicts the oldest entry if the stack exceeds [maxSteps].
     */
    fun pushSnapshot(
        label: String,
        nodes: List<SceneNode>,
        clips: List<AnimationClip>
    ) {
        val snapshot = createSnapshot(label, nodes, clips)
        undoStack.addLast(snapshot)
        trimToLimit(undoStack)
        redoStack.clear()
    }

    /**
     * Undoes the most recent action: saves a deep copy of [currentNodes]/[currentClips]
     * onto the redo stack and returns a deep copy of the restored [SceneSnapshot],
     * or `null` if the undo stack is empty.
     */
    fun undo(
        currentNodes: List<SceneNode>,
        currentClips: List<AnimationClip>
    ): SceneSnapshot? {
        if (undoStack.isEmpty()) return null

        val target = undoStack.removeLast()
        val redoEntry = createSnapshot(target.label, currentNodes, currentClips)
        redoStack.addLast(redoEntry)
        trimToLimit(redoStack)

        return createSnapshot(target.label, target.nodes, target.clips)
    }

    /**
     * Convenience overload that applies [undo] directly to [scene] and returns the updated
     * [StudioScene], or `null` if there is nothing to undo.
     */
    fun undo(scene: StudioScene): StudioScene? {
        val restored = undo(scene.nodes, scene.clips) ?: return null
        return scene.copy(nodes = restored.nodes, clips = restored.clips)
    }

    /**
     * Re-applies the most recently undone action: saves a deep copy of
     * [currentNodes]/[currentClips] onto the undo stack and returns a deep copy of the
     * restored [SceneSnapshot], or `null` if the redo stack is empty.
     */
    fun redo(
        currentNodes: List<SceneNode>,
        currentClips: List<AnimationClip>
    ): SceneSnapshot? {
        if (redoStack.isEmpty()) return null

        val target = redoStack.removeLast()
        val undoEntry = createSnapshot(target.label, currentNodes, currentClips)
        undoStack.addLast(undoEntry)
        trimToLimit(undoStack)

        return createSnapshot(target.label, target.nodes, target.clips)
    }

    /**
     * Convenience overload that applies [redo] directly to [scene] and returns the updated
     * [StudioScene], or `null` if there is nothing to redo.
     */
    fun redo(scene: StudioScene): StudioScene? {
        val restored = redo(scene.nodes, scene.clips) ?: return null
        return scene.copy(nodes = restored.nodes, clips = restored.clips)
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

    private fun createSnapshot(
        label: String,
        nodes: List<SceneNode>,
        clips: List<AnimationClip>
    ): SceneSnapshot = SceneSnapshot(
        label = label,
        nodes = nodes.map(::snapshotOf),
        clips = clips.map { deepCopyClip(it) }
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
