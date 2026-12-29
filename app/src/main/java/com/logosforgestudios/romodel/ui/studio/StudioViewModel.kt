package com.logosforgestudios.romodel.ui.studio

import com.logosforgestudios.romodel.engine.scene.Keyframe
import com.logosforgestudios.romodel.engine.scene.AnimationTrack
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.logosforgestudios.romodel.engine.anim.AnimationEngine
import com.logosforgestudios.romodel.engine.io.ModelExchange
import com.logosforgestudios.romodel.engine.io.ImportLimits
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import com.logosforgestudios.romodel.engine.io.OpenSource
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import com.logosforgestudios.romodel.engine.math.Quat
import com.logosforgestudios.romodel.engine.math.Mat4
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.mesh.ElementEditing
import com.logosforgestudios.romodel.engine.mesh.ElementKind
import com.logosforgestudios.romodel.engine.mesh.MeshElement
import com.logosforgestudios.romodel.engine.mesh.MergeDissolve
import com.logosforgestudios.romodel.engine.mesh.HalfEdgeMesh
import com.logosforgestudios.romodel.engine.mesh.LoopCut
import com.logosforgestudios.romodel.engine.mesh.VoxelRemesh
import com.logosforgestudios.romodel.engine.mesh.MeshBoolean
import com.logosforgestudios.romodel.engine.mesh.BooleanOp
import com.logosforgestudios.romodel.engine.mesh.CatmullClark
import com.logosforgestudios.romodel.engine.mesh.EdgeBevel
import com.logosforgestudios.romodel.engine.mesh.Bridge
import com.logosforgestudios.romodel.engine.mesh.KnifeStroke
import com.logosforgestudios.romodel.engine.mesh.Knife
import com.logosforgestudios.romodel.engine.mesh.Axis
import com.logosforgestudios.romodel.engine.mesh.MeshOperations
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.mesh.UvProjectionMode
import com.logosforgestudios.romodel.engine.rig.RiggingEngine
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.EasingType
import com.logosforgestudios.romodel.engine.scene.EnvironmentPreset
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import com.logosforgestudios.romodel.engine.scene.InteractionMode
import com.logosforgestudios.romodel.engine.scene.LightData
import com.logosforgestudios.romodel.engine.scene.LightKind
import com.logosforgestudios.romodel.engine.scene.MaterialData
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.PostProcessSettings
import com.logosforgestudios.romodel.engine.scene.ProjectMetadata
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.SculptBrush
import com.logosforgestudios.romodel.engine.scene.SculptFalloff
import com.logosforgestudios.romodel.engine.scene.ShadingMode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.engine.scene.ToneMappingMode
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.undo.UndoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

enum class InspectorTab(val label: String) {
    OUTLINER("العناصر"),
    POST_FX("المؤثرات"),
    TRANSFORM("الموضع والحجم"),
    MATERIAL("المادة"),
    SCULPT("نحت"),
    RIG("الهيكل")
}

/** Picked elements, tied to the node and triangle list they were picked on. */
data class ElementSelection(val nodeId: String, val triangles: IntArray, val elements: List<MeshElement>)

fun InteractionMode.elementKind(): ElementKind? = when (this) {
    InteractionMode.EDIT_VERTEX -> ElementKind.VERTEX
    InteractionMode.EDIT_EDGE -> ElementKind.EDGE
    InteractionMode.EDIT_FACE -> ElementKind.FACE
    else -> null
}

data class StudioUiState(
    val scene: StudioScene,
    val selectedNodeId: String? = null,
    val elementSelection: ElementSelection? = null,
    /** While on, a one finger drag in edit mode cuts the mesh instead of orbiting. */
    val knifeActive: Boolean = false,
    val bevelSegments: Int = 2,
    val remeshResolution: Int = 32,
    val multiSelect: Boolean = false,
    val extraSelectedIds: Set<String> = emptySet(),
    val shadingMode: ShadingMode = ShadingMode.PBR,
    val interactionMode: InteractionMode = InteractionMode.OBJECT,
    val gizmoTool: GizmoTool = GizmoTool.MOVE,
    val sculptBrush: SculptBrush = SculptBrush.DRAW,
    val sculptRadius: Float = 0.65f,
    val sculptStrength: Float = 0.28f,
    val sculptInvert: Boolean = false,
    val sculptSymmetryX: Boolean = false,
    val sculptSymmetryY: Boolean = false,
    val sculptSymmetryZ: Boolean = false,
    val sculptFalloff: SculptFalloff = SculptFalloff.SMOOTH,
    val activeTab: InspectorTab = InspectorTab.OUTLINER,
    val inspectorExpanded: Boolean = false,
    val timelineExpanded: Boolean = false,
    val currentFrame: Float = 0f,
    val isPlaying: Boolean = false,
    val autoKey: Boolean = false,
    val fps: Int = 60,
    val renderFps: Int = 60,
    val gizmoSensitivity: Float = 1.0f,
    val snapToGrid: Boolean = false,
    val gridStep: Float = 0.5f,
    val angleSnapDeg: Float = 15.0f,
    val postProcessSelected: Boolean = false,
    val showGrid: Boolean = true,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val statusMessage: String? = null,
    val sceneVersion: Int = 0
) {
    /** The picked elements that still apply to the current node, mode and mesh. */
    val activeElements: List<MeshElement>
        get() {
            val selection = elementSelection ?: return emptyList()
            val kind = interactionMode.elementKind() ?: return emptyList()
            if (selection.nodeId != selectedNodeId) return emptyList()
            val mesh = scene.findNode(selection.nodeId)?.mesh ?: return emptyList()
            if (!mesh.indices.contentEquals(selection.triangles)) return emptyList()
            return selection.elements.filter { it.kind == kind }
        }

    val showInspector: Boolean
        get() = inspectorExpanded

    val showTimeline: Boolean
        get() = timelineExpanded

    val showWireframeOverlay: Boolean
        get() = shadingMode == ShadingMode.WIREFRAME

    val totalFrames: Int
        get() {
            val activeClip = scene.activeClipId?.let { id -> scene.clips.firstOrNull { it.id == id } }
                ?: scene.clips.firstOrNull()
            val duration = activeClip?.durationSec?.coerceAtLeast(0.1f) ?: 4.0f
            return (duration * fps.coerceIn(1, 120)).roundToInt().coerceAtLeast(1)
        }
}

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val undoManager = UndoManager()
    private var playbackJob: Job? = null
    private var gizmoDragUndoCaptured = false
    private var sculptStrokeUndoCaptured = false
    private var lastSculptLocalHit: Vec3? = null
    private var previousNonWireframeShading: ShadingMode = ShadingMode.PBR

    private val initialScene: StudioScene = createStarterScene()
    private val _uiState = MutableStateFlow(
        StudioUiState(
            scene = initialScene,
            selectedNodeId = initialScene.nodes.firstOrNull { it.type == NodeType.MESH }?.id,
            fps = initialScene.clips.firstOrNull()?.fps ?: DEFAULT_FPS
        )
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    // A pending result is rendered separately. Project save, recovery and history still see the original.
    class MeshPreview internal constructor(
        val scene: StudioScene,
        val label: String,
        val triangles: Int,
        val showEdges: Boolean,
        internal val source: List<SceneNode>,
        internal val revision: Int,
        internal val commit: () -> Unit
    )

    private val pending = MutableStateFlow<MeshPreview?>(null)
    val meshPreview: StateFlow<MeshPreview?> = pending.asStateFlow()

    fun cancelMeshPreview() { pending.value = null }

    fun confirmMeshPreview() {
        val candidate = pending.value ?: return
        pending.value = null
        val state = _uiState.value
        if (candidate.revision != state.sceneVersion || candidate.source !== state.scene.nodes ||
            state.scene.metadata.id != candidate.scene.metadata.id) {
            return setStatus("تغيّر المشهد. أعد المعاينة قبل التطبيق")
        }
        candidate.commit()
    }

    private fun presentResult(
        preview: Boolean, node: SceneNode, mesh: MeshData, label: String,
        hidden: SceneNode? = null, showEdges: Boolean = false, commit: () -> Unit
    ) {
        if (!preview) return commit()
        val state = _uiState.value
        val scene = state.scene.copy(nodes = state.scene.nodes.map {
            when (it.id) {
                node.id -> it.copy(mesh = mesh)
                hidden?.id -> it.copy(visible = false)
                else -> it
            }
        })
        pending.value = MeshPreview(scene, label, mesh.triangleCount, showEdges, state.scene.nodes, state.sceneVersion, commit)
        clearStatusMessage()
    }

    /** Optional hook registered by the active viewport to frame the camera on demand. */
    var onFrameCameraRequest: (() -> Unit)? = null

    // -------------------------------------------------------------------------
    // Project Persistence
    // -------------------------------------------------------------------------

    private var projectSession = 0L

    private var closing = false

    fun closeProject(onClosed: () -> Unit) {
        if (closing) return
        cancelMeshPreview()
        stopPlayback()
        val session = ++projectSession // Invalidate pending imports and loads.
        val scene = _uiState.value.scene
        if (!projectLoaded || scene === savedScene) {
            projectLoaded = false
            onClosed()
            return
        }
        closing = true
        setStatus("جارٍ حفظ المشروع")
        viewModelScope.launch {
            val result = withContext(storageDispatcher) {
                runCatching { ProjectStorage.saveProject(getApplication(), scene) }
            }
            if (session != projectSession) return@launch
            closing = false
            if (result.isFailure) {
                setStatus("تعذر حفظ المشروع. بقيت التعديلات مفتوحة، حاول مجددًا")
            } else if (_uiState.value.scene !== scene) {
                setStatus("تغيّر المشروع أثناء الحفظ. أعد الحفظ قبل المغادرة")
            } else {
                projectLoaded = false
                savedScene = scene
                onClosed()
            }
        }
    }

    /** False until a project is open, so the placeholder scene is never written to disk. */
    private var projectLoaded = false
    private var savedScene: StudioScene? = null
    private var snapshotScene: StudioScene? = null

    /** One writer at a time, in request order: an older scene can never land after a newer one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val storageDispatcher = Dispatchers.IO.limitedParallelism(1)

    init {
        viewModelScope.launch {
            while (isActive) {
                delay(RECOVERY_INTERVAL_MS)
                writeRecoverySnapshot()
            }
        }
    }

    /** Keeps unsaved work recoverable if the app is killed. Cheap no-op when nothing changed. */
    internal fun writeRecoverySnapshot() {
        val scene = _uiState.value.scene
        if (!projectLoaded || closing || scene === savedScene || scene === snapshotScene) return
        val session = projectSession
        snapshotScene = scene
        viewModelScope.launch {
            val result = withContext(storageDispatcher) {
                runCatching { ProjectStorage.saveAutosave(getApplication(), scene) }
            }
            if (session != projectSession) return@launch
            if (result.isFailure) {
                snapshotScene = null
                setStatus("تعذر الحفظ الاحتياطي: ${result.exceptionOrNull()?.message ?: ""}")
            }
        }
    }

    fun loadProject(projectId: String) {
        cancelMeshPreview()
        val session = ++projectSession
        stopPlayback()
        gizmoDragUndoCaptured = false
        sculptStrokeUndoCaptured = false
        undoManager.clear()
        closing = false
        snapshotScene = null
        savedScene = null
        projectLoaded = false

        viewModelScope.launch {
            val opened = withContext(storageDispatcher) {
                runCatching {
                    ProjectStorage.openProject(getApplication(), projectId)
                }.getOrNull()
            }
            if (session != projectSession) return@launch
            val loaded = opened?.scene

            val resolvedScene = ensureActiveClip(
                loaded ?: if (ProjectStorage.projectFile(getApplication(), projectId).exists()) {
                    createStarterScene() // new id: the unreadable file stays untouched
                } else {
                    createStarterScene(projectId = projectId)
                }
            )
            val firstSelectable = resolvedScene.nodes.firstOrNull { it.type == NodeType.MESH }?.id
                ?: resolvedScene.nodes.firstOrNull()?.id
            val clipFps = getActiveClip(resolvedScene)?.fps?.coerceIn(1, 120) ?: DEFAULT_FPS

            _uiState.update { state ->
                state.copy(
                    scene = resolvedScene,
                    selectedNodeId = firstSelectable,
                    extraSelectedIds = emptySet(),
                    currentFrame = 0f,
                    isPlaying = false,
                    fps = clipFps,
                    canUndo = undoManager.canUndo,
                    canRedo = undoManager.canRedo,
                    statusMessage = when (opened?.source) {
                        OpenSource.SAVED -> "تم فتح \"${resolvedScene.metadata.name}\""
                        OpenSource.RECOVERY -> "تمت استعادة التعديلات غير المحفوظة"
                        OpenSource.BACKUP -> "الملف تالف: فُتحت النسخة السابقة"
                        null -> "تم إنشاء مشهد جديد"
                    },
                    sceneVersion = state.sceneVersion + 1
                )
            }
            // Recovered or backup content still needs writing to the project file.
            savedScene = if (opened?.source == OpenSource.SAVED) _uiState.value.scene else null
            projectLoaded = true
        }
    }

    fun saveProject(silent: Boolean = false) {
        if (!projectLoaded || closing) return
        if (silent && _uiState.value.scene === savedScene) return
        val session = projectSession
        val snapshot = _uiState.value.scene.let { current ->
            current.copy(
                metadata = current.metadata.copy(
                    modifiedAtEpochMs = System.currentTimeMillis()
                )
            )
        }
        _uiState.update { it.copy(scene = snapshot) }

        viewModelScope.launch {
            val result = withContext(storageDispatcher) {
                runCatching {
                    ProjectStorage.saveProject(getApplication(), snapshot)
                }
            }
            if (session != projectSession) return@launch
            if (result.isSuccess) savedScene = snapshot
            _uiState.update { state ->
                state.copy(
                    statusMessage = if (silent && result.isSuccess) {
                        state.statusMessage
                    } else if (result.isSuccess) {
                        "تم حفظ \"${snapshot.metadata.name}\""
                    } else {
                        "تعذر الحفظ: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                    }
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Outliner & Hierarchy Management
    // -------------------------------------------------------------------------

    fun selectNode(id: String?) {
        gizmoDragUndoCaptured = false
        sculptStrokeUndoCaptured = false
        _uiState.update { state ->
            val validId = id?.takeIf { targetId -> state.scene.findNode(targetId) != null }
            val primary = state.selectedNodeId
            val extras = state.extraSelectedIds
            when {
                !state.multiSelect || validId == null -> state.copy(
                    selectedNodeId = validId, extraSelectedIds = emptySet(), postProcessSelected = false
                )
                validId == primary -> state.copy(
                    selectedNodeId = extras.lastOrNull(),
                    extraSelectedIds = extras - setOfNotNull(extras.lastOrNull()),
                    postProcessSelected = false
                )
                validId in extras -> state.copy(extraSelectedIds = extras - validId, postProcessSelected = false)
                else -> state.copy(
                    selectedNodeId = validId,
                    extraSelectedIds = extras + setOfNotNull(primary),
                    postProcessSelected = false
                )
            }
        }
    }

    fun toggleMultiSelect() {
        _uiState.update { state ->
            val on = !state.multiSelect
            state.copy(
                multiSelect = on,
                extraSelectedIds = if (on) state.extraSelectedIds else emptySet(),
                statusMessage = if (on) "تحديد متعدد: اضغط على المجسمات" else "تم إيقاف التحديد المتعدد"
            )
        }
    }

    /** Every selected node, without the ones already inside another selected node. */
    private fun selectedTargets(state: StudioUiState): List<SceneNode> {
        val ids = LinkedHashSet<String>()
        state.selectedNodeId?.let { ids.add(it) }
        ids.addAll(state.extraSelectedIds)
        return ids.mapNotNull { state.scene.findNode(it) }.filter { node ->
            var parent = node.parentId
            var steps = 0
            while (parent != null && parent !in ids && steps < 64) {
                parent = state.scene.findNode(parent)?.parentId
                steps++
            }
            parent == null || parent !in ids
        }
    }

    private fun deleteMany(targets: List<SceneNode>) {
        val state = _uiState.value
        val idsToRemove = targets.filter { !it.locked }
            .flatMap { collectSubtreeIds(state.scene, it.id) }.toSet()
        if (idsToRemove.isEmpty()) return
        mutateScene(
            undoLabel = "حذف المحدد",
            newSelectedId = null,
            updateSelection = true,
            status = "تم الحذف: ${idsToRemove.size}"
        ) { scene ->
            scene.copy(
                nodes = scene.nodes.filterNot { it.id in idsToRemove },
                clips = scene.clips.map { clip ->
                    clip.copy(tracks = clip.tracks.filterNot { it.nodeId in idsToRemove })
                }
            )
        }
    }

    private fun duplicateMany(targets: List<SceneNode>) {
        val state = _uiState.value
        var scene = state.scene
        val newRoots = ArrayList<String>()
        for (root in targets) {
            val ids = collectSubtreeIds(state.scene, root.id)
            val originals = state.scene.nodes.filter { it.id in ids }
            val remap = originals.associate { it.id to UUID.randomUUID().toString() }
            val copies = originals.map { original ->
                val copy = original.deepCopy(newId = remap.getValue(original.id))
                if (original.id == root.id) {
                    copy.copy(
                        name = generateUniqueName(scene, "${original.name}_Copy"),
                        parentId = original.parentId,
                        transform = copy.transform.copy(
                            position = copy.transform.position + Vec3(0.5f, 0f, 0.5f)
                        )
                    )
                } else {
                    copy.copy(parentId = original.parentId?.let { remap[it] ?: it })
                }
            }
            scene = scene.copy(nodes = scene.nodes + copies)
            newRoots.add(remap.getValue(root.id))
        }
        if (newRoots.isEmpty()) return
        val result = scene
        mutateScene(undoLabel = "نسخ المحدد", status = "تم النسخ: ${newRoots.size}") { result }
        _uiState.update {
            it.copy(selectedNodeId = newRoots.first(), extraSelectedIds = newRoots.drop(1).toSet())
        }
    }

    fun selectPostProcess() {
        gizmoDragUndoCaptured = false
        sculptStrokeUndoCaptured = false
        _uiState.update { state ->
            state.copy(
                postProcessSelected = true,
                activeTab = InspectorTab.POST_FX,
                inspectorExpanded = true
            )
        }
    }

    fun renameNode(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return

        mutateScene(undoLabel = "إعادة تسمية", status = "الاسم الجديد \"$trimmed\"") { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == id) node.copy(name = trimmed) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun toggleVisibility(nodeId: String) {
        val target = _uiState.value.scene.findNode(nodeId) ?: return
        val nextVisible = !target.visible
        mutateScene(
            undoLabel = if (nextVisible) "إظهار ${target.name}" else "إخفاء ${target.name}"
        ) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == nodeId) node.copy(visible = !node.visible) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun toggleNodeVisibility(id: String) = toggleVisibility(id)

    fun toggleLock(id: String) {
        mutateScene(undoLabel = null) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == id) node.copy(locked = !node.locked) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun toggleNodeLocked(id: String) = toggleLock(id)

    fun deleteSelected() {
        if (_uiState.value.extraSelectedIds.isNotEmpty()) {
            deleteMany(selectedTargets(_uiState.value))
            return
        }
        val selectedId = _uiState.value.selectedNodeId ?: return
        deleteNode(selectedId)
    }

    fun deleteNode(nodeId: String) {
        val state = _uiState.value
        val target = state.scene.findNode(nodeId) ?: return
        if (target.locked) {
            setStatus("\"${target.name}\" مقفل")
            return
        }

        val idsToRemove = collectSubtreeIds(state.scene, nodeId)
        val clearSelection = state.selectedNodeId in idsToRemove
        mutateScene(
            undoLabel = "حذف ${target.name}",
            newSelectedId = if (clearSelection) null else state.selectedNodeId,
            updateSelection = clearSelection,
            status = "تم حذف \"${target.name}\""
        ) { scene ->
            val remainingNodes = scene.nodes.filterNot { it.id in idsToRemove }
            val cleanedClips = scene.clips.map { clip ->
                clip.copy(tracks = clip.tracks.filterNot { it.nodeId in idsToRemove })
            }
            scene.copy(nodes = remainingNodes, clips = cleanedClips)
        }
    }

    fun duplicateSelected() {
        if (_uiState.value.extraSelectedIds.isNotEmpty()) {
            duplicateMany(selectedTargets(_uiState.value))
            return
        }
        val selectedId = _uiState.value.selectedNodeId ?: return
        duplicateNode(selectedId)
    }

    fun duplicateNode(nodeId: String) {
        val state = _uiState.value
        val rootNode = state.scene.findNode(nodeId) ?: return

        val subtreeIds = collectSubtreeIds(state.scene, nodeId)
        val subtreeNodes = state.scene.nodes.filter { it.id in subtreeIds }
        val idRemap = subtreeNodes.associate { it.id to UUID.randomUUID().toString() }

        val duplicatedNodes = subtreeNodes.map { original ->
            val newId = idRemap.getValue(original.id)
            val isRoot = original.id == nodeId
            val remappedParent = if (isRoot) {
                original.parentId
            } else {
                original.parentId?.let { idRemap[it] ?: it }
            }
            val copy = original.deepCopy(newId = newId)
            if (isRoot) {
                copy.copy(
                    name = generateUniqueName(state.scene, "${original.name}_Copy"),
                    parentId = remappedParent,
                    transform = copy.transform.copy(
                        position = copy.transform.position + Vec3(0.5f, 0f, 0.5f)
                    )
                )
            } else {
                copy.copy(parentId = remappedParent)
            }
        }

        val newRootId = idRemap.getValue(nodeId)
        mutateScene(
            undoLabel = "نسخ ${rootNode.name}",
            newSelectedId = newRootId,
            updateSelection = true,
            status = "تم نسخ \"${rootNode.name}\""
        ) { scene ->
            scene.copy(nodes = scene.nodes + duplicatedNodes)
        }
    }

    fun reparentNode(nodeId: String, newParentId: String?) {
        val state = _uiState.value
        val node = state.scene.findNode(nodeId) ?: return
        if (nodeId == newParentId) return
        if (newParentId != null) {
            if (state.scene.findNode(newParentId) == null) return
            val subtreeIds = collectSubtreeIds(state.scene, nodeId)
            if (newParentId in subtreeIds) {
                setStatus("لا يمكن نقل العنصر داخل نفسه")
                return
            }
        }

        mutateScene(
            undoLabel = "نقل ${node.name}",
            status = if (newParentId == null) {
                "تم نقل \"${node.name}\" إلى جذر المشهد"
            } else {
                val parentName = state.scene.findNode(newParentId)?.name ?: "parent"
                "تم وضع \"${node.name}\" داخل \"$parentName\""
            }
        ) { scene ->
            val updatedNodes = scene.nodes.map { n ->
                if (n.id == nodeId) n.copy(parentId = newParentId) else n
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    // -------------------------------------------------------------------------
    // Object & Rig Creation
    // -------------------------------------------------------------------------

    fun addObject(kind: String) = addPrimitive(kind)

    fun addPrimitive(typeId: String) {
        addPrimitiveInternal(typeId = typeId, parentId = null)
    }

    fun addChildPrimitive(parentId: String, typeId: String) {
        addPrimitiveInternal(typeId = typeId, parentId = parentId)
    }

    fun addCustomPart(
        name: String,
        shape: String,
        width: Float,
        height: Float,
        depth: Float,
        segments: Int,
        wallThickness: Float,
        parentId: String? = null
    ) {
        val state = _uiState.value
        val scene = state.scene
        val validParentId = parentId?.takeIf { scene.findNode(it) != null }
        val safeW = width.coerceIn(0.05f, 100f)
        val safeH = height.coerceIn(0.05f, 100f)
        val safeD = depth.coerceIn(0.05f, 100f)
        val safeSegs = segments.coerceIn(3, 64)
        val safeWall = wallThickness.coerceIn(0.02f, 10f)

        val mesh = PrimitiveGenerator.createCustomPart(
            shape = shape,
            width = safeW,
            height = safeH,
            depth = safeD,
            segments = safeSegs,
            wallThickness = safeWall
        )
        val baseName = name.trim().ifEmpty { shape.trim().ifEmpty { "CustomPart" } }
        val node = SceneNode(
            id = UUID.randomUUID().toString(),
            name = generateUniqueName(scene, baseName),
            type = NodeType.MESH,
            parentId = validParentId,
            transform = Transform(position = Vec3(0f, safeH * 0.5f, 0f)),
            mesh = mesh,
            material = MaterialData(name = "${baseName}_Mat"),
            metadata = mapOf(
                "customPartShape" to shape,
                "dimensions" to "${safeW}x${safeH}x${safeD}"
            )
        )

        mutateScene(
            undoLabel = "إضافة ${node.name}",
            newSelectedId = node.id,
            updateSelection = true,
            status = "تمت إضافة \"${node.name}\""
        ) { current ->
            current.copy(nodes = current.nodes + node)
        }
    }

    private fun addPrimitiveInternal(typeId: String, parentId: String?) {
        val state = _uiState.value
        val scene = state.scene
        val normalized = typeId.trim()
        val validParentId = parentId?.takeIf { scene.findNode(it) != null }

        val addedNodes: List<SceneNode> = when (normalized.lowercase(Locale.US)) {
            "cube", "box" -> listOf(
                createMeshNode(scene, "Cube", PrimitiveGenerator.createCube(), parentId = validParentId)
            )
            "uvsphere", "sphere" -> listOf(
                createMeshNode(scene, "UVSphere", PrimitiveGenerator.createUVSphere(), parentId = validParentId)
            )
            "icosphere" -> listOf(
                createMeshNode(scene, "IcoSphere", PrimitiveGenerator.createIcoSphere(), parentId = validParentId)
            )
            "cylinder" -> listOf(
                createMeshNode(scene, "Cylinder", PrimitiveGenerator.createCylinder(), parentId = validParentId)
            )
            "cone" -> listOf(
                createMeshNode(scene, "Cone", PrimitiveGenerator.createCone(), parentId = validParentId)
            )
            "torus" -> listOf(
                createMeshNode(scene, "Torus", PrimitiveGenerator.createTorus(), parentId = validParentId)
            )
            "plane" -> listOf(
                createMeshNode(scene, "Plane", PrimitiveGenerator.createPlane(), parentId = validParentId)
            )
            "capsule" -> listOf(
                createMeshNode(scene, "Capsule", PrimitiveGenerator.createCapsule(), parentId = validParentId)
            )
            "pyramid" -> listOf(
                createMeshNode(scene, "Pyramid", PrimitiveGenerator.createPyramid(), parentId = validParentId)
            )
            "wedge" -> listOf(
                createMeshNode(scene, "Wedge", PrimitiveGenerator.createWedge(), parentId = validParentId)
            )
            "cornerwedge" -> listOf(
                createMeshNode(scene, "CornerWedge", PrimitiveGenerator.createCornerWedge(), parentId = validParentId)
            )
            "arch" -> listOf(
                createMeshNode(scene, "Arch", PrimitiveGenerator.createArch(), parentId = validParentId)
            )
            "stairs" -> listOf(
                createMeshNode(scene, "Stairs", PrimitiveGenerator.createStairs(), parentId = validParentId)
            )
            "pipe" -> listOf(
                createMeshNode(scene, "Pipe", PrimitiveGenerator.createPipe(), parentId = validParentId)
            )
            "gear" -> listOf(
                createMeshNode(scene, "Gear", PrimitiveGenerator.createGear(), parentId = validParentId)
            )
            "hollowbox" -> listOf(
                createMeshNode(scene, "HollowBox", PrimitiveGenerator.createHollowBox(), parentId = validParentId)
            )
            "terrain" -> listOf(
                createMeshNode(
                    scene = scene,
                    baseName = "Terrain",
                    mesh = PrimitiveGenerator.createTerrainGrid(),
                    material = MaterialData(
                        name = "TerrainMaterial",
                        baseColor = floatArrayOf(0.36f, 0.52f, 0.34f, 1.0f),
                        roughness = 0.85f,
                        metallic = 0.0f
                    ),
                    parentId = validParentId
                )
            )
            "pointlight" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "PointLight"),
                    type = NodeType.LIGHT,
                    parentId = validParentId,
                    transform = Transform(position = Vec3(0f, 3.0f, 0f)),
                    light = LightData(
                        kind = LightKind.POINT,
                        color = floatArrayOf(1.0f, 0.96f, 0.90f),
                        intensity = 2.0f,
                        range = 18.0f,
                        castShadows = true
                    )
                )
            )
            "directionallight" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "DirectionalLight"),
                    type = NodeType.LIGHT,
                    parentId = validParentId,
                    transform = Transform(
                        position = Vec3(4f, 6f, 4f),
                        rotationDeg = Vec3(-45f, 35f, 0f)
                    ),
                    light = LightData(
                        kind = LightKind.DIRECTIONAL,
                        color = floatArrayOf(1.0f, 0.98f, 0.94f),
                        intensity = 1.6f,
                        range = 50.0f,
                        castShadows = true
                    )
                )
            )
            "spotlight" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "SpotLight"),
                    type = NodeType.LIGHT,
                    parentId = validParentId,
                    transform = Transform(
                        position = Vec3(0f, 4.0f, 3.0f),
                        rotationDeg = Vec3(-50f, 0f, 0f)
                    ),
                    light = LightData(
                        kind = LightKind.SPOT,
                        color = floatArrayOf(1.0f, 0.95f, 0.88f),
                        intensity = 3.0f,
                        range = 22.0f,
                        spotInnerAngleDeg = 20.0f,
                        spotOuterAngleDeg = 40.0f,
                        castShadows = true
                    )
                )
            )
            "arealight" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "AreaLight"),
                    type = NodeType.LIGHT,
                    parentId = validParentId,
                    transform = Transform(
                        position = Vec3(0f, 3.5f, 2.0f),
                        rotationDeg = Vec3(-35f, 0f, 0f)
                    ),
                    light = LightData(
                        kind = LightKind.AREA,
                        color = floatArrayOf(0.95f, 0.98f, 1.0f),
                        intensity = 2.4f,
                        range = 16.0f,
                        castShadows = true
                    )
                )
            )
            "hemispherelight" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "HemisphereLight"),
                    type = NodeType.LIGHT,
                    parentId = validParentId,
                    transform = Transform(position = Vec3(0f, 6.0f, 0f)),
                    light = LightData(
                        kind = LightKind.HEMISPHERE,
                        color = floatArrayOf(0.75f, 0.86f, 1.0f),
                        intensity = 1.2f,
                        range = 50.0f,
                        castShadows = false
                    )
                )
            )
            "camera" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "Camera"),
                    type = NodeType.CAMERA,
                    parentId = validParentId,
                    transform = Transform(
                        position = Vec3(0f, 2.0f, 5.0f),
                        rotationDeg = Vec3(-15f, 0f, 0f)
                    )
                )
            )
            "emptygroup", "empty" -> listOf(
                SceneNode(
                    id = UUID.randomUUID().toString(),
                    name = generateUniqueName(scene, "EmptyGroup"),
                    type = NodeType.EMPTY,
                    parentId = validParentId,
                    transform = Transform()
                )
            )
            "bone" -> {
                val explicitParent = validParentId?.let { scene.findNode(it) }
                val selectedNode = state.selectedNodeId?.let { scene.findNode(it) }
                val parentBone = (explicitParent ?: selectedNode)?.takeIf { it.type == NodeType.BONE }
                val resolvedParentId = validParentId ?: parentBone?.id
                val startPos = if (parentBone != null) {
                    val parentLen = parentBone.bone?.length?.coerceAtLeast(0.1f) ?: 0.5f
                    Vec3(0f, parentLen, 0f)
                } else {
                    Vec3.ZERO
                }
                val boneLength = 0.6f
                listOf(
                    SceneNode(
                        id = UUID.randomUUID().toString(),
                        name = generateUniqueName(scene, "Bone"),
                        type = NodeType.BONE,
                        parentId = resolvedParentId,
                        transform = Transform(position = startPos),
                        bone = BoneData(
                            length = boneLength,
                            headOffset = Vec3.ZERO,
                            tailOffset = Vec3(0f, boneLength, 0f),
                            restPosition = startPos
                        )
                    )
                )
            }
            "r6rig" -> {
                val rigName = generateUniqueName(scene, "R6Rig")
                PrimitiveGenerator.createR6RigNodes(rigName).map { node ->
                    if (node.parentId == null && validParentId != null) node.copy(parentId = validParentId) else node
                }
            }
            "r15rig" -> {
                val rigName = generateUniqueName(scene, "R15Rig")
                PrimitiveGenerator.createR15RigNodes(rigName).map { node ->
                    if (node.parentId == null && validParentId != null) node.copy(parentId = validParentId) else node
                }
            }
            else -> {
                setStatus("نوع مجسم غير معروف: $typeId")
                return
            }
        }

        if (addedNodes.isEmpty()) return
        val focusNode = addedNodes.first()

        mutateScene(
            undoLabel = "إضافة ${focusNode.name}",
            newSelectedId = focusNode.id,
            updateSelection = true,
            status = "تمت إضافة \"${focusNode.name}\""
        ) { current ->
            current.copy(nodes = current.nodes + addedNodes)
        }
    }

    // -------------------------------------------------------------------------
    // Transform & Live Gizmo Editing
    // -------------------------------------------------------------------------

    fun updateTransform(
        pos: Vec3? = null,
        rotDeg: Vec3? = null,
        scale: Vec3? = null,
        pushUndo: Boolean = true
    ) {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: return
        val target = state.scene.findNode(selectedId) ?: return
        if (target.locked) return

        val nextTransform = Transform(
            position = pos ?: target.transform.position,
            rotationDeg = rotDeg ?: target.transform.rotationDeg,
            scale = scale?.let { sanitizeScale(it) } ?: target.transform.scale
        )

        mutateScene(undoLabel = if (pushUndo) "Transform ${target.name}" else null) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == selectedId) node.copy(transform = nextTransform) else node
            }
            var updatedScene = scene.copy(nodes = updatedNodes)
            if (state.autoKey) {
                updatedScene = recordAutoKeyframe(updatedScene, selectedId, state.currentFrame)
            }
            updatedScene
        }
    }

    fun updateSelectedTransform(transform: Transform) {
        updateTransform(
            pos = transform.position,
            rotDeg = transform.rotationDeg,
            scale = transform.scale,
            pushUndo = true
        )
    }

    fun resetSelectedTransform() {
        updateTransform(
            pos = Vec3.ZERO,
            rotDeg = Vec3.ZERO,
            scale = Vec3.ONE,
            pushUndo = true
        )
        setStatus("تمت إعادة الضبط")
    }

    private var snapRest = 0f
    private var snapAxis = -1

    /** Adds or removes a tapped element; a null tap clears the selection. */
    fun tapElement(element: MeshElement?) {
        gizmoDragUndoCaptured = false
        _uiState.update { state ->
            val node = state.selectedNodeId?.let { state.scene.findNode(it) }
            val mesh = node?.mesh
            if (element == null || node == null || mesh == null) {
                state.copy(elementSelection = null)
            } else {
                val current = state.activeElements
                val same = current.firstOrNull { it.indices == element.indices }
                val next = if (same != null) current - same else current + element
                state.copy(elementSelection = ElementSelection(node.id, mesh.indices, next))
            }
        }
    }

    /** Applies the gizmo to the picked vertices, in world axes, around their centre. */
    private fun transformElements(node: SceneNode, elements: List<MeshElement>, axis: Int, amount: Float) {
        val state = _uiState.value
        val mesh = node.mesh ?: return
        val indices = elements.flatMapTo(HashSet()) { it.indices }
        val toWorld = state.scene.getWorldMatrix(node.id)
        val toLocal = toWorld.inverse()
        var centre = Vec3.ZERO
        for (v in indices) centre += toWorld.transformPoint(ElementEditing.position(mesh.vertices, v))
        centre = centre / indices.size.toFloat()
        val direction = axisVector(axis)

        val map: (Vec3) -> Vec3 = when (state.gizmoTool) {
            GizmoTool.MOVE -> { p -> p + direction * amount }
            GizmoTool.ROTATE -> {
                val turn = Quat.fromEulerDegrees(direction.x * amount, direction.y * amount, direction.z * amount)
                val rotate: (Vec3) -> Vec3 = { p -> centre + turn * (p - centre) }
                rotate
            }
            GizmoTool.SCALE -> {
                val factor = (1f + amount * 0.25f).coerceIn(0.85f, 1.15f)
                val scale: (Vec3) -> Vec3 = { p ->
                    val d = p - centre
                    centre + d + direction * (d.dot(direction) * (factor - 1f))
                }
                scale
            }
            GizmoTool.SELECT -> return
        }
        val edited = ElementEditing.transform(mesh, indices) { local ->
            toLocal.transformPoint(map(toWorld.transformPoint(local)))
        }

        val pushUndo = !gizmoDragUndoCaptured
        gizmoDragUndoCaptured = true
        mutateScene(undoLabel = if (pushUndo) "تعديل ${node.name}" else null) { scene ->
            scene.copy(nodes = scene.nodes.map { if (it.id == node.id) it.copy(mesh = edited) else it })
        }
    }

    /** Work estimated above this many triangles runs off the main thread. */
    internal var syncMeshCost = 5_000

    /** True while a heavy mesh operation is running; other mesh operations wait for it. */
    internal var meshBusy = false
        private set

    /**
     * Computes a mesh edit and applies it. Heavy ones run in the background, and their result is
     * dropped if any of [nodes] changed meanwhile.
     */
    private fun <T : Any> runMeshWork(
        cost: Int,
        nodes: List<SceneNode>,
        failure: String,
        work: () -> T?,
        apply: (T) -> Unit
    ) {
        if (meshBusy || pending.value != null) return setStatus("أنهِ العملية الحالية أولًا")
        val before = _uiState.value
        val session = projectSession
        if (closing) return
        if (before.isPlaying) return setStatus("أوقف التشغيل قبل تعديل المجسم")
        if (cost <= syncMeshCost) {
            val result = work() ?: return setStatus(failure)
            return apply(result)
        }
        meshBusy = true
        setStatus("جارٍ التنفيذ…")
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.Default) { work() }
            } catch (_: OutOfMemoryError) {
                null
            } finally {
                meshBusy = false
            }
            if (session != projectSession || closing) return@launch
            val now = _uiState.value
            val scene = now.scene
            when {
                result == null -> setStatus(failure)
                now.sceneVersion != before.sceneVersion || now.selectedNodeId != before.selectedNodeId ||
                    now.extraSelectedIds != before.extraSelectedIds || now.interactionMode != before.interactionMode ||
                    now.elementSelection !== before.elementSelection || now.knifeActive != before.knifeActive ||
                    now.isPlaying -> setStatus("تغيّر المشهد أو التحديد، فأُلغيت العملية")
                nodes.any { scene.findNode(it.id) !== it } -> setStatus("تغير المجسم أثناء التنفيذ، فأُلغيت العملية")
                else -> apply(result)
            }
        }
    }

    fun mergeSelected() = editSelection("دمج", "تعذر الدمج: حدد رأسين على الأقل دون إتلاف المجسم") { mesh, vertices ->
        MergeDissolve.mergeAtCenter(mesh, vertices)
    }

    fun dissolveSelected() = editSelection("إذابة", "تعذرت الإذابة دون إتلاف المجسم") { mesh, vertices ->
        MergeDissolve.dissolveVertices(mesh, vertices)
    }

    /** Cuts an edge loop from the single picked edge and leaves the new loop selected. */
    fun loopCutSelected(count: Int = 1, position: Float = 0.5f, preview: Boolean = false) {
        val edge = _uiState.value.activeElements.singleOrNull()?.takeIf { it.kind == ElementKind.EDGE }
            ?: return setStatus("حدد حافة واحدة للقطع الحلقي")
        var loop = emptyList<Pair<Int, Int>>()
        editSelection("قطع حلقي", "لا توجد حلقة رباعية تمر بهذه الحافة", preview = preview, after = { selectEdges(loop) }) { mesh, _ ->
            LoopCut.cut(mesh, edge.corners[0], edge.corners[1], count, position)?.also { loop = it.loop }?.mesh
        }
    }

    fun bridgeSelected(segments: Int = 1, preview: Boolean = false) {
        val elements = _uiState.value.activeElements
        if (elements.size < 2 || (elements.first().kind == ElementKind.FACE && elements.size != 2)) {
            return setStatus("حدد وجهين منفصلين أو حافة من كل فتحة")
        }
        editSelection("جسر", "تعذر الجسر. تحقق من وجود فتحتين منفصلتين دون تداخل", preview = preview) { mesh, _ ->
            Bridge.bridge(mesh, elements, segments)
        }
    }

    fun cycleBevelSegments() {
        val choices = listOf(1, 2, 3, 4, 6)
        _uiState.update { it.copy(bevelSegments = choices[(choices.indexOf(it.bevelSegments) + 1) % choices.size]) }
    }

    /** Bevels the picked edges, or every sharp edge when none is picked. */
    fun bevelSelectedEdges(width: Float = 0.15f, segments: Int = _uiState.value.bevelSegments, preview: Boolean = false) {
        val state = _uiState.value
        val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return
        val mesh = node.mesh ?: return
        if (node.locked) return setStatus("\"${node.name}\" مقفل")
        val edges = state.activeElements.filter { it.kind == ElementKind.EDGE }.map { it.corners[0] to it.corners[1] }
        runMeshWork(
            cost = mesh.triangleCount * segments,
            nodes = listOf(node),
            failure = "تعذر الشطف: اختر حوافاً بين وجهين دون إتلاف المجسم",
            work = { EdgeBevel.bevel(mesh, edges, segments, width) }
        ) { result ->
            presentResult(preview, node, result, "شطف") {
                replaceMesh(node, result, "شطف")
                _uiState.update { it.copy(bevelSegments = segments) }
            }
        }
    }

    /** Multiple levels still occupy one undo step. */
    fun subdivideSurface(levels: Int = 1, preview: Boolean = false) {
        val state = _uiState.value
        val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return
        val mesh = node.mesh ?: return
        if (node.locked) return setStatus("\"${node.name}\" مقفل")
        if (levels !in 1..3) return setStatus("اختر من مستوى واحد إلى ثلاثة")
        val minimum = mesh.triangleCount.toLong() * (1 shl (2 * levels))
        if (minimum > CatmullClark.MAX_TRIANGLES) return setStatus("خفّض المستويات. الحد 200 ألف مثلث")
        runMeshWork(
            cost = minimum.toInt(),
            nodes = listOf(node),
            failure = "تعذر التنعيم. افحص الحواف المشتركة أو خفّض عدد المستويات",
            work = { CatmullClark.levels(mesh, levels) }
        ) { result ->
            presentResult(preview, node, result, "تنعيم السطح") { replaceMesh(node, result, "تنعيم السطح") }
        }
    }

    /**
     * Combines the two selected objects. The first one picked receives the result; the second is
     * hidden, not deleted.
     */
    fun booleanSelected(op: BooleanOp, preview: Boolean = false) {
        val state = _uiState.value
        val base = state.extraSelectedIds.singleOrNull()?.let { state.scene.findNode(it) }
        val cutter = state.selectedNodeId?.let { state.scene.findNode(it) }
        val baseMesh = base?.mesh
        val cutterMesh = cutter?.mesh
        if (base == null || cutter == null || baseMesh == null || cutterMesh == null) {
            return setStatus("حدد مجسمين بالتحديد المتعدد")
        }
        if (base.locked || cutter.locked || !base.visible || !cutter.visible) {
            return setStatus("المجسمان يجب أن يكونا ظاهرين وغير مقفلين")
        }
        if (maxOf(baseMesh.triangleCount, cutterMesh.triangleCount) > MeshBoolean.MAX_TRIANGLES) {
            return setStatus("الحد لكل مجسم 5000 مثلث. خفّض الكثافة قبل العملية")
        }
        val toBase = state.scene.getWorldMatrix(base.id).inverse() * state.scene.getWorldMatrix(cutter.id)
        runMeshWork(
            cost = maxOf((baseMesh.triangleCount + cutterMesh.triangleCount) * 3,
                baseMesh.triangleCount * cutterMesh.triangleCount / 64),
            nodes = listOf(base, cutter),
            failure = "تعذرت العملية. تأكد من إغلاق السطحين وتداخلهما للطرح أو التقاطع",
            work = {
                val second = transformed(cutterMesh, toBase)
                // Do not hide a distant cutter for a subtraction that cannot change the base.
                val a = baseMesh.computeAABB()
                val b = second.computeAABB()
                val separate = a.max.x < b.min.x || b.max.x < a.min.x || a.max.y < b.min.y ||
                    b.max.y < a.min.y || a.max.z < b.min.z || b.max.z < a.min.z
                if (separate && op != BooleanOp.UNION) null else MeshBoolean.apply(baseMesh, second, op)
            }
        ) { result ->
            val label = when (op) {
                BooleanOp.UNION -> "اتحاد"
                BooleanOp.DIFFERENCE -> "طرح " + cutter.name + " من " + base.name
                BooleanOp.INTERSECTION -> "تقاطع"
            }
            presentResult(preview, base, result, label, cutter) { applyBoolean(base, cutter, op, result) }
        }
    }

    private fun applyBoolean(base: SceneNode, cutter: SceneNode, op: BooleanOp, result: MeshData) {
        val label = when (op) {
            BooleanOp.UNION -> "دمج"
            BooleanOp.DIFFERENCE -> "طرح"
            BooleanOp.INTERSECTION -> "تقاطع"
        }
        gizmoDragUndoCaptured = false
        mutateScene(
            undoLabel = "$label ${base.name}",
            status = "تم $label في \"${base.name}\" وأُخفي \"${cutter.name}\""
        ) { scene ->
            scene.copy(nodes = scene.nodes.map {
                when (it.id) {
                    base.id -> it.copy(mesh = result)
                    cutter.id -> it.copy(visible = false)
                    else -> it
                }
            })
        }
        _uiState.update {
            it.copy(selectedNodeId = base.id, extraSelectedIds = emptySet(), multiSelect = false, elementSelection = null)
        }
    }

    private fun transformed(mesh: MeshData, matrix: Mat4): MeshData {
        val vertices = FloatArray(mesh.vertices.size)
        val normals = mesh.normals.copyOf()
        // Normals follow the inverse transpose, so uneven scaling keeps them square to the surface.
        val inverse = matrix.inverse()
        val origin = inverse.transformPoint(Vec3.ZERO)
        val x = inverse.transformPoint(Vec3(1f, 0f, 0f)) - origin
        val y = inverse.transformPoint(Vec3(0f, 1f, 0f)) - origin
        val z = inverse.transformPoint(Vec3(0f, 0f, 1f)) - origin
        for (v in 0 until mesh.vertexCount) {
            val p = matrix.transformPoint(ElementEditing.position(mesh.vertices, v))
            vertices[v * 3] = p.x
            vertices[v * 3 + 1] = p.y
            vertices[v * 3 + 2] = p.z
            if (v * 3 + 2 >= normals.size) continue
            val n = ElementEditing.position(mesh.normals, v)
            val turned = Vec3(x.dot(n), y.dot(n), z.dot(n)).normalized()
            normals[v * 3] = turned.x
            normals[v * 3 + 1] = turned.y
            normals[v * 3 + 2] = turned.z
        }
        return mesh.copy(vertices = vertices, normals = normals)
    }

    fun cycleRemeshResolution() {
        val choices = VoxelRemesh.RESOLUTIONS
        _uiState.update {
            it.copy(remeshResolution = choices[(choices.indexOf(it.remeshResolution) + 1) % choices.size])
        }
    }

    /** Rebuilds the whole edited mesh with evenly sized faces. */
    fun remeshSelected() {
        val state = _uiState.value
        val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return
        val mesh = node.mesh ?: return
        if (node.locked) return setStatus("\"${node.name}\" مقفل")
        val resolution = state.remeshResolution
        runMeshWork(
            cost = mesh.triangleCount + resolution * resolution * resolution / 20,
            nodes = listOf(node),
            failure = "تعذرت إعادة الشبكة: يلزم مجسم مغلق، وأجزاء ليست أرق من الدقة",
            work = { VoxelRemesh.remesh(mesh, resolution) }
        ) { replaceMesh(node, it, "إعادة الشبكة") }
    }

    fun toggleKnife() {
        _uiState.update { it.copy(knifeActive = !it.knifeActive) }
        if (_uiState.value.knifeActive) setStatus("ارسم مسارًا بإصبع واحد عبر المجسم، حتى ٨ مقاطع")
    }

    /** Cuts the edited mesh along the stroke and leaves the new edges selected. */
    fun knifeCut(stroke: KnifeStroke, preview: Boolean = false) {
        val state = _uiState.value
        if (!state.knifeActive || state.interactionMode.elementKind() == null) return
        val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return
        val mesh = node.mesh ?: return
        if (!node.visible) return
        if (node.locked) return setStatus("\"${node.name}\" مقفل")
        val matrix = state.scene.getWorldMatrix(node.id)
        runMeshWork(
            cost = mesh.triangleCount * (1 + stroke.bends.size) * 3,
            nodes = listOf(node),
            failure = "لم يقطع المسار سطحًا ظاهرًا صالحًا",
            work = { Knife.path(mesh, matrix, stroke) }
        ) { cut ->
            presentResult(preview, node, cut.mesh, "سكين", showEdges = true) {
                replaceMesh(node, cut.mesh, "سكين")
                setInteractionMode(InteractionMode.EDIT_EDGE)
                selectEdges(cut.edges)
            }
        }
    }

    private fun selectEdges(edges: List<Pair<Int, Int>>) {
        _uiState.update { state ->
            val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return@update state
            val mesh = node.mesh ?: return@update state
            val topology = HalfEdgeMesh.fromMeshData(mesh)
            val groups = (0 until mesh.vertexCount).groupBy { topology.vertexOf(it) }
            // Both copies of a seam edge are one element.
            val elements = edges.map { (a, b) ->
                val indices = (groups.getValue(topology.vertexOf(a)) + groups.getValue(topology.vertexOf(b))).toSet()
                MeshElement(ElementKind.EDGE, listOf(a, b), indices)
            }.distinctBy { it.indices }
            state.copy(elementSelection = ElementSelection(node.id, mesh.indices, elements))
        }
    }

    private fun editSelection(
        label: String,
        failure: String,
        preview: Boolean = false,
        after: () -> Unit = {},
        change: (MeshData, Set<Int>) -> MeshData?
    ) {
        val state = _uiState.value
        val node = state.selectedNodeId?.let { state.scene.findNode(it) } ?: return
        val mesh = node.mesh ?: return
        val vertices = state.activeElements.flatMapTo(HashSet()) { it.indices }
        if (vertices.isEmpty()) return setStatus("حدد عناصر أولًا")
        if (node.locked) return setStatus("\"${node.name}\" مقفل")
        runMeshWork(mesh.triangleCount, listOf(node), failure, { change(mesh, vertices) }) {
            presentResult(preview, node, it, label, showEdges = true) {
                replaceMesh(node, it, label)
                after()
            }
        }
    }

    private fun replaceMesh(node: SceneNode, edited: MeshData, label: String) {
        gizmoDragUndoCaptured = false
        mutateScene(undoLabel = "$label ${node.name}", status = "تم $label (المثلثات: ${edited.triangleCount})") { scene ->
            scene.copy(nodes = scene.nodes.map { if (it.id == node.id) it.copy(mesh = edited) else it })
        }
        _uiState.update { it.copy(elementSelection = null) }
    }

    fun applyGizmoDelta(axis: Int, delta: Float) {
        if (!delta.isFinite() || abs(delta) < 1e-6f) return
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: return
        val target = state.scene.findNode(selectedId) ?: return
        if (target.locked || state.gizmoTool == GizmoTool.SELECT) return

        // With snapping on, collect the drag until a whole step is reached
        val snapStep = when {
            !state.snapToGrid -> 0f
            state.gizmoTool == GizmoTool.MOVE -> state.gridStep
            state.gizmoTool == GizmoTool.ROTATE -> state.angleSnapDeg
            else -> 0f
        }
        var amount = delta
        if (snapStep > 0f) {
            if (axis != snapAxis) {
                snapAxis = axis
                snapRest = 0f
            }
            snapRest += delta
            val count = (snapRest / snapStep).toInt()
            if (count == 0) return
            amount = count * snapStep
            snapRest -= amount
        }
        val snapped = snapStep > 0f

        val elements = state.activeElements
        if (elements.isNotEmpty()) {
            val limited = when {
                snapped -> amount
                state.gizmoTool == GizmoTool.MOVE -> delta.coerceIn(-0.4f, 0.4f)
                state.gizmoTool == GizmoTool.ROTATE -> delta.coerceIn(-12f, 12f)
                else -> delta
            }
            transformElements(target, elements, axis, limited)
            return
        }
        // Edit mode never moves the object itself.
        if (state.interactionMode.elementKind() != null && target.mesh != null) return

        val shouldPushUndo = !gizmoDragUndoCaptured
        gizmoDragUndoCaptured = true

        fun moved(current: Transform): Transform = when (state.gizmoTool) {
            GizmoTool.MOVE -> {
                val step = if (snapped) amount else delta.coerceIn(-0.4f, 0.4f)
                val offset = axisVector(axis) * step
                current.copy(position = current.position + offset)
            }
            GizmoTool.ROTATE -> {
                val angleDelta = if (snapped) amount else delta.coerceIn(-12f, 12f)
                val rotOffset = axisVector(axis) * angleDelta
                current.copy(rotationDeg = current.rotationDeg + rotOffset)
            }
            GizmoTool.SCALE -> {
                val factor = (1f + delta * 0.25f).coerceIn(0.85f, 1.15f)
                val nextScale = when (axis) {
                    0 -> Vec3(current.scale.x * factor, current.scale.y, current.scale.z)
                    1 -> Vec3(current.scale.x, current.scale.y * factor, current.scale.z)
                    2 -> Vec3(current.scale.x, current.scale.y, current.scale.z * factor)
                    else -> current.scale * factor
                }
                current.copy(scale = sanitizeScale(nextScale))
            }
            GizmoTool.SELECT -> current
        }

        val ids = selectedTargets(state).filter { !it.locked }.map { it.id }.toSet()
        mutateScene(undoLabel = if (shouldPushUndo) "${state.gizmoTool.name} ${target.name}" else null) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id in ids) node.copy(transform = moved(node.transform)) else node
            }
            var updatedScene = scene.copy(nodes = updatedNodes)
            if (state.autoKey) {
                for (id in ids) updatedScene = recordAutoKeyframe(updatedScene, id, state.currentFrame)
            }
            updatedScene
        }
    }

    fun commitGizmoDrag() {
        snapRest = 0f
        gizmoDragUndoCaptured = false
    }

    // -------------------------------------------------------------------------
    // Material Editing
    // -------------------------------------------------------------------------

    private var sliderActive = false
    private var sliderUndoCaptured = false

    /** While a slider is held, its edits share one undo step. */
    fun setSliderActive(active: Boolean) {
        if (active && sliderActive) return
        sliderActive = active
        sliderUndoCaptured = false
    }

    /** [label] for the first edit of a slider drag, null for the rest of it. */
    private fun sliderUndoLabel(label: String): String? {
        if (sliderActive && sliderUndoCaptured) return null
        sliderUndoCaptured = sliderActive
        return label
    }

    fun updateMaterial(transform: (MaterialData) -> MaterialData) {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: return
        val target = state.scene.findNode(selectedId) ?: return
        if (target.locked) {
            setStatus("\"${target.name}\" مقفل")
            return
        }

        val updatedMaterial = transform(target.material.deepCopy())
        mutateScene(undoLabel = sliderUndoLabel("تعديل المادة")) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == selectedId) node.copy(material = updatedMaterial) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun updateSelectedMaterial(material: MaterialData) {
        updateMaterial { material.deepCopy() }
    }

    // -------------------------------------------------------------------------
    // Lighting, Post-Processing & Environment Presets
    // -------------------------------------------------------------------------

    fun updateSelectedLight(transform: (LightData) -> LightData) {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: return
        val target = state.scene.findNode(selectedId) ?: return
        if (target.type != NodeType.LIGHT) return
        if (target.locked) {
            setStatus("\"${target.name}\" مقفل")
            return
        }

        val baseLight = target.light?.deepCopy() ?: LightData()
        val updatedLight = transform(baseLight)
        mutateScene(undoLabel = sliderUndoLabel("Edit Light ${target.name}")) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == selectedId) node.copy(light = updatedLight) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun updatePostProcess(transform: (PostProcessSettings) -> PostProcessSettings) {
        mutateScene(undoLabel = sliderUndoLabel("تعديل المؤثرات")) { scene ->
            val updated = transform(scene.postProcess.deepCopy())
            scene.copy(postProcess = updated)
        }
    }

    fun togglePostProcessEnabled() {
        val willEnable = !_uiState.value.scene.postProcess.enabled
        mutateScene(
            undoLabel = if (willEnable) "تفعيل المؤثرات" else "إيقاف المؤثرات",
            status = if (willEnable) "المؤثرات مفعلة" else "المؤثرات متوقفة"
        ) { scene ->
            val updated = scene.postProcess.deepCopy().copy(enabled = !scene.postProcess.enabled)
            scene.copy(postProcess = updated)
        }
    }

    fun applyEnvironmentPreset(preset: EnvironmentPreset) {
        val (ambient, background, postProcess, label) = when (preset) {
            EnvironmentPreset.STUDIO_NEUTRAL -> EnvironmentConfig(
                ambientColor = floatArrayOf(0.18f, 0.20f, 0.24f),
                backgroundColor = floatArrayOf(0.11f, 0.12f, 0.15f),
                postProcess = PostProcessSettings(
                    enabled = true,
                    toneMapping = ToneMappingMode.ACES_FILMIC,
                    exposure = 1.05f,
                    contrast = 1.02f,
                    saturation = 1.04f,
                    temperature = 0.0f,
                    bloomEnabled = true,
                    bloomStrength = 0.22f,
                    bloomThreshold = true,
                    ssaoEnabled = true,
                    ssaoRadius = 0.35f,
                    ssaoIntensity = 1.0f,
                    vignetteEnabled = true,
                    vignetteStrength = 0.20f,
                    fogEnabled = false,
                    fogDensity = 0.04f,
                    fogDistance = 8.0f,
                    fogColor = floatArrayOf(0.11f, 0.13f, 0.17f),
                    fxaaEnabled = true,
                    ditheringEnabled = true,
                    ambientIntensity = 1.0f,
                    environmentPreset = EnvironmentPreset.STUDIO_NEUTRAL
                ),
                label = "استوديو محايد"
            )
            EnvironmentPreset.SUNSET_WARM -> EnvironmentConfig(
                ambientColor = floatArrayOf(0.28f, 0.19f, 0.15f),
                backgroundColor = floatArrayOf(0.18f, 0.10f, 0.09f),
                postProcess = PostProcessSettings(
                    enabled = true,
                    toneMapping = ToneMappingMode.ACES_FILMIC,
                    exposure = 1.12f,
                    contrast = 1.08f,
                    saturation = 1.18f,
                    temperature = 0.35f,
                    bloomEnabled = true,
                    bloomStrength = 0.34f,
                    bloomThreshold = true,
                    ssaoEnabled = true,
                    ssaoRadius = 0.35f,
                    ssaoIntensity = 0.95f,
                    vignetteEnabled = true,
                    vignetteStrength = 0.28f,
                    fogEnabled = true,
                    fogDensity = 0.035f,
                    fogDistance = 9.0f,
                    fogColor = floatArrayOf(0.32f, 0.18f, 0.13f),
                    fxaaEnabled = true,
                    ditheringEnabled = true,
                    ambientIntensity = 1.05f,
                    environmentPreset = EnvironmentPreset.SUNSET_WARM
                ),
                label = "غروب دافئ"
            )
            EnvironmentPreset.CYBERPUNK_NEON -> EnvironmentConfig(
                ambientColor = floatArrayOf(0.12f, 0.16f, 0.28f),
                backgroundColor = floatArrayOf(0.05f, 0.04f, 0.11f),
                postProcess = PostProcessSettings(
                    enabled = true,
                    toneMapping = ToneMappingMode.AGX,
                    exposure = 1.15f,
                    contrast = 1.18f,
                    saturation = 1.32f,
                    temperature = -0.18f,
                    bloomEnabled = true,
                    bloomStrength = 0.48f,
                    bloomThreshold = true,
                    ssaoEnabled = true,
                    ssaoRadius = 0.40f,
                    ssaoIntensity = 1.15f,
                    vignetteEnabled = true,
                    vignetteStrength = 0.35f,
                    fogEnabled = true,
                    fogDensity = 0.045f,
                    fogDistance = 7.0f,
                    fogColor = floatArrayOf(0.12f, 0.07f, 0.22f),
                    fxaaEnabled = true,
                    ditheringEnabled = true,
                    ambientIntensity = 0.95f,
                    environmentPreset = EnvironmentPreset.CYBERPUNK_NEON
                ),
                label = "نيون"
            )
            EnvironmentPreset.NIGHT_MOON -> EnvironmentConfig(
                ambientColor = floatArrayOf(0.08f, 0.11f, 0.19f),
                backgroundColor = floatArrayOf(0.03f, 0.05f, 0.09f),
                postProcess = PostProcessSettings(
                    enabled = true,
                    toneMapping = ToneMappingMode.FILMIC,
                    exposure = 0.92f,
                    contrast = 1.10f,
                    saturation = 0.90f,
                    temperature = -0.30f,
                    bloomEnabled = true,
                    bloomStrength = 0.26f,
                    bloomThreshold = true,
                    ssaoEnabled = true,
                    ssaoRadius = 0.42f,
                    ssaoIntensity = 1.20f,
                    vignetteEnabled = true,
                    vignetteStrength = 0.38f,
                    fogEnabled = true,
                    fogDensity = 0.05f,
                    fogDistance = 6.5f,
                    fogColor = floatArrayOf(0.06f, 0.09f, 0.16f),
                    fxaaEnabled = true,
                    ditheringEnabled = true,
                    ambientIntensity = 0.72f,
                    environmentPreset = EnvironmentPreset.NIGHT_MOON
                ),
                label = "ليل وقمر"
            )
            EnvironmentPreset.OVERCAST_SOFT -> EnvironmentConfig(
                ambientColor = floatArrayOf(0.24f, 0.26f, 0.29f),
                backgroundColor = floatArrayOf(0.19f, 0.21f, 0.24f),
                postProcess = PostProcessSettings(
                    enabled = true,
                    toneMapping = ToneMappingMode.AGX,
                    exposure = 1.00f,
                    contrast = 0.95f,
                    saturation = 0.92f,
                    temperature = -0.05f,
                    bloomEnabled = false,
                    bloomStrength = 0.12f,
                    bloomThreshold = true,
                    ssaoEnabled = true,
                    ssaoRadius = 0.45f,
                    ssaoIntensity = 0.85f,
                    vignetteEnabled = true,
                    vignetteStrength = 0.14f,
                    fogEnabled = true,
                    fogDensity = 0.03f,
                    fogDistance = 10.0f,
                    fogColor = floatArrayOf(0.24f, 0.26f, 0.29f),
                    fxaaEnabled = true,
                    ditheringEnabled = true,
                    ambientIntensity = 1.18f,
                    environmentPreset = EnvironmentPreset.OVERCAST_SOFT
                ),
                label = "غائم"
            )
        }

        mutateScene(
            undoLabel = "Apply $label Preset",
            status = "تم تطبيق البيئة: $label"
        ) { scene ->
            scene.copy(
                ambientColor = ambient.copyOf(),
                backgroundColor = background.copyOf(),
                postProcess = postProcess.deepCopy()
            )
        }
    }

    fun toggleWireframeOverlay() {
        _uiState.update { state ->
            if (state.shadingMode == ShadingMode.WIREFRAME) {
                state.copy(shadingMode = previousNonWireframeShading)
            } else {
                previousNonWireframeShading = state.shadingMode
                state.copy(shadingMode = ShadingMode.WIREFRAME)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Mesh Modeling & Sculpting
    // -------------------------------------------------------------------------

    fun applyMeshOperation(op: String) = runMeshOp(op)

    fun runMeshOp(op: String) {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: run {
            setStatus("حدد مجسمًا أولًا")
            return
        }
        val target = state.scene.findNode(selectedId) ?: return
        if (target.locked) {
            setStatus("\"${target.name}\" مقفل")
            return
        }
        val mesh = target.mesh ?: run {
            setStatus("\"${target.name}\" لا يمكن تعديله")
            return
        }

        val command = op.trim().lowercase(Locale.US)
        if (command == "bevel" && state.interactionMode == InteractionMode.EDIT_EDGE) {
            return bevelSelectedEdges()
        }
        val faces = if (command == "extrude" || command == "inset") {
            val picked = state.activeElements.filter { it.kind == ElementKind.FACE }
            if (picked.isEmpty() && state.interactionMode.elementKind() != null) {
                return setStatus("انتقل إلى الأوجه وحدد وجهًا أولًا")
            }
            if (picked.isEmpty()) (0 until mesh.triangleCount).toSet()
            else MeshOperations.selectedTriangles(mesh, picked).ifEmpty { return setStatus("أعد تحديد الأوجه") }
        } else emptySet()
        val (label, newMesh) = when (command) {
            "extrude" -> "سحب الوجه" to MeshOperations.extrudeFaces(mesh, faces, 0.25f)
            "inset" -> "تصغير" to MeshOperations.insetFaces(mesh, faces, 0.2f)
            "subdivide" -> "تقسيم" to MeshOperations.subdivideSimple(mesh, smooth = false)
            "bevel" -> "تنعيم الحافة" to MeshOperations.bevelMesh(mesh, 0.15f)
            "smooth" -> "تنعيم" to MeshOperations.subdivideSimple(mesh, smooth = true)
            "flipnormals" -> "قلب الأوجه" to MeshOperations.flipNormals(mesh)
            "mirrorx" -> "عكس X" to MeshOperations.mirrorMesh(mesh, Axis.X, mergeOriginal = true)
            "arrayx" -> "تكرار X" to MeshOperations.arrayDuplicate(mesh, count = 3, offset = Vec3(1.5f, 0f, 0f))
            "uvbox" -> "إسقاط UV صندوقي" to MeshOperations.applyUvProjection(mesh, UvProjectionMode.BOX)
            "uvspherical" -> "إسقاط UV كروي" to MeshOperations.applyUvProjection(mesh, UvProjectionMode.SPHERICAL)
            else -> {
                setStatus("عملية غير مدعومة: $op")
                return
            }
        }

        mutateScene(
            undoLabel = "$label ${target.name}",
            status = "تم تطبيق $label (المثلثات: ${newMesh.triangleCount})"
        ) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == selectedId) node.copy(mesh = newMesh) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun applySculptAt(worldHit: Vec3) {
        val state = _uiState.value
        val target = state.selectedNodeId?.let { state.scene.findNode(it) }
            ?.takeIf { it.type == NodeType.MESH && it.mesh != null }
            ?: state.scene.nodes.firstOrNull { it.visible && !it.locked && it.type == NodeType.MESH && it.mesh != null }
            ?: return
        if (target.locked) return
        val selectedId = target.id
        val mesh = target.mesh ?: return

        if (state.selectedNodeId != selectedId) {
            _uiState.update { it.copy(selectedNodeId = selectedId, postProcessSelected = false) }
        }

        val worldToLocal = state.scene.getWorldMatrix(selectedId).inverse()
        val localHit = worldToLocal.transformPoint(worldHit)
        val dragDelta = lastSculptLocalHit?.let { prev -> localHit - prev } ?: Vec3.ZERO
        lastSculptLocalHit = localHit

        val sculpted = MeshOperations.applySculptStroke(
            mesh = mesh,
            localHit = localHit,
            brush = state.sculptBrush,
            radius = state.sculptRadius,
            strength = state.sculptStrength,
            invert = state.sculptInvert,
            symmetryX = state.sculptSymmetryX,
            symmetryY = state.sculptSymmetryY,
            symmetryZ = state.sculptSymmetryZ,
            falloff = state.sculptFalloff,
            dragDelta = dragDelta
        )

        if (sculpted === mesh) return
        val shouldPushUndo = !sculptStrokeUndoCaptured
        sculptStrokeUndoCaptured = true
        mutateScene(undoLabel = if (shouldPushUndo) "Sculpt ${state.sculptBrush.name}" else null) { scene ->
            val updatedNodes = scene.nodes.map { node ->
                if (node.id == selectedId) node.copy(mesh = sculpted) else node
            }
            scene.copy(nodes = updatedNodes)
        }
    }

    fun commitSculptStroke() {
        sculptStrokeUndoCaptured = false
        lastSculptLocalHit = null
    }

    // -------------------------------------------------------------------------
    // Skeletal Rigging
    // -------------------------------------------------------------------------

    fun autoBindWeights() = autoBindSelectedRig()

    fun autoBindSelectedRig() {
        val state = _uiState.value
        val scene = state.scene
        val allBones = scene.nodes.filter { it.type == NodeType.BONE }
        if (allBones.isEmpty()) {
            setStatus("أضف عظمة أو هيكلًا قبل الربط")
            return
        }

        val selected = state.selectedNodeId?.let { scene.findNode(it) }
        val targetMeshes: List<SceneNode> = when {
            selected != null && selected.type == NodeType.MESH && selected.mesh != null -> listOf(selected)
            selected != null -> {
                val subtreeIds = collectSubtreeIds(scene, selected.id)
                val subtreeMeshes = scene.nodes.filter { it.id in subtreeIds && it.type == NodeType.MESH && it.mesh != null }
                subtreeMeshes.ifEmpty {
                    scene.nodes.filter { it.type == NodeType.MESH && it.mesh != null }
                }
            }
            else -> scene.nodes.filter { it.type == NodeType.MESH && it.mesh != null }
        }

        if (targetMeshes.isEmpty()) {
            setStatus("لا يوجد مجسم لربطه")
            return
        }

        mutateScene(
            undoLabel = "Auto-Bind Skin Weights",
            status = "Bound ${targetMeshes.size} mesh(es) to ${allBones.size} bone(s)"
        ) { currentScene ->
            val workingCopy = currentScene.deepCopy()
            val workingBones = workingCopy.nodes.filter { it.type == NodeType.BONE }
            val targetIds = targetMeshes.map { it.id }.toSet()
            val updatedNodes = workingCopy.nodes.map { meshNode ->
                if (meshNode.id in targetIds && meshNode.mesh != null) {
                    RiggingEngine.autoBindWeights(meshNode, workingBones, workingCopy)
                } else {
                    meshNode
                }
            }
            workingCopy.copy(nodes = updatedNodes)
        }
    }

    // -------------------------------------------------------------------------
    // Viewport Modes, Tools, and UI Chrome
    // -------------------------------------------------------------------------

    fun setInteractionMode(mode: InteractionMode) {
        gizmoDragUndoCaptured = false
        sculptStrokeUndoCaptured = false
        lastSculptLocalHit = null
        _uiState.update { state ->
            val nextTab = when (mode) {
                InteractionMode.SCULPT -> InspectorTab.SCULPT
                InteractionMode.POSE -> InspectorTab.RIG
                else -> state.activeTab
            }
            val autoSelectId = if (mode == InteractionMode.SCULPT && state.selectedNodeId == null) {
                state.scene.nodes.firstOrNull { it.visible && it.type == NodeType.MESH && it.mesh != null }?.id
            } else state.selectedNodeId
            state.copy(
                interactionMode = mode,
                activeTab = nextTab,
                knifeActive = state.knifeActive && mode.elementKind() != null,
                selectedNodeId = autoSelectId,
                postProcessSelected = if (mode == InteractionMode.SCULPT && autoSelectId != null) false else state.postProcessSelected
            )
        }
    }

    fun showTooltip(label: String) {
        setStatus(label)
    }

    fun setGizmoTool(tool: GizmoTool) {
        gizmoDragUndoCaptured = false
        _uiState.update { it.copy(gizmoTool = tool) }
    }

    fun setShadingMode(mode: ShadingMode) {
        if (mode != ShadingMode.WIREFRAME) {
            previousNonWireframeShading = mode
        }
        _uiState.update { it.copy(shadingMode = mode) }
    }

    fun setSculptBrush(brush: SculptBrush) {
        _uiState.update { it.copy(sculptBrush = brush) }
    }

    fun setSculptRadius(radius: Float) {
        _uiState.update { it.copy(sculptRadius = radius.coerceIn(0.05f, 5.0f)) }
    }

    fun setSculptStrength(strength: Float) {
        _uiState.update { it.copy(sculptStrength = strength.coerceIn(0.01f, 2.0f)) }
    }

    fun setSculptInvert(invert: Boolean) {
        _uiState.update { it.copy(sculptInvert = invert) }
    }

    fun setSculptSymmetry(x: Boolean = _uiState.value.sculptSymmetryX, y: Boolean = _uiState.value.sculptSymmetryY, z: Boolean = _uiState.value.sculptSymmetryZ) {
        _uiState.update { it.copy(sculptSymmetryX = x, sculptSymmetryY = y, sculptSymmetryZ = z) }
    }

    fun setSculptFalloff(falloff: SculptFalloff) {
        _uiState.update { it.copy(sculptFalloff = falloff) }
    }

    fun subdivideSelectedForSculpt() {
        runMeshOp("subdivide")
    }

    fun setInspectorTab(tab: InspectorTab) {
        _uiState.update { it.copy(activeTab = tab, inspectorExpanded = true, postProcessSelected = tab == InspectorTab.POST_FX) }
    }

    fun toggleInspector() {
        _uiState.update { it.copy(inspectorExpanded = !it.inspectorExpanded) }
    }

    fun toggleTimeline() {
        _uiState.update { it.copy(timelineExpanded = !it.timelineExpanded) }
    }

    fun toggleGrid() {
        _uiState.update { it.copy(showGrid = !it.showGrid) }
    }

    fun frameCamera() {
        onFrameCameraRequest?.invoke()
        setStatus("تم توسيط الكاميرا")
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun setRenderFps(fps: Int) {
        val clamped = fps.coerceIn(0, 240)
        if (abs(_uiState.value.renderFps - clamped) >= 1) {
            _uiState.update { it.copy(renderFps = clamped) }
        }
    }

    fun applySettings(settings: StudioSettings) {
        undoManager.maxSteps = settings.undoHistoryLimit.coerceIn(10, 200)
        _uiState.update { state ->
            state.copy(
                gizmoSensitivity = settings.gizmoSensitivity.coerceIn(0.2f, 3.0f),
                snapToGrid = settings.snapToGrid,
                gridStep = settings.gridStep.coerceIn(0.05f, 10.0f),
                angleSnapDeg = settings.angleSnapDeg.coerceIn(1.0f, 90.0f)
            )
        }
    }

    // -------------------------------------------------------------------------
    // Animation Timeline & Playback
    // -------------------------------------------------------------------------

    fun seekFrame(frame: Int) = setFrame(frame.toFloat())

    fun setFrame(frame: Float) {
        val state = _uiState.value
        val clip = getActiveClip(state.scene)
        val maxFrame = computeTotalFrames(clip, state.fps)
        val clamped = frame.coerceIn(0f, maxFrame)

        _uiState.update { current ->
            val active = getActiveClip(current.scene)
            current.copy(
                scene = if (active != null) AnimationEngine.applyClipAtFrame(current.scene, active, clamped) else current.scene,
                currentFrame = clamped,
                sceneVersion = current.sceneVersion + 1
            )
        }
    }

    fun togglePlayback() = togglePlay()

    fun togglePlay() {
        if (_uiState.value.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    fun toggleAutoKey() {
        _uiState.update { state ->
            val enabled = !state.autoKey
            state.copy(
                autoKey = enabled,
                statusMessage = if (enabled) "التسجيل التلقائي مفعل" else "التسجيل التلقائي متوقف"
            )
        }
    }

    fun insertKeyframe() {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: run {
            setStatus("حدد عنصرًا لإضافة إطار")
            return
        }
        val target = state.scene.findNode(selectedId) ?: return
        val frameInt = state.currentFrame.roundToInt().coerceAtLeast(0)

        mutateScene(
            undoLabel = "إضافة إطار",
            status = "تمت إضافة إطار لـ \"${target.name}\" عند $frameInt"
        ) { scene ->
            val ensured = ensureActiveClip(scene)
            val activeClip = getActiveClip(ensured) ?: return@mutateScene ensured
            val targetNode = ensured.findNode(selectedId) ?: return@mutateScene ensured
            val updated = AnimationEngine.insertKeyframe(activeClip, targetNode, frameInt, EasingType.EASE_IN_OUT)
            ensured.copy(clips = ensured.clips.map { if (it.id == updated.id) updated else it })
        }
    }

    fun deleteKeyframe() {
        val state = _uiState.value
        val selectedId = state.selectedNodeId ?: run {
            setStatus("حدد عنصرًا لحذف إطار")
            return
        }
        val target = state.scene.findNode(selectedId) ?: return
        val frameInt = state.currentFrame.roundToInt().coerceAtLeast(0)

        val clip = getActiveClip(state.scene)
        if (clip == null || AnimationEngine.deleteKeyframe(clip, selectedId, frameInt).tracks == clip.tracks) {
            setStatus("لا يوجد إطار هنا لحذفه")
            return
        }

        mutateScene(
            undoLabel = "حذف إطار",
            status = "تم حذف إطار \"${target.name}\" عند $frameInt"
        ) { scene ->
            val activeClip = getActiveClip(scene) ?: return@mutateScene scene
            val updated = AnimationEngine.deleteKeyframe(activeClip, selectedId, frameInt)
            scene.copy(clips = scene.clips.map { if (it.id == updated.id) updated else it })
        }
    }

    fun setFps(fps: Int) = setClipFps(fps)

    private var keyClipboard: List<Pair<String, Keyframe>> = emptyList()

    private fun editClip(label: String, change: (AnimationClip) -> AnimationClip) {
        mutateScene(undoLabel = label, status = label) { scene ->
            val ensured = ensureActiveClip(scene)
            val clip = getActiveClip(ensured) ?: return@mutateScene ensured
            val updated = change(clip)
            ensured.copy(clips = ensured.clips.map { if (it.id == updated.id) updated else it })
        }
        setFrame(_uiState.value.currentFrame)
    }

    private fun isAtFrame(key: Keyframe, clip: AnimationClip): Boolean =
        (key.timeSec * clip.fps.coerceAtLeast(1)).roundToInt() == _uiState.value.currentFrame.roundToInt()

    fun toggleClipLoop() = editClip("تغيير التكرار") { it.copy(loop = !it.loop) }

    fun setClipDuration(seconds: Float) = editClip("تغيير المدة") { clip ->
        val duration = seconds.coerceIn(0.1f, 120f)
        clip.copy(
            durationSec = duration,
            tracks = clip.tracks.mapNotNull { track ->
                val kept = track.keyframes.filter { it.timeSec <= duration + 1e-4f }
                if (kept.isEmpty()) null else track.copy(keyframes = kept)
            }
        )
    }

    fun scaleClipTime(factor: Float) = editClip("تغيير السرعة") { clip ->
        clip.copy(
            durationSec = (clip.durationSec * factor).coerceIn(0.1f, 120f),
            tracks = clip.tracks.map { track ->
                track.copy(keyframes = track.keyframes.map { it.copy(timeSec = it.timeSec * factor) })
            }
        )
    }

    fun reverseClip() = editClip("عكس الحركة") { clip ->
        clip.copy(tracks = clip.tracks.map { track ->
            val keys = track.keyframes.sortedBy { it.timeSec }
            val reversed = keys.asReversed().mapIndexed { index, key ->
                val source = keys.getOrNull(keys.size - 2 - index)?.easing ?: key.easing
                val easing = when (source) {
                    EasingType.EASE_IN -> EasingType.EASE_OUT
                    EasingType.EASE_OUT -> EasingType.EASE_IN
                    else -> source
                }
                key.copy(timeSec = (clip.durationSec - key.timeSec).coerceAtLeast(0f), easing = easing)
            }
            track.copy(keyframes = reversed)
        })
    }

    fun clearNodeKeys() {
        val id = _uiState.value.selectedNodeId ?: return setStatus("حدد مجسمًا أولًا")
        editClip("حذف كل مفاتيح المجسم") { clip -> clip.copy(tracks = clip.tracks.filterNot { it.nodeId == id }) }
    }

    fun setKeyEasing(easing: EasingType) {
        val id = _uiState.value.selectedNodeId
        editClip("تغيير نوع الحركة") { clip ->
            clip.copy(tracks = clip.tracks.map { track ->
                if (id != null && track.nodeId != id) track
                else track.copy(keyframes = track.keyframes.map { if (isAtFrame(it, clip)) it.copy(easing = easing) else it })
            })
        }
    }

    fun copyKeyframe() {
        val state = _uiState.value
        val clip = getActiveClip(state.scene) ?: return
        val copied = clip.tracks.filter { it.nodeId == state.selectedNodeId }.flatMap { track ->
            track.keyframes.filter { isAtFrame(it, clip) }.map { track.property to it }
        }
        if (copied.isEmpty()) return setStatus("لا يوجد مفتاح هنا لنسخه")
        keyClipboard = copied
        setStatus("تم نسخ المفتاح")
    }

    fun pasteKeyframe() {
        val id = _uiState.value.selectedNodeId ?: return setStatus("حدد مجسمًا أولًا")
        if (keyClipboard.isEmpty()) return setStatus("انسخ مفتاحًا أولًا")
        editClip("لصق مفتاح") { clip ->
            val time = _uiState.value.currentFrame.roundToInt().toFloat() / clip.fps.coerceAtLeast(1)
            val tracks = clip.tracks.toMutableList()
            for ((property, key) in keyClipboard) {
                val pasted = key.copy(timeSec = time)
                val index = tracks.indexOfFirst { it.nodeId == id && it.property == property }
                if (index < 0) {
                    tracks.add(AnimationTrack(nodeId = id, property = property, keyframes = listOf(pasted)))
                } else {
                    val keys = tracks[index].keyframes.filterNot { isAtFrame(it, clip) } + pasted
                    tracks[index] = tracks[index].copy(keyframes = keys.sortedBy { it.timeSec })
                }
            }
            clip.copy(tracks = tracks)
        }
    }

    fun setClipFps(fps: Int) {
        val clampedFps = fps.coerceIn(1, 120)
        val before = _uiState.value
        if (before.fps == clampedFps) return
        undoManager.pushSnapshot("عدد الإطارات", before.scene)
        _uiState.update { state ->
            val ensured = ensureActiveClip(state.scene)
            val activeId = ensured.activeClipId ?: ensured.clips.firstOrNull()?.id
            val updatedClips = ensured.clips.map { clip ->
                if (clip.id == activeId) clip.copy(fps = clampedFps) else clip
            }
            state.copy(
                scene = ensured.copy(clips = updatedClips),
                fps = clampedFps,
                canUndo = undoManager.canUndo,
                canRedo = undoManager.canRedo,
                currentFrame = state.currentFrame / state.fps.coerceAtLeast(1) * clampedFps,
                statusMessage = "عدد الإطارات: $clampedFps"
            )
        }
    }

    private fun startPlayback() {
        playbackJob?.cancel()
        val start = _uiState.value
        val startClip = getActiveClip(start.scene)
        if (startClip != null && !startClip.loop &&
            start.currentFrame >= computeTotalFrames(startClip, start.fps) - 0.5f
        ) {
            setFrame(0f)
        }
        _uiState.update { it.copy(isPlaying = true) }

        playbackJob = viewModelScope.launch {
            var lastTimeNanos = System.nanoTime()
            while (isActive && _uiState.value.isPlaying) {
                val currentFps = _uiState.value.fps.coerceIn(1, 120)
                val frameDelayMs = (1000L / currentFps).coerceAtLeast(8L)
                delay(frameDelayMs)

                val nowNanos = System.nanoTime()
                val deltaSec = ((nowNanos - lastTimeNanos) / 1_000_000_000.0).toFloat()
                    .coerceIn(0f, 0.25f)
                lastTimeNanos = nowNanos

                val state = _uiState.value
                val clip = getActiveClip(state.scene)
                val totalFrames = computeTotalFrames(clip, state.fps)
                var nextFrame = state.currentFrame + deltaSec * state.fps
                if (nextFrame > totalFrames) {
                    if (clip == null || clip.loop) {
                        nextFrame %= totalFrames.coerceAtLeast(1f)
                    } else {
                        nextFrame = totalFrames
                        _uiState.update { it.copy(currentFrame = nextFrame, isPlaying = false) }
                        setFrame(nextFrame)
                        break
                    }
                }

                _uiState.update { current ->
                    val active = getActiveClip(current.scene)
                    current.copy(
                        scene = if (active != null) AnimationEngine.applyClipAtFrame(current.scene, active, nextFrame) else current.scene,
                        currentFrame = nextFrame,
                        sceneVersion = current.sceneVersion + 1
                    )
                }
            }
        }
    }

    private fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update { if (it.isPlaying) it.copy(isPlaying = false) else it }
    }

    // -------------------------------------------------------------------------
    // Undo / Redo
    // -------------------------------------------------------------------------

    fun undo() = restoreHistory(redo = false)

    fun redo() = restoreHistory(redo = true)

    private fun restoreHistory(redo: Boolean) {
        sliderUndoCaptured = false
        gizmoDragUndoCaptured = false
        commitSculptStroke()
        val state = _uiState.value
        val label = if (redo) undoManager.redoLabel else undoManager.undoLabel
        val restored = (if (redo) undoManager.redo(state.scene) else undoManager.undo(state.scene)) ?: return
        val clip = getActiveClip(restored)
        val fps = clip?.fps?.coerceIn(1, 120) ?: DEFAULT_FPS
        val ids = restored.nodes.mapTo(HashSet()) { it.id }
        _uiState.update { current ->
            current.copy(
                scene = restored,
                fps = fps,
                currentFrame = (current.currentFrame / current.fps.coerceAtLeast(1) * fps)
                    .coerceIn(0f, computeTotalFrames(clip, fps)),
                selectedNodeId = current.selectedNodeId?.takeIf { it in ids },
                extraSelectedIds = current.extraSelectedIds.intersect(ids),
                elementSelection = null,
                canUndo = undoManager.canUndo,
                canRedo = undoManager.canRedo,
                statusMessage = if (redo) "تمت الإعادة: $label" else "تم التراجع: $label",
                sceneVersion = current.sceneVersion + 1
            )
        }
    }

    // -------------------------------------------------------------------------
    // 3D Export & Viewport PNG Render
    // -------------------------------------------------------------------------

    private fun publishToDownloads(file: File, mime: String): String {
        val app = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/RoModel")
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("تعذر إنشاء الملف")
            try {
                val out = app.contentResolver.openOutputStream(uri) ?: error("تعذر كتابة الملف")
                out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                check(app.contentResolver.update(uri, ready, null, null) > 0) { "تعذر نشر الملف" }
            } catch (error: Exception) {
                runCatching { app.contentResolver.delete(uri, null, null) }
                throw error
            }
            return "Download/RoModel/${file.name}"
        }
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("التخزين غير متاح")
        val target = File(dir, file.name)
        file.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    private class ImportedPart(
        val name: String,
        val mesh: MeshData,
        val color: FloatArray = floatArrayOf(0.78f, 0.80f, 0.84f, 1.0f),
        val opacity: Float = 1.0f,
        val transform: Transform? = null
    )

    private fun childElements(parent: org.w3c.dom.Element): List<org.w3c.dom.Element> {
        val nodes = parent.childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? org.w3c.dom.Element }
    }

    private fun readNumber(element: org.w3c.dom.Element?, tag: String, fallback: Float): Float =
        element?.getElementsByTagName(tag)?.item(0)?.textContent?.trim()?.let(ImportLimits::number) ?: fallback

    private fun parseRbxmx(stream: java.io.InputStream): List<ImportedPart> {
        val doc = ImportLimits.xml(stream)
        var triangles = 0
        val items = doc.getElementsByTagName("Item")
        val parts = ArrayList<ImportedPart>()
        for (i in 0 until items.length) {
            val item = items.item(i) as org.w3c.dom.Element
            val itemClass = item.getAttribute("class")
            if (itemClass != "Part" && itemClass != "WedgePart" && itemClass != "CornerWedgePart") continue
            val props = childElements(item).firstOrNull { it.tagName == "Properties" } ?: continue
            val byName = childElements(props).associateBy { it.getAttribute("name") }
            val transparency = byName["Transparency"]?.textContent?.trim()?.let(ImportLimits::number) ?: 0f
            if (transparency >= 1f) continue
            val size = byName["size"] ?: byName["Size"]
            val cf = byName["CFrame"]
            val argb = byName["Color3uint8"]?.textContent?.trim()?.toLongOrNull() ?: 0xFFA3A2A5L
            val sphereMesh = childElements(item).any { child ->
                child.getAttribute("class") == "SpecialMesh" &&
                    child.getElementsByTagName("token").let { tokens ->
                        tokens.length > 0 && tokens.item(0).textContent.trim() == "3"
                    }
            }
            val shapeToken = byName["shape"]?.textContent?.trim()
            val shape = when {
                itemClass == "WedgePart" -> "wedge"
                itemClass == "CornerWedgePart" -> "corner"
                shapeToken == "2" -> "cylinder"
                shapeToken == "0" || sphereMesh -> "ball"
                else -> "block"
            }
            val sx = readNumber(size, "X", 1f)
            val sy = readNumber(size, "Y", 1f)
            val sz = readNumber(size, "Z", 1f)
            val r = floatArrayOf(
                readNumber(cf, "R00", 1f), readNumber(cf, "R01", 0f), readNumber(cf, "R02", 0f),
                readNumber(cf, "R10", 0f), readNumber(cf, "R11", 1f), readNumber(cf, "R12", 0f),
                readNumber(cf, "R20", 0f), readNumber(cf, "R21", 0f), readNumber(cf, "R22", 1f)
            )
            if (shape == "cylinder") {
                for (row in 0..2) {
                    val first = r[row * 3]
                    r[row * 3] = -r[row * 3 + 1]
                    r[row * 3 + 1] = first
                }
            } else if (shape == "wedge") {
                for (row in 0..2) {
                    r[row * 3] = -r[row * 3]
                    r[row * 3 + 2] = -r[row * 3 + 2]
                }
            }
            val pitch = kotlin.math.atan2(r[7], r[8])
            val yaw = kotlin.math.asin((-r[6]).coerceIn(-1f, 1f))
            val roll = kotlin.math.atan2(r[3], r[0])
            val toDeg = (180.0 / Math.PI).toFloat()
            require(parts.size < 1024) { ImportLimits.TOO_LARGE }
            parts.add(
                ImportedPart(
                    name = byName["Name"]?.textContent ?: "Part",
                    mesh = when (shape) {
                        "ball" -> PrimitiveGenerator.createUVSphere()
                        "cylinder" -> PrimitiveGenerator.createCylinder()
                        "wedge" -> PrimitiveGenerator.createWedge(sx, sy, sz)
                        "corner" -> PrimitiveGenerator.createCornerWedge(sx, sy, sz)
                        else -> PrimitiveGenerator.createBox(sx, sy, sz)
                    },
                    color = floatArrayOf(
                        ((argb shr 16) and 0xFFL) / 255f,
                        ((argb shr 8) and 0xFFL) / 255f,
                        (argb and 0xFFL) / 255f,
                        1.0f
                    ),
                    opacity = 1f - transparency.coerceIn(0f, 1f),
                    transform = Transform(
                        position = Vec3(
                            readNumber(cf, "X", 0f),
                            readNumber(cf, "Y", 0f),
                            readNumber(cf, "Z", 0f)
                        ),
                        rotationDeg = Vec3(pitch * toDeg, yaw * toDeg, roll * toDeg),
                        scale = when (shape) {
                            "ball" -> Vec3(sx, sy, sz)
                            "cylinder" -> Vec3(sy, sx, sz)
                            else -> Vec3.ONE
                        }
                    )
                )
            )
            triangles += parts.last().mesh.triangleCount
            require(triangles <= ImportLimits.MAX_TRIANGLES) { ImportLimits.TOO_LARGE }
        }
        return parts
    }

    private fun readImport(uris: List<Uri>): List<ImportedPart> {
        val resolver = getApplication<Application>().contentResolver
        val files = uris.map { uri ->
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "model"
            name to uri
        }
        val model = files.firstOrNull { (name, _) ->
            listOf(".obj", ".stl", ".rbxmx").any { name.endsWith(it, ignoreCase = true) }
        } ?: error("الصيغ المدعومة: OBJ و STL و RBXMX")
        val fileName = model.first
        val baseName = fileName.substringBeforeLast('.')

        var color = floatArrayOf(0.78f, 0.80f, 0.84f, 1.0f)
        val mtl = files.firstOrNull { it.first.endsWith(".mtl", ignoreCase = true) }
        if (mtl != null && fileName.endsWith(".obj", ignoreCase = true)) {
            resolver.openInputStream(mtl.second)?.use { source ->
                val text = ImportLimits.bounded(source, 1024 * 1024).bufferedReader().readText()
                val kd = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("Kd ") }
                    ?.split(Regex("\\s+"), limit = 5)
                if (kd != null && kd.size >= 4) {
                    color = FloatArray(4) { if (it == 3) 1f else ImportLimits.number(kd[it + 1]) }
                }
            }
        }

        val input = resolver.openInputStream(model.second) ?: error("تعذر فتح الملف")
        val parts = input.use { stream ->
            when {
                fileName.endsWith(".rbxmx", ignoreCase = true) -> parseRbxmx(stream)
                fileName.endsWith(".obj", ignoreCase = true) ->
                    listOf(ImportedPart(baseName, ModelExchange.importObj(stream, fileName), color))
                else -> listOf(ImportedPart(baseName, ModelExchange.importStl(ImportLimits.bounded(stream, ImportLimits.MODEL_BYTES).readBytes())))
            }
        }
        if (parts.isEmpty() || parts.all { it.mesh.triangleCount == 0 }) error("الملف لا يحتوي على مجسم")
        return parts
    }

    private fun importedNodes(scene: StudioScene, parts: List<ImportedPart>): List<SceneNode> {
        val names = scene.nodes.mapTo(HashSet()) { it.name }
        return parts.map { part ->
            var name = part.name
            var suffix = 2
            while (!names.add(name)) name = "${part.name}_${suffix++}"
            SceneNode(
                id = UUID.randomUUID().toString(),
                name = name,
                type = NodeType.MESH,
                mesh = part.mesh,
                material = MaterialData(name = "${name}_Mat", baseColor = part.color, opacity = part.opacity),
                transform = part.transform ?: Transform(position = Vec3(0f, 0.5f, 0f))
            )
        }
    }

    suspend fun importAsProject(name: String, uris: List<Uri>, unit: UnitSystem): String =
        withContext(Dispatchers.IO) {
            val parts = readImport(uris)
            val scene = ProjectStorage.buildBlankTemplate(ProjectMetadata(name = name, unitSystem = unit))
            val result = scene.copy(nodes = scene.nodes + importedNodes(scene, parts))
            ProjectStorage.saveProject(getApplication(), result).id
        }

    fun importModel(uris: List<Uri>) {
        if (!projectLoaded || closing) return setStatus("انتظر اكتمال فتح المشروع")
        val session = projectSession
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { readImport(uris) } }
            if (session != projectSession) return@launch
            result.onSuccess { parts ->
                val added = importedNodes(_uiState.value.scene, parts)
                mutateScene(
                    undoLabel = "استيراد",
                    newSelectedId = added.first().id,
                    updateSelection = true,
                    status = "تم استيراد المجسمات: ${added.size}"
                ) { current ->
                    current.copy(nodes = current.nodes + added)
                }
            }.onFailure { err ->
                setStatus("فشل الاستيراد: ${err.message ?: ""}")
            }
        }
    }

    fun exportScene(format: String) {
        val normalized = format.trim().uppercase(Locale.US)
        if (normalized !in listOf("OBJ", "STL", "GLB", "RBXMX")) {
            setStatus("صيغة غير مدعومة: $format")
            return
        }
        val scene = _uiState.value.scene
        setStatus("جارٍ التصدير...")
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val exportsDir = ensureExportsDir()
                val safeName = sanitizeFilename(scene.metadata.name)
                val ext = normalized.lowercase(Locale.US)
                val outFile = File(exportsDir, "${safeName}_${timestampSuffix()}.$ext")

                when (normalized) {
                    "OBJ" -> ModelExchange.exportObj(scene, outFile)
                    "STL" -> ModelExchange.exportStl(scene, outFile)
                    "GLB" -> ModelExchange.exportGlb(scene, outFile, getApplication<Application>())
                    else -> ModelExchange.exportRbxmx(scene, outFile)
                }

                val place = publishToDownloads(outFile, "application/octet-stream")
                val mtl = File(outFile.parentFile, "${outFile.nameWithoutExtension}.mtl")
                if (normalized == "OBJ" && mtl.exists()) publishToDownloads(mtl, "application/octet-stream")
                setStatus("تم التصدير إلى $place")
            }.onFailure { err ->
                setStatus("فشل التصدير: ${err.message ?: ""}")
            }
        }
    }

    fun renderViewportPng(capture: ((Bitmap?) -> Unit) -> Unit) {
        val session = projectSession
        val name = _uiState.value.scene.metadata.name
        setStatus("جارٍ التقاط الصورة")
        capture { bitmap ->
            if (session != projectSession) {
                bitmap?.recycle()
            } else if (bitmap == null) {
                setStatus("تعذر التقاط المشهد، انتظر ظهور المجسم ثم أعد المحاولة")
            } else {
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        saveRenderedBitmap(bitmap, name)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    fun saveRenderedBitmap(bitmap: Bitmap, name: String = _uiState.value.scene.metadata.name): File? {
        return runCatching {
            val exportsDir = ensureExportsDir()
            val safeName = sanitizeFilename(name)
            val outFile = File(exportsDir, "${safeName}_Render_${timestampSuffix()}.png")
            FileOutputStream(outFile).use { stream ->
                val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                if (!ok) error("PNG compression failed")
                stream.flush()
            }
            val place = publishToDownloads(outFile, "image/png")
            setStatus("تم حفظ الصورة في $place")
            outFile
        }.onFailure { err ->
            setStatus("Render save failed: ${err.message ?: "unknown error"}")
        }.getOrNull()
    }

    override fun onCleared() {
        playbackJob?.cancel()
        playbackJob = null
        super.onCleared()
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private fun mutateScene(
        undoLabel: String?,
        newSelectedId: String? = null,
        updateSelection: Boolean = false,
        status: String? = null,
        transform: (StudioScene) -> StudioScene
    ) {
        val current = _uiState.value
        if (undoLabel != null) {
            undoManager.pushSnapshot(undoLabel, current.scene)
        }
        val nextScene = transform(current.scene)
        _uiState.update { state ->
            state.copy(
                scene = nextScene,
                selectedNodeId = if (updateSelection) newSelectedId else state.selectedNodeId,
                extraSelectedIds = if (updateSelection) emptySet() else state.extraSelectedIds,
                postProcessSelected = if (updateSelection) false else state.postProcessSelected,
                canUndo = undoManager.canUndo,
                canRedo = undoManager.canRedo,
                statusMessage = status ?: state.statusMessage,
                sceneVersion = state.sceneVersion + 1
            )
        }
    }

    private fun setStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private fun recordAutoKeyframe(scene: StudioScene, nodeId: String, frame: Float): StudioScene {
        val ensured = ensureActiveClip(scene)
        val clip = getActiveClip(ensured) ?: return ensured
        val node = ensured.findNode(nodeId) ?: return ensured
        val updated = AnimationEngine.insertKeyframe(
            clip = clip,
            node = node,
            frame = frame.roundToInt().coerceAtLeast(0),
            easing = EasingType.EASE_IN_OUT
        )
        return ensured.copy(clips = ensured.clips.map { if (it.id == updated.id) updated else it })
    }

    private fun ensureActiveClip(scene: StudioScene): StudioScene {
        if (scene.clips.isNotEmpty()) {
            val activeExists = scene.activeClipId != null && scene.clips.any { it.id == scene.activeClipId }
            return if (activeExists) scene else scene.copy(activeClipId = scene.clips.first().id)
        }
        val defaultClip = AnimationClip(
            id = UUID.randomUUID().toString(),
            name = "MainClip",
            durationSec = DEFAULT_DURATION_SEC,
            fps = DEFAULT_FPS,
            loop = true
        )
        return scene.copy(
            clips = listOf(defaultClip),
            activeClipId = defaultClip.id
        )
    }

    private fun getActiveClip(scene: StudioScene): AnimationClip? {
        val activeId = scene.activeClipId
        return if (activeId != null) {
            scene.clips.firstOrNull { it.id == activeId } ?: scene.clips.firstOrNull()
        } else {
            scene.clips.firstOrNull()
        }
    }

    private fun computeTotalFrames(clip: AnimationClip?, fps: Int): Float {
        val duration = clip?.durationSec?.coerceAtLeast(0.1f) ?: DEFAULT_DURATION_SEC
        return (duration * fps.coerceIn(1, 120)).coerceAtLeast(1f)
    }

    private fun createStarterScene(projectId: String = UUID.randomUUID().toString()): StudioScene {
        val defaultClip = AnimationClip(
            id = UUID.randomUUID().toString(),
            name = "MainClip",
            durationSec = DEFAULT_DURATION_SEC,
            fps = DEFAULT_FPS,
            loop = true
        )
        val cubeNode = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Cube",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, 0.5f, 0f)),
            mesh = PrimitiveGenerator.createCube(1.0f),
            material = MaterialData(
                name = "StudioClay",
                baseColor = floatArrayOf(0.76f, 0.80f, 0.86f, 1.0f),
                metallic = 0.05f,
                roughness = 0.48f
            )
        )
        val keyLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "KeyLight",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(5f, 7f, 5f),
                rotationDeg = Vec3(-45f, 35f, 0f)
            ),
            light = LightData(
                kind = LightKind.DIRECTIONAL,
                color = floatArrayOf(1.0f, 0.97f, 0.92f),
                intensity = 1.6f
            )
        )
        return StudioScene(
            metadata = ProjectMetadata(
                id = projectId,
                name = "Untitled Scene"
            ),
            nodes = listOf(cubeNode, keyLight),
            clips = listOf(defaultClip),
            activeClipId = defaultClip.id
        )
    }

    private fun createMeshNode(
        scene: StudioScene,
        baseName: String,
        mesh: MeshData,
        material: MaterialData = MaterialData(name = "${baseName}_Mat"),
        parentId: String? = null
    ): SceneNode = SceneNode(
        id = UUID.randomUUID().toString(),
        name = generateUniqueName(scene, baseName),
        type = NodeType.MESH,
        parentId = parentId,
        transform = Transform(position = Vec3(0f, 0.5f, 0f)),
        mesh = mesh,
        material = material
    )

    private fun generateUniqueName(scene: StudioScene, baseName: String): String {
        val existing = scene.nodes.map { it.name }.toSet()
        if (baseName !in existing) return baseName
        var index = 2
        while ("${baseName}_$index" in existing) {
            index++
        }
        return "${baseName}_$index"
    }

    private fun collectSubtreeIds(scene: StudioScene, rootId: String): Set<String> {
        val result = LinkedHashSet<String>()
        val queue = ArrayDeque<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (result.add(current)) {
                for (child in scene.nodes) {
                    if (child.parentId == current) {
                        queue.add(child.id)
                    }
                }
            }
        }
        return result
    }

    private fun axisVector(axis: Int): Vec3 = when (axis) {
        0 -> Vec3.UNIT_X
        1 -> Vec3.UNIT_Y
        2 -> Vec3.UNIT_Z
        else -> Vec3.ONE
    }

    private fun sanitizeScale(scale: Vec3): Vec3 = Vec3(
        x = (if (scale.x.isFinite()) scale.x else 1f).coerceIn(MIN_SCALE, MAX_SCALE),
        y = (if (scale.y.isFinite()) scale.y else 1f).coerceIn(MIN_SCALE, MAX_SCALE),
        z = (if (scale.z.isFinite()) scale.z else 1f).coerceIn(MIN_SCALE, MAX_SCALE)
    )

    private fun ensureExportsDir(): File {
        val exportsDir = ProjectStorage.exportsDir(getApplication())
        if (!exportsDir.exists()) {
            exportsDir.mkdirs()
        }
        return exportsDir
    }

    private fun sanitizeFilename(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_")
        return cleaned.ifBlank { "RoModel_Scene" }
    }

    private fun timestampSuffix(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    private data class EnvironmentConfig(
        val ambientColor: FloatArray,
        val backgroundColor: FloatArray,
        val postProcess: PostProcessSettings,
        val label: String
    )

    companion object {
        private const val RECOVERY_INTERVAL_MS = 15_000L
        private const val DEFAULT_FPS = 60
        private const val DEFAULT_DURATION_SEC = 4.0f
        private const val MIN_SCALE = 0.001f
        private const val MAX_SCALE = 10_000f
    }
}
