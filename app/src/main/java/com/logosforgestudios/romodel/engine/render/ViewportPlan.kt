package com.logosforgestudios.romodel.engine.render

import com.logosforgestudios.romodel.engine.math.Mat4
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.Transform

/**
 * The render thread owns this plan. Each upload is an immutable snapshot and a generation
 * token. The grid has a separate null key so a project id can never shadow it.
 */
internal class ViewportPlan {
    class Series {
        var missedPreview = false
    }

    class Upload(val node: SceneNode?, previous: Upload? = null) {
        // Share only a token, never a chain of old meshes. Visibility changes discard the token.
        val series: Series = previous?.takeIf {
            it.node?.mesh?.indices === node?.mesh?.indices && it.node?.material == node?.material
        }?.series ?: Series()
        val generation: Long = (previous?.generation ?: 0L) + 1L
        val id = node?.id
        fun matches(next: SceneNode): Boolean {
            val prior = node ?: return false
            if (prior === next) return true
            val a = prior.mesh ?: return false
            val b = next.mesh ?: return false
            // Edits replace immutable arrays. Skin weights do not enter the viewport GLB.
            return a.vertices === b.vertices && a.normals === b.normals && a.indices === b.indices &&
                a.uvs === b.uvs && a.vertexColors === b.vertexColors && prior.material == next.material
        }
    }

    private var project: String? = null
    private var previous = emptyMap<String, SceneNode>()
    private val wanted = LinkedHashMap<String?, Upload>()
    private val dirty = LinkedHashSet<String?>()
    private val isolated = HashSet<String?>()
    private val world = HashMap<String, Mat4>()
    var transformsChanged = false
        private set
    var structureChanged = false
        private set
    val pendingCount get() = dirty.size

    fun current(upload: Upload) = wanted[upload.id] === upload
    /**
     * With a single serial encoder a preview cannot overtake a newer upload. If multiple edits
     * arrived during encoding, show progress while keeping the latest sample queued. A single
     * correction, topology change, hide/delete or project switch invalidates the old work.
     */
    fun mayDisplay(upload: Upload): Boolean {
        val latest = wanted[upload.id] ?: return false
        return latest === upload || (upload.id in dirty && latest.series === upload.series &&
            (upload.series.missedPreview || latest.generation - upload.generation >= 2L))
    }

    /** Even if exactly one new sample arrives per job, skip at most one consecutive preview. */
    fun recordCompletion(batch: List<Upload>) {
        for (upload in batch) upload.series.missedPreview = !mayDisplay(upload)
    }

    fun matrix(id: String): Mat4 = world.getValue(id)

    fun update(scene: StudioScene, grid: Boolean, remove: (String?) -> Unit) {
        val changedProject = project != scene.metadata.id
        project = scene.metadata.id
        val nodes = scene.nodes.associateBy { it.id }
        fun drawable(node: SceneNode) = node.visible && node.type == NodeType.MESH &&
            node.mesh?.let { it.vertexCount > 0 && it.triangleCount > 0 } == true

        structureChanged = false
        val iterator = wanted.keys.iterator()
        while (iterator.hasNext()) {
            val id = iterator.next()
            val keep = if (id == null) grid else !changedProject && nodes[id]?.let(::drawable) == true
            if (!keep) {
                iterator.remove()
                dirty.remove(id)
                isolated.remove(id)
                remove(id)
                structureChanged = true
            }
        }
        transformsChanged = changedProject || nodes.size != previous.size
        for (node in scene.nodes) {
            val old = previous[node.id]
            if (old == null || old.transform != node.transform || old.parentId != node.parentId) transformsChanged = true
            if (!drawable(node)) continue
            if (wanted[node.id]?.matches(node) != true) {
                wanted[node.id] = Upload(node, wanted[node.id])
                dirty.add(node.id)
                structureChanged = true
            }
        }
        if (grid && !wanted.containsKey(null)) {
            wanted[null] = Upload(null)
            dirty.add(null)
            structureChanged = true
        }
        if (transformsChanged) {
            world.clear()
            // Include non-renderable parents, e.g. bones. Resolve each parent at most once.
            val chain = ArrayList<SceneNode>()
            val seen = HashSet<String>()
            for (node in scene.nodes) {
                if (node.id in world) continue
                chain.clear()
                seen.clear()
                var next: SceneNode? = node
                while (next != null && next.id !in world && seen.add(next.id)) {
                    chain.add(next)
                    next = next.parentId?.let { nodes[it] }
                }
                var parent = next?.let { world[it.id] }
                for (i in chain.indices.reversed()) {
                    val local = chain[i].transform.toMatrix()
                    val matrix = parent?.times(local) ?: local
                    world[chain[i].id] = matrix
                    parent = matrix
                }
            }
        }
        previous = nodes
    }

    /** Retry a failed mixed upload once per member, isolating invalid geometry without a spin loop. */
    fun retrySeparately(batch: List<Upload>) {
        if (batch.size <= 1) return
        for (item in batch) if (current(item)) {
            isolated.add(item.id)
            dirty.add(item.id)
        }
    }

    /** Limit each upload, but pack small objects together on project open. */
    fun take(): List<Upload> {
        if (dirty.isEmpty()) return emptyList()
        val batch = ArrayList<Upload>()
        var triangles = 0L
        val iterator = dirty.iterator()
        while (iterator.hasNext() && batch.size < 16) {
            val id = iterator.next()
            val request = wanted.getValue(id)
            val count = request.node?.mesh?.triangleCount ?: 0
            if (batch.isNotEmpty() && (id == null || id in isolated || triangles + count > 24_000)) break
            batch.add(request)
            iterator.remove()
            triangles += count
            if (isolated.remove(id) || id == null) break
        }
        return batch
    }

    companion object {
        // All transforms are assigned from the latest hierarchy on the render thread.
        // A short synthetic name also avoids collisions with the internal floor grid.
        fun snapshot(scene: StudioScene, batch: List<Upload>): StudioScene = scene.copy(
            nodes = batch.mapIndexedNotNull { index, request ->
                request.node?.copy(id = "part$index", parentId = null, transform = Transform())
            },
            clips = emptyList(),
            activeClipId = null
        )
    }
}
