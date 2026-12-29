package com.logosforgestudios.romodel.engine.io

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.mesh.PrimitiveGenerator
import com.logosforgestudios.romodel.engine.scene.AnimationClip
import com.logosforgestudios.romodel.engine.scene.AnimationTrack
import com.logosforgestudios.romodel.engine.scene.BoneData
import com.logosforgestudios.romodel.engine.scene.EasingType
import com.logosforgestudios.romodel.engine.scene.Keyframe
import com.logosforgestudios.romodel.engine.scene.LightData
import com.logosforgestudios.romodel.engine.scene.LightKind
import com.logosforgestudios.romodel.engine.scene.MaterialAlphaMode
import com.logosforgestudios.romodel.engine.scene.MaterialData
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.NodeType
import com.logosforgestudios.romodel.engine.scene.ProjectMetadata
import com.logosforgestudios.romodel.engine.scene.SceneNode
import com.logosforgestudios.romodel.engine.scene.ShadingMode
import com.logosforgestudios.romodel.engine.scene.StudioScene
import com.logosforgestudios.romodel.engine.scene.StudioSettings
import com.logosforgestudios.romodel.engine.scene.ThemePreset
import com.logosforgestudios.romodel.engine.scene.Transform
import com.logosforgestudios.romodel.engine.scene.UnitSystem
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class OpenSource { SAVED, RECOVERY, BACKUP }

data class OpenedProject(val scene: StudioScene, val source: OpenSource)

/**
 * Snapshot of real device hardware, storage, and graphics capabilities.
 */
data class HardwareReport(
    val abiList: String,
    val primaryAbi: String,
    val cpuCores: Int,
    val totalRamMb: Long,
    val freeStorageMb: Long,
    val glRenderer: String,
    val glVersion: String,
    val nativeEngineOk: Boolean
)

/**
 * Manages RoModel's on-device workspace filesystem, project persistence (`.romodel` JSON),
 * studio preferences, starter templates, and live hardware inspection.
 */
object ProjectStorage {

    private const val WORKSPACE_DIR_NAME = "romodel_workspace"
    private const val PROJECTS_DIR_NAME = "projects"
    private const val ASSETS_DIR_NAME = "assets"
    private const val TEXTURES_DIR_NAME = "textures"
    private const val EXPORTS_DIR_NAME = "exports"
    private const val AUTOSAVE_DIR_NAME = "autosave"
    private const val MANIFEST_FILE_NAME = "workspace_manifest.json"
    private const val PROJECT_EXT = ".romodel"
    private const val PREFS_NAME = "romodel_studio_settings"
    private const val CURRENT_SCHEMA_VERSION = 1

    fun workspaceRoot(context: Context): File = File(context.filesDir, WORKSPACE_DIR_NAME)

    fun projectsDir(context: Context): File = File(workspaceRoot(context), PROJECTS_DIR_NAME)

    fun texturesDir(context: Context): File =
        File(File(workspaceRoot(context), ASSETS_DIR_NAME), TEXTURES_DIR_NAME)

    fun exportsDir(context: Context): File = File(workspaceRoot(context), EXPORTS_DIR_NAME)

    fun autosaveDir(context: Context): File = File(workspaceRoot(context), AUTOSAVE_DIR_NAME)

    fun projectFile(context: Context, projectId: String): File {
        val safeId = sanitizeId(projectId)
        val current = File(projectsDir(context), "$safeId$PROJECT_EXT")
        if (current.isFile) return current
        return File(projectsDir(context), "$safeId.rublend").takeIf { it.isFile } ?: current
    }

    /**
     * Queries live Android hardware, memory, storage, and OpenGL diagnostics without any mocked data.
     */
    fun inspectHardware(
        context: Context,
        glRenderer: String,
        glVersion: String,
        nativeOk: Boolean
    ): HardwareReport {
        val abis = Build.SUPPORTED_ABIS ?: emptyArray()
        val abiList = if (abis.isNotEmpty()) abis.joinToString(", ") else "unknown"
        val primaryAbi = abis.firstOrNull() ?: "unknown"
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)

        val statFs = StatFs(context.filesDir.absolutePath)
        val freeStorageMb = (statFs.availableBytes / (1024L * 1024L)).coerceAtLeast(0L)

        return HardwareReport(
            abiList = abiList,
            primaryAbi = primaryAbi,
            cpuCores = cpuCores,
            totalRamMb = totalRamMb,
            freeStorageMb = freeStorageMb,
            glRenderer = glRenderer,
            glVersion = glVersion,
            nativeEngineOk = nativeOk
        )
    }

    /**
     * Creates all workspace directories, writes a starter workspace manifest if missing,
     * and seeds a default demo project when the projects directory is empty.
     */
    fun initializeWorkspace(context: Context): Boolean {
        val dirs = listOf(
            workspaceRoot(context),
            projectsDir(context),
            texturesDir(context),
            exportsDir(context),
            autosaveDir(context)
        )
        for (dir in dirs) {
            if (!dir.exists() && !dir.mkdirs()) {
                return false
            }
        }

        val manifestFile = File(workspaceRoot(context), MANIFEST_FILE_NAME)
        if (!manifestFile.exists()) {
            val manifest = JSONObject().apply {
                put("engine", "RoModel")
                put("schemaVersion", CURRENT_SCHEMA_VERSION)
                put("createdAtEpochMs", System.currentTimeMillis())
                put("projectsDir", PROJECTS_DIR_NAME)
                put("texturesDir", "$ASSETS_DIR_NAME/$TEXTURES_DIR_NAME")
                put("exportsDir", EXPORTS_DIR_NAME)
                put("autosaveDir", AUTOSAVE_DIR_NAME)
            }
            writeTextAtomically(manifestFile, manifest.toString(2))
        }

        val existingProjects = projectsDir(context).listFiles { file ->
            file.isFile && (file.name.endsWith(PROJECT_EXT) || file.name.endsWith(".rublend"))
        }
        if (existingProjects.isNullOrEmpty()) {
            val settings = loadSettings(context)
            createProjectFromTemplate(
                context = context,
                name = "RoModel Studio Stage",
                template = "Studio Turntable",
                unitSystem = settings.unitSystem
            )
        }

        return dirs.all { it.exists() && it.isDirectory && it.canWrite() }
    }

    fun loadSettings(context: Context): StudioSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val defaults = StudioSettings()
        return StudioSettings(
            unitSystem = parseEnum(prefs.getString("unitSystem", null), defaults.unitSystem),
            themePreset = parseEnum(prefs.getString("themePreset", null), defaults.themePreset),
            shadingMode = parseEnum(prefs.getString("shadingMode", null), defaults.shadingMode),
            showGrid = prefs.getBoolean("showGrid", defaults.showGrid),
            showAxes = prefs.getBoolean("showAxes", defaults.showAxes),
            showWireframeOverlay = prefs.getBoolean("showWireframeOverlay", defaults.showWireframeOverlay),
            snapToGrid = prefs.getBoolean("snapToGrid", defaults.snapToGrid),
            gridStep = prefs.getFloat("gridStep", defaults.gridStep),
            angleSnapDeg = prefs.getFloat("angleSnapDeg", defaults.angleSnapDeg),
            autosaveIntervalSec = prefs.getInt("autosaveIntervalSec", defaults.autosaveIntervalSec),
            undoHistoryLimit = prefs.getInt("undoHistoryLimit", defaults.undoHistoryLimit),
            setupComplete = prefs.getBoolean("setupComplete", defaults.setupComplete),
            renderEngine = parseEnum(prefs.getString("renderEngine", null), defaults.renderEngine),
            targetFps = prefs.getInt("targetFps", defaults.targetFps),
            gizmoSensitivity = prefs.getFloat("gizmoSensitivity", defaults.gizmoSensitivity),
            orbitSensitivity = prefs.getFloat("orbitSensitivity", defaults.orbitSensitivity),
            outlineColorHex = prefs.getLong("outlineColorHex", defaults.outlineColorHex),
            outlineThickness = prefs.getFloat("outlineThickness", defaults.outlineThickness),
            showStatsOverlay = prefs.getBoolean("showStatsOverlay", defaults.showStatsOverlay),
            renderScale = prefs.getFloat("renderScale", defaults.renderScale),
            shadowMapSize = prefs.getInt("shadowMapSize", defaults.shadowMapSize),
            hdrQuality = parseEnum(prefs.getString("hdrQuality", null), defaults.hdrQuality),
            shadowType = parseEnum(prefs.getString("shadowType", null), defaults.shadowType),
            msaaSamples = prefs.getInt("msaaSamples", defaults.msaaSamples),
            taaEnabled = prefs.getBoolean("taaEnabled", defaults.taaEnabled),
            fxaaEnabled = prefs.getBoolean("fxaaEnabled", defaults.fxaaEnabled),
            ditheringEnabled = prefs.getBoolean("ditheringEnabled", defaults.ditheringEnabled),
            aoQuality = parseEnum(prefs.getString("aoQuality", null), defaults.aoQuality),
            ssrEnabled = prefs.getBoolean("ssrEnabled", defaults.ssrEnabled),
            guardBandEnabled = prefs.getBoolean("guardBandEnabled", defaults.guardBandEnabled),
            frustumCullingEnabled = prefs.getBoolean("frustumCullingEnabled", defaults.frustumCullingEnabled)
        )
    }

    fun saveSettings(context: Context, settings: StudioSettings) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("unitSystem", settings.unitSystem.name)
            .putString("themePreset", settings.themePreset.name)
            .putString("shadingMode", settings.shadingMode.name)
            .putBoolean("showGrid", settings.showGrid)
            .putBoolean("showAxes", settings.showAxes)
            .putBoolean("showWireframeOverlay", settings.showWireframeOverlay)
            .putBoolean("snapToGrid", settings.snapToGrid)
            .putFloat("gridStep", settings.gridStep)
            .putFloat("angleSnapDeg", settings.angleSnapDeg)
            .putInt("autosaveIntervalSec", settings.autosaveIntervalSec)
            .putInt("undoHistoryLimit", settings.undoHistoryLimit)
            .putBoolean("setupComplete", settings.setupComplete)
            .putString("renderEngine", settings.renderEngine.name)
            .putInt("targetFps", settings.targetFps)
            .putFloat("gizmoSensitivity", settings.gizmoSensitivity)
            .putFloat("orbitSensitivity", settings.orbitSensitivity)
            .putLong("outlineColorHex", settings.outlineColorHex)
            .putFloat("outlineThickness", settings.outlineThickness)
            .putBoolean("showStatsOverlay", settings.showStatsOverlay)
            .putFloat("renderScale", settings.renderScale)
            .putInt("shadowMapSize", settings.shadowMapSize)
            .putString("hdrQuality", settings.hdrQuality.name)
            .putString("shadowType", settings.shadowType.name)
            .putInt("msaaSamples", settings.msaaSamples)
            .putBoolean("taaEnabled", settings.taaEnabled)
            .putBoolean("fxaaEnabled", settings.fxaaEnabled)
            .putBoolean("ditheringEnabled", settings.ditheringEnabled)
            .putString("aoQuality", settings.aoQuality.name)
            .putBoolean("ssrEnabled", settings.ssrEnabled)
            .putBoolean("guardBandEnabled", settings.guardBandEnabled)
            .putBoolean("frustumCullingEnabled", settings.frustumCullingEnabled)
            .apply()
    }

    fun listProjects(context: Context): List<ProjectMetadata> {
        val dir = projectsDir(context)
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        val files = dir.listFiles { file ->
            file.isFile && (file.name.endsWith(PROJECT_EXT) || file.name.endsWith(".rublend"))
        } ?: return emptyList()

        val result = ArrayList<ProjectMetadata>(files.size)
        for (file in files) {
            val id = file.nameWithoutExtension
            if (file != projectFile(context, id)) continue
            val root = readRoot(file, id) ?: readRoot(SafeFiles.backupOf(file), id) ?: continue
            result.add(deserializeMetadata(root.getJSONObject("metadata"), id))
        }
        result.sortByDescending { it.modifiedAtEpochMs }
        return result
    }

    fun saveProject(context: Context, scene: StudioScene): ProjectMetadata {
        val dir = projectsDir(context)
        if (!dir.exists()) dir.mkdirs()

        val now = System.currentTimeMillis()
        val updatedMeta = scene.metadata.copy(
            id = sanitizeId(scene.metadata.id.ifBlank { UUID.randomUUID().toString() }),
            modifiedAtEpochMs = now,
            objectCount = scene.nodes.size,
            schemaVersion = CURRENT_SCHEMA_VERSION
        )
        val sceneToWrite = scene.copy(metadata = updatedMeta)
        val json = serializeScene(sceneToWrite)
        val target = projectFile(context, updatedMeta.id)
        writeTextAtomically(target, json.toString())
        // The saved file now holds everything; a recovery snapshot would only be stale.
        recoveryFile(context, updatedMeta.id).let {
            it.delete()
            SafeFiles.backupOf(it).delete()
        }
        return updatedMeta
    }

    fun saveAutosave(context: Context, scene: StudioScene): File {
        val dir = autosaveDir(context)
        if (!dir.exists()) dir.mkdirs()
        val target = recoveryFile(context, scene.metadata.id.ifBlank { "autosave" })
        val stamped = scene.copy(metadata = scene.metadata.copy(modifiedAtEpochMs = System.currentTimeMillis()))
        writeTextAtomically(target, serializeScene(stamped).toString())
        return target
    }

    fun recoveryFile(context: Context, projectId: String): File =
        File(autosaveDir(context), "${sanitizeId(projectId)}_autosave$PROJECT_EXT")

    /**
     * Picks what to open: a recovery snapshot newer than the saved file (the app stopped before
     * saving), else the saved file, else its previous version.
     */
    fun openProject(context: Context, projectId: String): OpenedProject? {
        val file = projectFile(context, projectId)
        val id = sanitizeId(projectId)
        val saved = parseFile(file, id)
        val recovery = recoveryFile(context, id).let { parseFile(it, id) ?: parseFile(SafeFiles.backupOf(it), id) }
        if (recovery != null &&
            (saved == null || recovery.metadata.modifiedAtEpochMs > saved.metadata.modifiedAtEpochMs)
        ) {
            return OpenedProject(recovery, OpenSource.RECOVERY)
        }
        if (saved != null) return OpenedProject(saved, OpenSource.SAVED)
        return parseFile(SafeFiles.backupOf(file), id)?.let { OpenedProject(it, OpenSource.BACKUP) }
    }

    fun loadProject(context: Context, projectId: String): StudioScene? =
        openProject(context, projectId)?.scene

    fun createProjectFromTemplate(
        context: Context,
        name: String,
        template: String,
        unitSystem: UnitSystem
    ): StudioScene {
        val now = System.currentTimeMillis()
        val projectId = UUID.randomUUID().toString()
        val cleanName = name.trim().ifEmpty { "Untitled Scene" }
        val metadata = ProjectMetadata(
            id = projectId,
            name = cleanName,
            author = "RoModel Artist",
            createdAtEpochMs = now,
            modifiedAtEpochMs = now,
            schemaVersion = CURRENT_SCHEMA_VERSION,
            unitSystem = unitSystem
        )

        val scene = when (template.trim().lowercase()) {
            "blank" -> buildBlankTemplate(metadata)
            "r6 character stage" -> buildR6CharacterStageTemplate(metadata)
            "low-poly terrain" -> buildLowPolyTerrainTemplate(metadata)
            else -> buildStudioTurntableTemplate(metadata)
        }

        val savedMeta = saveProject(context, scene)
        return scene.copy(metadata = savedMeta)
    }

    fun deleteProject(context: Context, projectId: String) {
        val file = projectFile(context, projectId)
        if (file.exists()) {
            file.delete()
        }
        SafeFiles.backupOf(file).delete()
        val autosave = File(autosaveDir(context), "${sanitizeId(projectId)}_autosave$PROJECT_EXT")
        if (autosave.exists()) {
            autosave.delete()
        }
        SafeFiles.backupOf(autosave).delete()
    }

    fun duplicateProject(context: Context, projectId: String): ProjectMetadata? {
        val original = loadProject(context, projectId) ?: return null
        val now = System.currentTimeMillis()
        val copyId = UUID.randomUUID().toString()
        val copyName = "${original.metadata.name} (Copy)"
        val duplicated = original.deepCopy().copy(
            metadata = original.metadata.copy(
                id = copyId,
                name = copyName,
                createdAtEpochMs = now,
                modifiedAtEpochMs = now
            )
        )
        return saveProject(context, duplicated)
    }

    // -------------------------------------------------------------------------
    // Template builders
    // -------------------------------------------------------------------------

    internal fun buildBlankTemplate(metadata: ProjectMetadata): StudioScene {
        val keyLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Key Sun",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(4.0f, 6.0f, 4.0f),
                rotationDeg = Vec3(-45.0f, 35.0f, 0.0f)
            ),
            light = LightData(
                kind = LightKind.DIRECTIONAL,
                color = floatArrayOf(1.0f, 0.98f, 0.94f),
                intensity = 1.8f,
                castShadows = true
            )
        )
        val camera = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Main Camera",
            type = NodeType.CAMERA,
            transform = Transform(
                position = Vec3(3.6f, 2.6f, 4.4f),
                rotationDeg = Vec3(-22.0f, 38.0f, 0.0f)
            )
        )
        return StudioScene(
            metadata = metadata,
            nodes = listOf(keyLight, camera),
            ambientColor = floatArrayOf(0.20f, 0.22f, 0.26f),
            backgroundColor = floatArrayOf(0.11f, 0.12f, 0.15f)
        )
    }

    private fun buildStudioTurntableTemplate(metadata: ProjectMetadata): StudioScene {
        val stageId = UUID.randomUUID().toString()
        val pedestalId = UUID.randomUUID().toString()
        val heroTorusId = UUID.randomUUID().toString()
        val heroCoreId = UUID.randomUUID().toString()

        val floor = SceneNode(
            id = stageId,
            name = "Studio Floor",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, 0f, 0f)),
            mesh = PrimitiveGenerator.createPlane(width = 16f, depth = 16f, subdivisionsX = 4, subdivisionsZ = 4),
            material = MaterialData(
                name = "MatteBackdrop",
                baseColor = floatArrayOf(0.16f, 0.18f, 0.22f, 1.0f),
                metallic = 0.0f,
                roughness = 0.85f
            )
        )

        val pedestal = SceneNode(
            id = pedestalId,
            name = "Turntable Base",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, 0.12f, 0f)),
            mesh = PrimitiveGenerator.createCylinder(radius = 1.6f, height = 0.24f, segments = 36, capped = true),
            material = MaterialData(
                name = "BrushedAlloy",
                baseColor = floatArrayOf(0.28f, 0.31f, 0.37f, 1.0f),
                metallic = 0.72f,
                roughness = 0.32f
            )
        )

        val heroTorus = SceneNode(
            id = heroTorusId,
            name = "Showcase Torus",
            type = NodeType.MESH,
            parentId = pedestalId,
            transform = Transform(
                position = Vec3(0f, 0.95f, 0f),
                rotationDeg = Vec3(24f, 0f, 0f)
            ),
            mesh = PrimitiveGenerator.createTorus(
                majorRadius = 0.72f,
                minorRadius = 0.22f,
                majorSegments = 36,
                minorSegments = 18
            ),
            material = MaterialData(
                name = "AnodizedCobalt",
                baseColor = floatArrayOf(0.22f, 0.56f, 0.96f, 1.0f),
                metallic = 0.65f,
                roughness = 0.24f
            )
        )

        val heroCore = SceneNode(
            id = heroCoreId,
            name = "Core Orb",
            type = NodeType.MESH,
            parentId = pedestalId,
            transform = Transform(position = Vec3(0f, 0.95f, 0f)),
            mesh = PrimitiveGenerator.createUVSphere(radius = 0.32f, segments = 28, rings = 18),
            material = MaterialData(
                name = "WarmAmberGlow",
                baseColor = floatArrayOf(0.98f, 0.68f, 0.22f, 1.0f),
                metallic = 0.2f,
                roughness = 0.22f,
                emissiveColor = floatArrayOf(0.95f, 0.55f, 0.15f),
                emissiveStrength = 0.45f
            )
        )

        val keyLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Key Light",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(4.5f, 6.0f, 4.5f),
                rotationDeg = Vec3(-45f, 45f, 0f)
            ),
            light = LightData(
                kind = LightKind.DIRECTIONAL,
                color = floatArrayOf(1.0f, 0.97f, 0.92f),
                intensity = 1.85f,
                castShadows = true
            )
        )

        val fillLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Cool Fill Light",
            type = NodeType.LIGHT,
            transform = Transform(position = Vec3(-4.0f, 3.0f, 3.0f)),
            light = LightData(
                kind = LightKind.POINT,
                color = floatArrayOf(0.55f, 0.76f, 1.0f),
                intensity = 1.15f,
                range = 16.0f,
                castShadows = false
            )
        )

        val rimLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Rim Spot",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(0.0f, 4.5f, -5.0f),
                rotationDeg = Vec3(-35f, 180f, 0f)
            ),
            light = LightData(
                kind = LightKind.SPOT,
                color = floatArrayOf(1.0f, 0.88f, 0.72f),
                intensity = 1.4f,
                range = 18.0f,
                spotInnerAngleDeg = 22f,
                spotOuterAngleDeg = 42f,
                castShadows = true
            )
        )

        val camera = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Studio Camera",
            type = NodeType.CAMERA,
            transform = Transform(
                position = Vec3(3.6f, 2.3f, 4.2f),
                rotationDeg = Vec3(-20f, 40f, 0f)
            )
        )

        val clipId = UUID.randomUUID().toString()
        val turntableClip = AnimationClip(
            id = clipId,
            name = "Turntable_360",
            durationSec = 4.0f,
            fps = 30,
            loop = true,
            tracks = listOf(
                AnimationTrack(
                    nodeId = pedestalId,
                    property = "rotation",
                    keyframes = listOf(
                        Keyframe(0.0f, Vec3(0f, 0f, 0f), EasingType.LINEAR),
                        Keyframe(2.0f, Vec3(0f, 180f, 0f), EasingType.LINEAR),
                        Keyframe(4.0f, Vec3(0f, 360f, 0f), EasingType.LINEAR)
                    )
                )
            )
        )

        return StudioScene(
            metadata = metadata,
            nodes = listOf(floor, pedestal, heroTorus, heroCore, keyLight, fillLight, rimLight, camera),
            clips = listOf(turntableClip),
            activeClipId = clipId,
            ambientColor = floatArrayOf(0.20f, 0.22f, 0.27f),
            backgroundColor = floatArrayOf(0.10f, 0.11f, 0.14f)
        )
    }

    private fun buildR6CharacterStageTemplate(metadata: ProjectMetadata): StudioScene {
        val stagePlatform = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Character Platform",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, -0.1f, 0f)),
            mesh = PrimitiveGenerator.createCylinder(radius = 3.2f, height = 0.2f, segments = 32, capped = true),
            material = MaterialData(
                name = "StageDeck",
                baseColor = floatArrayOf(0.22f, 0.25f, 0.30f, 1.0f),
                metallic = 0.25f,
                roughness = 0.65f
            )
        )

        val rigNodes = PrimitiveGenerator.createR6RigNodes(rigName = "Hero_R6")

        val keyLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Stage Key Light",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(4.0f, 7.0f, 5.0f),
                rotationDeg = Vec3(-50f, 35f, 0f)
            ),
            light = LightData(
                kind = LightKind.DIRECTIONAL,
                color = floatArrayOf(1.0f, 0.98f, 0.95f),
                intensity = 1.75f,
                castShadows = true
            )
        )

        val fillLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Stage Fill",
            type = NodeType.LIGHT,
            transform = Transform(position = Vec3(-4.5f, 3.5f, 3.0f)),
            light = LightData(
                kind = LightKind.POINT,
                color = floatArrayOf(0.65f, 0.80f, 1.0f),
                intensity = 1.0f,
                range = 18.0f,
                castShadows = false
            )
        )

        val camera = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Character Camera",
            type = NodeType.CAMERA,
            transform = Transform(
                position = Vec3(0.0f, 3.2f, 7.2f),
                rotationDeg = Vec3(-8f, 0f, 0f)
            )
        )

        val rightArmBone = rigNodes.firstOrNull {
            it.type == NodeType.BONE && it.name.contains("RightArm", ignoreCase = true)
        }
        val headBone = rigNodes.firstOrNull {
            it.type == NodeType.BONE && it.name.contains("Head", ignoreCase = true)
        }

        val tracks = ArrayList<AnimationTrack>()
        if (rightArmBone != null) {
            tracks.add(
                AnimationTrack(
                    nodeId = rightArmBone.id,
                    property = "rotation",
                    keyframes = listOf(
                        Keyframe(0.0f, Vec3(0f, 0f, 0f), EasingType.EASE_IN_OUT),
                        Keyframe(0.5f, Vec3(0f, 0f, 135f), EasingType.EASE_IN_OUT),
                        Keyframe(1.0f, Vec3(0f, 0f, 110f), EasingType.EASE_IN_OUT),
                        Keyframe(1.5f, Vec3(0f, 0f, 140f), EasingType.EASE_IN_OUT),
                        Keyframe(2.0f, Vec3(0f, 0f, 0f), EasingType.EASE_IN_OUT)
                    )
                )
            )
        }
        if (headBone != null) {
            tracks.add(
                AnimationTrack(
                    nodeId = headBone.id,
                    property = "rotation",
                    keyframes = listOf(
                        Keyframe(0.0f, Vec3(0f, 0f, 0f), EasingType.EASE_IN_OUT),
                        Keyframe(1.0f, Vec3(4f, 12f, 0f), EasingType.EASE_IN_OUT),
                        Keyframe(2.0f, Vec3(0f, 0f, 0f), EasingType.EASE_IN_OUT)
                    )
                )
            )
        }

        val clipId = UUID.randomUUID().toString()
        val waveClip = AnimationClip(
            id = clipId,
            name = "R6_Wave_Idle",
            durationSec = 2.0f,
            fps = 30,
            loop = true,
            tracks = tracks
        )

        return StudioScene(
            metadata = metadata,
            nodes = listOf(stagePlatform) + rigNodes + listOf(keyLight, fillLight, camera),
            clips = listOf(waveClip),
            activeClipId = clipId,
            ambientColor = floatArrayOf(0.22f, 0.24f, 0.28f),
            backgroundColor = floatArrayOf(0.12f, 0.14f, 0.18f)
        )
    }

    private fun buildLowPolyTerrainTemplate(metadata: ProjectMetadata): StudioScene {
        val terrain = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "LowPoly Terrain",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, 0f, 0f)),
            mesh = PrimitiveGenerator.createTerrainGrid(
                rows = 24,
                cols = 24,
                size = 14.0f,
                seed = 1337L,
                heightScale = 2.2f
            ),
            material = MaterialData(
                name = "AlpineMeadow",
                baseColor = floatArrayOf(0.32f, 0.58f, 0.34f, 1.0f),
                metallic = 0.0f,
                roughness = 0.88f
            )
        )

        val water = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Valley Water",
            type = NodeType.MESH,
            transform = Transform(position = Vec3(0f, 0.42f, 0f)),
            mesh = PrimitiveGenerator.createPlane(width = 14.0f, depth = 14.0f, subdivisionsX = 2, subdivisionsZ = 2),
            material = MaterialData(
                name = "ClearLake",
                baseColor = floatArrayOf(0.14f, 0.48f, 0.78f, 0.78f),
                metallic = 0.15f,
                roughness = 0.12f,
                opacity = 0.78f,
                doubleSided = true
            )
        )

        val boulderA = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Granite Boulder A",
            type = NodeType.MESH,
            transform = Transform(
                position = Vec3(-2.6f, 1.15f, 1.8f),
                rotationDeg = Vec3(12f, 28f, -8f),
                scale = Vec3(1.1f, 0.75f, 0.9f)
            ),
            mesh = PrimitiveGenerator.createIcoSphere(radius = 0.65f, subdivisions = 1),
            material = MaterialData(
                name = "GraniteRock",
                baseColor = floatArrayOf(0.46f, 0.48f, 0.51f, 1.0f),
                metallic = 0.0f,
                roughness = 0.92f
            )
        )

        val boulderB = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Granite Boulder B",
            type = NodeType.MESH,
            transform = Transform(
                position = Vec3(3.1f, 1.05f, -2.1f),
                rotationDeg = Vec3(-10f, 64f, 15f),
                scale = Vec3(0.85f, 0.65f, 1.15f)
            ),
            mesh = PrimitiveGenerator.createIcoSphere(radius = 0.55f, subdivisions = 1),
            material = MaterialData(
                name = "GraniteRock",
                baseColor = floatArrayOf(0.44f, 0.45f, 0.48f, 1.0f),
                metallic = 0.0f,
                roughness = 0.92f
            )
        )

        val sunLight = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Sun Light",
            type = NodeType.LIGHT,
            transform = Transform(
                position = Vec3(8.0f, 12.0f, 6.0f),
                rotationDeg = Vec3(-52f, 40f, 0f)
            ),
            light = LightData(
                kind = LightKind.DIRECTIONAL,
                color = floatArrayOf(1.0f, 0.95f, 0.85f),
                intensity = 2.0f,
                castShadows = true
            )
        )

        val camera = SceneNode(
            id = UUID.randomUUID().toString(),
            name = "Terrain Camera",
            type = NodeType.CAMERA,
            transform = Transform(
                position = Vec3(8.5f, 6.5f, 9.0f),
                rotationDeg = Vec3(-28f, 42f, 0f)
            )
        )

        return StudioScene(
            metadata = metadata,
            nodes = listOf(terrain, water, boulderA, boulderB, sunLight, camera),
            ambientColor = floatArrayOf(0.24f, 0.28f, 0.34f),
            backgroundColor = floatArrayOf(0.14f, 0.19f, 0.26f)
        )
    }

    // -------------------------------------------------------------------------
    // Complete JSON Serialization / Deserialization
    // -------------------------------------------------------------------------

    private fun serializeScene(scene: StudioScene): JSONObject = JSONObject().apply {
        put("format", "romodel_scene")
        put("schemaVersion", scene.metadata.schemaVersion)
        put("metadata", serializeMetadata(scene.metadata))
        put("activeClipId", scene.activeClipId ?: JSONObject.NULL)
        put("ambientColor", floatArrayToJson(scene.ambientColor))
        put("backgroundColor", floatArrayToJson(scene.backgroundColor))
        put("nodes", JSONArray().apply {
            for (node in scene.nodes) {
                put(serializeNode(node))
            }
        })
        put("postProcess", PostProcessJson.write(scene.postProcess))
        put("clips", JSONArray().apply {
            for (clip in scene.clips) {
                put(serializeClip(clip))
            }
        })
    }

    private fun deserializeScene(root: JSONObject, fallbackId: String): StudioScene {
        val metadata = root.optJSONObject("metadata")
            ?.let { deserializeMetadata(it, fallbackId) }
            ?: ProjectMetadata(id = fallbackId)

        val nodes = ArrayList<SceneNode>()
        val nodesArr = root.optJSONArray("nodes")
        if (nodesArr != null) {
            for (i in 0 until nodesArr.length()) {
                val obj = nodesArr.optJSONObject(i) ?: continue
                nodes.add(deserializeNode(obj))
            }
        }

        val clips = ArrayList<AnimationClip>()
        val clipsArr = root.optJSONArray("clips")
        if (clipsArr != null) {
            for (i in 0 until clipsArr.length()) {
                val obj = clipsArr.optJSONObject(i) ?: continue
                clips.add(deserializeClip(obj))
            }
        }

        val activeClipId = if (root.isNull("activeClipId")) null else root.optString("activeClipId", null)
        val ambientColor = jsonToFloatArray(root.optJSONArray("ambientColor"), floatArrayOf(0.18f, 0.20f, 0.24f))
        val backgroundColor = jsonToFloatArray(root.optJSONArray("backgroundColor"), floatArrayOf(0.11f, 0.12f, 0.15f))

        return StudioScene(
            metadata = metadata,
            nodes = nodes,
            clips = clips,
            activeClipId = activeClipId,
            ambientColor = ambientColor,
            backgroundColor = backgroundColor,
            postProcess = PostProcessJson.read(root.optJSONObject("postProcess"))
        )
    }

    private fun serializeMetadata(meta: ProjectMetadata): JSONObject = JSONObject().apply {
        put("id", meta.id)
        put("name", meta.name)
        put("author", meta.author)
        put("createdAtEpochMs", meta.createdAtEpochMs)
        put("modifiedAtEpochMs", meta.modifiedAtEpochMs)
        put("schemaVersion", meta.schemaVersion)
        put("unitSystem", meta.unitSystem.name)
        put("objectCount", meta.objectCount)
    }

    private fun deserializeMetadata(obj: JSONObject, fallbackId: String): ProjectMetadata {
        val now = System.currentTimeMillis()
        return ProjectMetadata(
            id = obj.optString("id", fallbackId).ifBlank { fallbackId },
            name = obj.optString("name", "Untitled Scene"),
            author = obj.optString("author", ""),
            createdAtEpochMs = obj.optLong("createdAtEpochMs", now),
            modifiedAtEpochMs = obj.optLong("modifiedAtEpochMs", now),
            schemaVersion = obj.optInt("schemaVersion", CURRENT_SCHEMA_VERSION),
            unitSystem = parseEnum(obj.optString("unitSystem", null), UnitSystem.METERS),
            objectCount = obj.optInt("objectCount", 0)
        )
    }

    private fun serializeNode(node: SceneNode): JSONObject = JSONObject().apply {
        put("id", node.id)
        put("name", node.name)
        put("type", node.type.name)
        put("parentId", node.parentId ?: JSONObject.NULL)
        put("transform", serializeTransform(node.transform))
        put("visible", node.visible)
        put("locked", node.locked)
        put("material", serializeMaterial(node.material))
        if (node.mesh != null) {
            put("mesh", serializeMesh(node.mesh))
        }
        if (node.light != null) {
            put("light", serializeLight(node.light))
        }
        if (node.bone != null) {
            put("bone", serializeBone(node.bone))
        }
        if (node.metadata.isNotEmpty()) {
            put("metadata", JSONObject().apply {
                for ((k, v) in node.metadata) {
                    put(k, v)
                }
            })
        }
    }

    private fun deserializeNode(obj: JSONObject): SceneNode {
        val parentId = if (obj.isNull("parentId")) null else obj.optString("parentId", null)
        val metaMap = LinkedHashMap<String, String>()
        val metaObj = obj.optJSONObject("metadata")
        if (metaObj != null) {
            val keys = metaObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                metaMap[key] = metaObj.optString(key, "")
            }
        }
        return SceneNode(
            id = obj.optString("id", UUID.randomUUID().toString()),
            name = obj.optString("name", "Node"),
            type = parseEnum(obj.optString("type", null), NodeType.MESH),
            parentId = parentId,
            transform = obj.optJSONObject("transform")?.let { deserializeTransform(it) } ?: Transform(),
            visible = obj.optBoolean("visible", true),
            locked = obj.optBoolean("locked", false),
            mesh = obj.optJSONObject("mesh")?.let { deserializeMesh(it) },
            material = obj.optJSONObject("material")?.let { deserializeMaterial(it) } ?: MaterialData(),
            light = obj.optJSONObject("light")?.let { deserializeLight(it) },
            bone = obj.optJSONObject("bone")?.let { deserializeBone(it) },
            metadata = metaMap
        )
    }

    private fun serializeTransform(t: Transform): JSONObject = JSONObject().apply {
        put("position", vec3ToJson(t.position))
        put("rotationDeg", vec3ToJson(t.rotationDeg))
        put("scale", vec3ToJson(t.scale))
    }

    private fun deserializeTransform(obj: JSONObject): Transform = Transform(
        position = jsonToVec3(obj.optJSONArray("position"), Vec3.ZERO),
        rotationDeg = jsonToVec3(obj.optJSONArray("rotationDeg"), Vec3.ZERO),
        scale = jsonToVec3(obj.optJSONArray("scale"), Vec3.ONE)
    )

    private fun serializeMaterial(m: MaterialData): JSONObject = JSONObject().apply {
        put("name", m.name)
        put("baseColor", floatArrayToJson(m.baseColor))
        put("metallic", m.metallic.toDouble())
        put("roughness", m.roughness.toDouble())
        put("emissiveColor", floatArrayToJson(m.emissiveColor))
        put("emissiveStrength", m.emissiveStrength.toDouble())
        put("opacity", m.opacity.toDouble())
        put("doubleSided", m.doubleSided)
        put("alphaMode", m.alphaMode.name)
        put("alphaCutoff", m.alphaCutoff.toDouble())
        put("unshaded", m.unshaded)
        put("normalScale", m.normalScale.toDouble())
        put("aoStrength", m.aoStrength.toDouble())
        put("uvScaleX", m.uvScaleX.toDouble())
        put("uvScaleY", m.uvScaleY.toDouble())
        put("uvOffsetX", m.uvOffsetX.toDouble())
        put("uvOffsetY", m.uvOffsetY.toDouble())
        put("castShadows", m.castShadows)
        put("receiveShadows", m.receiveShadows)
        put("albedoTextureUri", m.albedoTextureUri ?: JSONObject.NULL)
        put("normalTextureUri", m.normalTextureUri ?: JSONObject.NULL)
        put("roughnessTextureUri", m.roughnessTextureUri ?: JSONObject.NULL)
        put("metallicTextureUri", m.metallicTextureUri ?: JSONObject.NULL)
        put("aoTextureUri", m.aoTextureUri ?: JSONObject.NULL)
        put("emissiveTextureUri", m.emissiveTextureUri ?: JSONObject.NULL)
    }

    private fun deserializeMaterial(obj: JSONObject): MaterialData = MaterialData(
        name = obj.optString("name", "DefaultMaterial"),
        baseColor = jsonToFloatArray(obj.optJSONArray("baseColor"), floatArrayOf(0.78f, 0.80f, 0.84f, 1.0f)),
        metallic = obj.optDouble("metallic", 0.0).toFloat(),
        roughness = obj.optDouble("roughness", 0.55).toFloat(),
        emissiveColor = jsonToFloatArray(obj.optJSONArray("emissiveColor"), floatArrayOf(0f, 0f, 0f)),
        emissiveStrength = obj.optDouble("emissiveStrength", 0.0).toFloat(),
        opacity = obj.optDouble("opacity", 1.0).toFloat(),
        doubleSided = obj.optBoolean("doubleSided", false),
        alphaMode = parseEnum(obj.optString("alphaMode", null), MaterialAlphaMode.OPAQUE),
        alphaCutoff = obj.optDouble("alphaCutoff", 0.5).toFloat(),
        unshaded = obj.optBoolean("unshaded", false),
        normalScale = obj.optDouble("normalScale", 1.0).toFloat(),
        aoStrength = obj.optDouble("aoStrength", 1.0).toFloat(),
        uvScaleX = obj.optDouble("uvScaleX", 1.0).toFloat(),
        uvScaleY = obj.optDouble("uvScaleY", 1.0).toFloat(),
        uvOffsetX = obj.optDouble("uvOffsetX", 0.0).toFloat(),
        uvOffsetY = obj.optDouble("uvOffsetY", 0.0).toFloat(),
        castShadows = obj.optBoolean("castShadows", true),
        receiveShadows = obj.optBoolean("receiveShadows", true),
        albedoTextureUri = if (obj.isNull("albedoTextureUri")) null else obj.optString("albedoTextureUri", null),
        normalTextureUri = if (obj.isNull("normalTextureUri")) null else obj.optString("normalTextureUri", null),
        roughnessTextureUri = if (obj.isNull("roughnessTextureUri")) null else obj.optString("roughnessTextureUri", null),
        metallicTextureUri = if (obj.isNull("metallicTextureUri")) null else obj.optString("metallicTextureUri", null),
        aoTextureUri = if (obj.isNull("aoTextureUri")) null else obj.optString("aoTextureUri", null),
        emissiveTextureUri = if (obj.isNull("emissiveTextureUri")) null else obj.optString("emissiveTextureUri", null)
    )

    private fun serializeMesh(mesh: MeshData): JSONObject = JSONObject().apply {
        put("vertices", floatArrayToJson(mesh.vertices))
        put("normals", floatArrayToJson(mesh.normals))
        put("uvs", floatArrayToJson(mesh.uvs))
        put("indices", intArrayToJson(mesh.indices))
        if (mesh.vertexColors != null) {
            put("vertexColors", floatArrayToJson(mesh.vertexColors))
        }
        if (mesh.weights.isNotEmpty()) {
            put("weights", JSONObject().apply {
                for ((vertIdx, list) in mesh.weights) {
                    val arr = JSONArray()
                    for (vw in list) {
                        arr.put(JSONObject().apply {
                            put("boneId", vw.boneId)
                            put("weight", vw.weight.toDouble())
                        })
                    }
                    put(vertIdx.toString(), arr)
                }
            })
        }
    }

    private fun deserializeMesh(obj: JSONObject): MeshData {
        val vertices = jsonToFloatArray(obj.optJSONArray("vertices"), FloatArray(0))
        val normals = jsonToFloatArray(obj.optJSONArray("normals"), FloatArray(vertices.size))
        val expectedUvSize = (vertices.size / 3) * 2
        val uvs = jsonToFloatArray(obj.optJSONArray("uvs")?.takeIf { it.length() > 0 }, FloatArray(expectedUvSize))
        val indices = jsonToIntArray(obj.optJSONArray("indices"))
        val vertexColors = obj.optJSONArray("vertexColors")?.let { jsonToFloatArray(it, FloatArray(0)) }

        val weightsMap = LinkedHashMap<Int, List<VertexWeight>>()
        val weightsObj = obj.optJSONObject("weights")
        if (weightsObj != null) {
            val keys = weightsObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val vertIdx = key.toIntOrNull() ?: continue
                val arr = weightsObj.optJSONArray(key) ?: continue
                val list = ArrayList<VertexWeight>(arr.length())
                for (i in 0 until arr.length()) {
                    val entry = arr.optJSONObject(i) ?: continue
                    val boneId = entry.optString("boneId", "")
                    val weight = entry.optDouble("weight", 0.0).toFloat()
                    if (boneId.isNotEmpty()) {
                        list.add(VertexWeight(boneId, weight))
                    }
                }
                if (list.isNotEmpty()) {
                    weightsMap[vertIdx] = list
                }
            }
        }

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            vertexColors = vertexColors,
            weights = weightsMap
        )
    }

    private fun serializeLight(light: LightData): JSONObject = JSONObject().apply {
        put("kind", light.kind.name)
        put("color", floatArrayToJson(light.color))
        put("intensity", light.intensity.toDouble())
        put("range", light.range.toDouble())
        put("spotInnerAngleDeg", light.spotInnerAngleDeg.toDouble())
        put("spotOuterAngleDeg", light.spotOuterAngleDeg.toDouble())
        put("castShadows", light.castShadows)
        put("shadowBias", light.shadowBias.toDouble())
        put("shadowNormalBias", light.shadowNormalBias.toDouble())
        put("shadowFar", light.shadowFar.toDouble())
    }

    private fun deserializeLight(obj: JSONObject): LightData = LightData(
        kind = parseEnum(obj.optString("kind", null), LightKind.DIRECTIONAL),
        color = jsonToFloatArray(obj.optJSONArray("color"), floatArrayOf(1.0f, 0.98f, 0.94f)),
        intensity = obj.optDouble("intensity", 1.5).toFloat(),
        range = obj.optDouble("range", 20.0).toFloat(),
        spotInnerAngleDeg = obj.optDouble("spotInnerAngleDeg", 25.0).toFloat(),
        spotOuterAngleDeg = obj.optDouble("spotOuterAngleDeg", 45.0).toFloat(),
        castShadows = obj.optBoolean("castShadows", true),
        shadowBias = obj.optDouble("shadowBias", 0.0008).toFloat(),
        shadowNormalBias = obj.optDouble("shadowNormalBias", 0.55).toFloat(),
        shadowFar = obj.optDouble("shadowFar", 26.0).toFloat()
    )

    private fun serializeBone(bone: BoneData): JSONObject = JSONObject().apply {
        put("length", bone.length.toDouble())
        put("headOffset", vec3ToJson(bone.headOffset))
        put("tailOffset", vec3ToJson(bone.tailOffset))
        put("rollDeg", bone.rollDeg.toDouble())
        put("restPosition", vec3ToJson(bone.restPosition))
        put("restRotationDeg", vec3ToJson(bone.restRotationDeg))
        put("rigTag", bone.rigTag ?: JSONObject.NULL)
    }

    private fun deserializeBone(obj: JSONObject): BoneData = BoneData(
        length = obj.optDouble("length", 0.5).toFloat(),
        headOffset = jsonToVec3(obj.optJSONArray("headOffset"), Vec3.ZERO),
        tailOffset = jsonToVec3(obj.optJSONArray("tailOffset"), Vec3(0f, 0.5f, 0f)),
        rollDeg = obj.optDouble("rollDeg", 0.0).toFloat(),
        restPosition = jsonToVec3(obj.optJSONArray("restPosition"), Vec3.ZERO),
        restRotationDeg = jsonToVec3(obj.optJSONArray("restRotationDeg"), Vec3.ZERO),
        rigTag = if (obj.isNull("rigTag")) null else obj.optString("rigTag", null)
    )

    private fun serializeClip(clip: AnimationClip): JSONObject = JSONObject().apply {
        put("id", clip.id)
        put("name", clip.name)
        put("durationSec", clip.durationSec.toDouble())
        put("fps", clip.fps)
        put("loop", clip.loop)
        put("tracks", JSONArray().apply {
            for (track in clip.tracks) {
                put(JSONObject().apply {
                    put("nodeId", track.nodeId)
                    put("property", track.property)
                    put("keyframes", JSONArray().apply {
                        for (kf in track.keyframes) {
                            put(JSONObject().apply {
                                put("timeSec", kf.timeSec.toDouble())
                                put("value", vec3ToJson(kf.value))
                                put("easing", kf.easing.name)
                            })
                        }
                    })
                })
            }
        })
    }

    private fun deserializeClip(obj: JSONObject): AnimationClip {
        val tracks = ArrayList<AnimationTrack>()
        val tracksArr = obj.optJSONArray("tracks")
        if (tracksArr != null) {
            for (i in 0 until tracksArr.length()) {
                val trackObj = tracksArr.optJSONObject(i) ?: continue
                val keyframes = ArrayList<Keyframe>()
                val kfArr = trackObj.optJSONArray("keyframes")
                if (kfArr != null) {
                    for (j in 0 until kfArr.length()) {
                        val kfObj = kfArr.optJSONObject(j) ?: continue
                        keyframes.add(
                            Keyframe(
                                timeSec = kfObj.optDouble("timeSec", 0.0).toFloat(),
                                value = jsonToVec3(kfObj.optJSONArray("value"), Vec3.ZERO),
                                easing = parseEnum(kfObj.optString("easing", null), EasingType.LINEAR)
                            )
                        )
                    }
                }
                tracks.add(
                    AnimationTrack(
                        nodeId = trackObj.optString("nodeId", ""),
                        property = trackObj.optString("property", "position"),
                        keyframes = keyframes
                    )
                )
            }
        }
        return AnimationClip(
            id = obj.optString("id", UUID.randomUUID().toString()),
            name = obj.optString("name", "Clip_01"),
            durationSec = obj.optDouble("durationSec", 2.0).toFloat(),
            fps = obj.optInt("fps", 30),
            loop = obj.optBoolean("loop", true),
            tracks = tracks
        )
    }

    // -------------------------------------------------------------------------
    // JSON & File Utilities
    // -------------------------------------------------------------------------

    private fun vec3ToJson(v: Vec3): JSONArray = JSONArray().apply {
        put(v.x.toDouble())
        put(v.y.toDouble())
        put(v.z.toDouble())
    }

    private fun jsonToVec3(arr: JSONArray?, fallback: Vec3): Vec3 {
        if (arr == null || arr.length() < 3) return fallback
        return Vec3(
            x = arr.optDouble(0, fallback.x.toDouble()).toFloat(),
            y = arr.optDouble(1, fallback.y.toDouble()).toFloat(),
            z = arr.optDouble(2, fallback.z.toDouble()).toFloat()
        )
    }

    private fun floatArrayToJson(values: FloatArray): JSONArray = JSONArray().apply {
        for (v in values) {
            put(if (v.isFinite()) v.toDouble() else 0.0)
        }
    }

    private fun jsonToFloatArray(arr: JSONArray?, fallback: FloatArray): FloatArray {
        if (arr == null) return fallback.copyOf()
        val out = FloatArray(arr.length())
        for (i in 0 until arr.length()) {
            out[i] = arr.optDouble(i, 0.0).toFloat()
        }
        return out
    }

    private fun intArrayToJson(values: IntArray): JSONArray = JSONArray().apply {
        for (v in values) {
            put(v)
        }
    }

    private fun jsonToIntArray(arr: JSONArray?): IntArray {
        if (arr == null) return IntArray(0)
        val out = IntArray(arr.length())
        for (i in 0 until arr.length()) {
            out[i] = arr.optInt(i, 0)
        }
        return out
    }

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return cleaned.ifBlank { UUID.randomUUID().toString() }
    }

    private fun writeTextAtomically(target: File, content: String) {
        val id = target.nameWithoutExtension.let {
            if (target.parentFile?.name == AUTOSAVE_DIR_NAME) it.removeSuffix("_autosave") else it
        }
        SafeFiles.write(target, content.toByteArray(Charsets.UTF_8)) { readRoot(it, id) != null }
    }

    /** Validate the same structure before opening, backing up or restoring a scene. */
    internal fun checkedRoot(text: String, expectedId: String? = null): JSONObject {
        val root = JSONObject(text)
        val meta = root.getJSONObject("metadata")
        val id = meta.get("id") as? String ?: error("معرف مشروع غير صالح")
        require(root.optInt("schemaVersion", 1) <= CURRENT_SCHEMA_VERSION)
        for (name in listOf("ambientColor", "backgroundColor")) {
            if (root.has(name)) require(root.getJSONArray(name).length() >= 3)
        }
        require(id.isNotBlank() && (expectedId == null || id == expectedId))
        val nodes = root.getJSONArray("nodes")
        val parents = HashMap<String, String?>()
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            val key = node.get("id") as? String ?: error("معرف عنصر غير صالح")
            node.optJSONObject("material")?.let { material ->
                if (material.has("baseColor")) require(material.getJSONArray("baseColor").length() >= 4)
                if (material.has("emissiveColor")) require(material.getJSONArray("emissiveColor").length() >= 3)
            }
            require(key.isNotBlank() && !parents.containsKey(key))
            parents[key] = if (node.isNull("parentId")) null else node.getString("parentId")
            if (node.has("mesh")) {
                val mesh = node.getJSONObject("mesh")
                val vertices = mesh.getJSONArray("vertices")
                val count = vertices.length() / 3
                require(vertices.length() % 3 == 0)
                fun checkArray(values: JSONArray) {
                    for (k in 0 until values.length()) require(values.getDouble(k).toFloat().isFinite())
                }
                checkArray(vertices)
                for (name in listOf("normals", "uvs", "vertexColors")) {
                    if (mesh.isNull(name)) continue
                    val array = mesh.getJSONArray(name)
                    val length = array.length()
                    require(when (name) {
                        "normals" -> length == count * 3
                        "uvs" -> length == count * 2 || length == 0
                        else -> length == count * 3 || length == count * 4
                    })
                    checkArray(array)
                }
                val indices = mesh.getJSONArray("indices")
                require(indices.length() % 3 == 0)
                for (k in 0 until indices.length()) {
                    val index = indices.getDouble(k)
                    require(index.toInt() in 0 until count && index == index.toInt().toDouble())
                }
            }
        }
        val done = HashSet<String>()
        for (key in parents.keys) {
            if (key in done) continue
            val path = HashSet<String>()
            var current: String? = key
            while (current != null && current !in done) {
                require(path.add(current))
                current = parents[current]
            }
            done.addAll(path)
        }
        if (root.has("clips")) {
            val clips = root.getJSONArray("clips")
            for (i in 0 until clips.length()) clips.getJSONObject(i)
        }
        return root
    }

    private fun readRoot(file: File, expectedId: String? = null): JSONObject? = try {
        if (file.isFile) checkedRoot(file.readText(), expectedId) else null
    } catch (_: Exception) {
        null
    }

    private fun parseFile(file: File, fallbackId: String): StudioScene? = try {
        readRoot(file, fallbackId)?.let { deserializeScene(it, fallbackId) }
    } catch (_: Exception) {
        null
    }

    internal fun isReadableProject(file: File): Boolean = readRoot(file) != null

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(raw)
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }
}
