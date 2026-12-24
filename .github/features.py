# -*- coding: utf-8 -*-
# Must run before arabic.py
root = "app/src/main/java/com/logosforgestudios/romodel/"

def edit(name, old, new):
    with open(root + name, encoding="utf-8") as f:
        text = f.read()
    assert text.count(old) == 1, name + ": not found: " + old
    with open(root + name, "w", encoding="utf-8") as f:
        f.write(text.replace(old, new))

def add_imports(name, *imports):
    with open(root + name, encoding="utf-8") as f:
        text = f.read()
    new = [i for i in imports if "import " + i + "\n" not in text]
    block = "".join("import " + i + "\n" for i in new)
    text = text.replace("\nimport ", "\n" + block + "import ", 1)
    with open(root + name, "w", encoding="utf-8") as f:
        f.write(text)

VM = "ui/studio/StudioViewModel.kt"
SCREEN = "ui/studio/StudioScreen.kt"

# 1) Exports and images are copied to Download/RoModel
edit(VM, 'setStatus("Exported $normalized to exports/${outFile.name}")',
'''val place = publishToDownloads(outFile, "application/octet-stream")
            val mtl = File(outFile.parentFile, "${outFile.nameWithoutExtension}.mtl")
            if (normalized == "OBJ" && mtl.exists()) publishToDownloads(mtl, "application/octet-stream")
            setStatus("تم التصدير إلى $place")''')
edit(VM, 'setStatus("Saved render PNG to exports/${outFile.name}")',
'''val place = publishToDownloads(outFile, "image/png")
            setStatus("تم حفظ الصورة في $place")''')

# 2) Import OBJ / STL
edit(VM, "    fun exportScene(format: String): File? {", '''    private fun publishToDownloads(file: File, mime: String): String {
        val app = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/RoModel")
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("تعذر إنشاء الملف")
            val out = app.contentResolver.openOutputStream(uri) ?: error("تعذر كتابة الملف")
            out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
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
        element?.getElementsByTagName(tag)?.item(0)?.textContent?.trim()?.toFloatOrNull() ?: fallback

    private fun parseRbxmx(stream: java.io.InputStream): List<ImportedPart> {
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stream)
        val items = doc.getElementsByTagName("Item")
        val parts = ArrayList<ImportedPart>()
        for (i in 0 until items.length) {
            val item = items.item(i) as org.w3c.dom.Element
            if (item.getAttribute("class") != "Part") continue
            val props = childElements(item).firstOrNull { it.tagName == "Properties" } ?: continue
            val byName = childElements(props).associateBy { it.getAttribute("name") }
            val transparency = byName["Transparency"]?.textContent?.trim()?.toFloatOrNull() ?: 0f
            if (transparency >= 1f) continue
            val size = byName["size"] ?: byName["Size"]
            val cf = byName["CFrame"]
            val argb = byName["Color3uint8"]?.textContent?.trim()?.toLongOrNull() ?: 0xFFA3A2A5L
            val pitch = kotlin.math.atan2(readNumber(cf, "R21", 0f), readNumber(cf, "R22", 1f))
            val yaw = kotlin.math.asin((-readNumber(cf, "R20", 0f)).coerceIn(-1f, 1f))
            val roll = kotlin.math.atan2(readNumber(cf, "R10", 0f), readNumber(cf, "R00", 1f))
            val toDeg = (180.0 / Math.PI).toFloat()
            parts.add(
                ImportedPart(
                    name = byName["Name"]?.textContent ?: "Part",
                    mesh = PrimitiveGenerator.createBox(
                        readNumber(size, "X", 1f),
                        readNumber(size, "Y", 1f),
                        readNumber(size, "Z", 1f)
                    ),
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
                        rotationDeg = Vec3(pitch * toDeg, yaw * toDeg, roll * toDeg)
                    )
                )
            )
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
        val input = resolver.openInputStream(model.second) ?: error("تعذر فتح الملف")

        var color = floatArrayOf(0.78f, 0.80f, 0.84f, 1.0f)
        val mtl = files.firstOrNull { it.first.endsWith(".mtl", ignoreCase = true) }
        if (mtl != null) {
            val text = resolver.openInputStream(mtl.second)?.bufferedReader()?.use { it.readText() } ?: ""
            val kd = text.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.startsWith("Kd ") }
                ?.split(' ')
                ?.mapNotNull { it.toFloatOrNull() }
            if (kd != null && kd.size >= 3) color = floatArrayOf(kd[0], kd[1], kd[2], 1.0f)
        }

        val parts = input.use { stream ->
            when {
                fileName.endsWith(".rbxmx", ignoreCase = true) -> parseRbxmx(stream)
                fileName.endsWith(".obj", ignoreCase = true) ->
                    listOf(ImportedPart(baseName, ModelExchange.importObj(stream, fileName), color))
                else -> listOf(ImportedPart(baseName, ModelExchange.importStl(stream.readBytes())))
            }
        }
        if (parts.isEmpty() || parts.all { it.mesh.vertexCount == 0 }) error("الملف لا يحتوي على مجسم")
        return parts
    }

    fun importModel(uris: List<Uri>) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { readImport(uris) } }
            result.onSuccess { parts ->
                var scene = _uiState.value.scene
                val added = parts.map { part ->
                    val base = createMeshNode(scene, part.name, part.mesh)
                    val node = base.copy(
                        material = MaterialData(
                            name = "${base.name}_Mat",
                            baseColor = part.color,
                            opacity = part.opacity
                        ),
                        transform = part.transform ?: base.transform
                    )
                    scene = scene.copy(nodes = scene.nodes + node)
                    node
                }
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

    fun exportScene(format: String): File? {''')
add_imports(VM, "android.content.ContentValues", "android.net.Uri", "android.os.Build",
            "android.os.Environment", "android.provider.MediaStore", "android.provider.OpenableColumns")

# Import button in the top bar
edit(SCREEN, "onOpenAddDialog = { showAddDialog = true },",
     "onOpenAddDialog = { showAddDialog = true },\n                onImport = { importLauncher.launch(arrayOf(\"*/*\")) },")
edit(SCREEN, "    onOpenAddDialog: () -> Unit,\n",
     "    onOpenAddDialog: () -> Unit,\n    onImport: () -> Unit,\n")
edit(SCREEN, '''                StudioTooltipIconButton(
                    icon = Icons.Rounded.FileDownload,''', '''                StudioTooltipIconButton(
                    icon = Icons.Rounded.FileUpload,
                    label = "استيراد OBJ / STL / RBXMX",
                    iconSizeDp = 19,
                    onClick = onImport,
                    onShowTooltip = onShowTooltip
                )
                StudioTooltipIconButton(
                    icon = Icons.Rounded.FileDownload,''')

# 3) Autosave really saves (and the import file picker)
edit(SCREEN, "    LaunchedEffect(settings) {\n        viewModel.applySettings(settings)\n    }\n",
'''    LaunchedEffect(settings) {
        viewModel.applySettings(settings)
    }

    LaunchedEffect(settings.autosaveIntervalSec) {
        while (settings.autosaveIntervalSec > 0) {
            delay(settings.autosaveIntervalSec * 1000L)
            viewModel.saveProject(silent = true)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.importModel(uris)
    }
''')
add_imports(SCREEN, "androidx.activity.compose.rememberLauncherForActivityResult",
            "androidx.activity.result.contract.ActivityResultContracts",
            "androidx.compose.material.icons.rounded.FileUpload")

# 4) The phone's Back button saves and returns to the projects
edit("MainActivity.kt", "    BackHandler(enabled = showSettings) {\n        showSettings = false\n    }\n",
'''    BackHandler(enabled = showSettings) {
        showSettings = false
    }

    BackHandler(enabled = !showSettings && activeProjectId != null) {
        studioViewModel.saveProject()
        activeProjectId = null
    }
''')
# 5) Autosave is silent
edit(VM, "    fun saveProject() {", "    fun saveProject(silent: Boolean = false) {")
edit(VM, "statusMessage = if (result.isSuccess) {",
     "statusMessage = if (silent && result.isSuccess) {\n                        state.statusMessage\n                    } else if (result.isSuccess) {")

# 6) Export runs in the background
with open(root + VM, encoding="utf-8") as f:
    text = f.read()
start = text.index("    fun exportScene(format: String): File? {")
end = text.index("    fun renderViewportPng()", start)
new_export = """    fun exportScene(format: String) {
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
                    "GLB" -> ModelExchange.exportGlb(scene, outFile)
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

"""
with open(root + VM, "w", encoding="utf-8") as f:
    f.write(text[:start] + new_export + text[end:])


# ---------------------------------------------------------------------------
# 7) RBXMX export keeps ball / cylinder / wedge shapes (and import reads them)
# ---------------------------------------------------------------------------
EX = "engine/io/ModelExchange.kt"

edit(EX, "    fun exportRbxmx(scene: StudioScene, outFile: File): File {",
'''    private fun detectRobloxShape(mesh: MeshData): String {
        val box = mesh.computeAABB()
        val c = box.center
        val hx = (box.size.x * 0.5f).coerceAtLeast(1e-4f)
        val hy = (box.size.y * 0.5f).coerceAtLeast(1e-4f)
        val hz = (box.size.z * 0.5f).coerceAtLeast(1e-4f)
        val v = mesh.vertices
        val points = Array(mesh.vertexCount) { i ->
            floatArrayOf((v[i * 3] - c.x) / hx, (v[i * 3 + 1] - c.y) / hy, (v[i * 3 + 2] - c.z) / hz)
        }
        val unique = points.map { p ->
            Triple((p[0] * 100f).roundToInt(), (p[1] * 100f).roundToInt(), (p[2] * 100f).roundToInt())
        }.toSet()

        if (unique.size == 6) {
            val wedge = setOf(
                Triple(-100, -100, 100), Triple(100, -100, 100), Triple(-100, -100, -100),
                Triple(100, -100, -100), Triple(-100, 100, -100), Triple(100, 100, -100)
            )
            if (unique == wedge) return "wedge"
        }
        if (unique.size == 5) {
            val corner = setOf(
                Triple(-100, -100, -100), Triple(100, -100, -100), Triple(100, -100, 100),
                Triple(-100, -100, 100), Triple(100, 100, -100)
            )
            if (unique == corner) return "corner"
        }
        if (unique.size < 20) return "block"

        val onSphere = points.all { p -> abs(sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]) - 1f) < 0.03f }
        if (onSphere) {
            val idx = mesh.indices
            val round = (0 until mesh.triangleCount).all { t ->
                val a = points[idx[t * 3]]
                val b = points[idx[t * 3 + 1]]
                val d = points[idx[t * 3 + 2]]
                val x = (a[0] + b[0] + d[0]) / 3f
                val y = (a[1] + b[1] + d[1]) / 3f
                val z = (a[2] + b[2] + d[2]) / 3f
                sqrt(x * x + y * y + z * z) > 0.88f
            }
            if (round) return "ball"
        }

        var top = 0
        var bottom = 0
        for (p in points) {
            if (abs(abs(p[1]) - 1f) > 0.02f) return "block"
            val r = sqrt(p[0] * p[0] + p[2] * p[2])
            if (abs(r - 1f) < 0.03f) {
                if (p[1] > 0f) top++ else bottom++
            } else if (r > 0.03f) {
                return "block"
            }
        }
        return if (top >= 12 && bottom >= 12) "cylinder" else "block"
    }

    fun exportRbxmx(scene: StudioScene, outFile: File): File {''')

edit(EX, '''                    sb.append("    <Item class=\\"Part\\" referent=\\"").append(nextRef()).append("\\">\\n")
                    sb.append("      <Properties>\\n")
                    sb.append("        <string name=\\"Name\\">").append(xmlEscape(node.name)).append("</string>\\n")''',
'''                    val shape = detectRobloxShape(mesh)
                    val round = max(sizeX, max(sizeY, sizeZ)) - min(sizeX, min(sizeY, sizeZ)) <= 0.02f * max(sizeX, max(sizeY, sizeZ))
                    var outX = sizeX
                    var outY = sizeY
                    var outRot = rotOnly
                    if (shape == "cylinder") {
                        // Roblox cylinders lie along X, ours stand along Y
                        outX = sizeY
                        outY = sizeX
                        outRot = floatArrayOf(
                            rotOnly[1], -rotOnly[0], rotOnly[2],
                            rotOnly[4], -rotOnly[3], rotOnly[5],
                            rotOnly[7], -rotOnly[6], rotOnly[8]
                        )
                    } else if (shape == "wedge") {
                        // Roblox wedges slope toward -Z, ours toward +Z
                        outRot = floatArrayOf(
                            -rotOnly[0], rotOnly[1], -rotOnly[2],
                            -rotOnly[3], rotOnly[4], -rotOnly[5],
                            -rotOnly[6], rotOnly[7], -rotOnly[8]
                        )
                    }
                    val itemClass = when (shape) {
                        "wedge" -> "WedgePart"
                        "corner" -> "CornerWedgePart"
                        else -> "Part"
                    }

                    sb.append("    <Item class=\\"").append(itemClass).append("\\" referent=\\"").append(nextRef()).append("\\">\\n")
                    sb.append("      <Properties>\\n")
                    if (shape == "cylinder") sb.append("        <token name=\\"shape\\">2</token>\\n")
                    if (shape == "ball" && round) sb.append("        <token name=\\"shape\\">0</token>\\n")
                    sb.append("        <string name=\\"Name\\">").append(xmlEscape(node.name)).append("</string>\\n")''')

edit(EX, '''                    sb.append("          <X>").append(fmt(sizeX)).append("</X>\\n")
                    sb.append("          <Y>").append(fmt(sizeY)).append("</Y>\\n")
                    sb.append("          <Z>").append(fmt(sizeZ)).append("</Z>\\n")
                    sb.append("        </Vector3>\\n")
                    appendRbxCFrame(sb, "        ", "CFrame", worldCenter, rotOnly)
                    sb.append("      </Properties>\\n")
                    sb.append("    </Item>\\n")''',
'''                    sb.append("          <X>").append(fmt(outX)).append("</X>\\n")
                    sb.append("          <Y>").append(fmt(outY)).append("</Y>\\n")
                    sb.append("          <Z>").append(fmt(sizeZ)).append("</Z>\\n")
                    sb.append("        </Vector3>\\n")
                    appendRbxCFrame(sb, "        ", "CFrame", worldCenter, outRot)
                    sb.append("      </Properties>\\n")
                    if (shape == "ball" && !round) {
                        // A stretched ball needs a sphere mesh, Roblox balls stay round
                        sb.append("      <Item class=\\"SpecialMesh\\" referent=\\"").append(nextRef()).append("\\">\\n")
                        sb.append("        <Properties>\\n")
                        sb.append("          <token name=\\"MeshType\\">3</token>\\n")
                        sb.append("        </Properties>\\n")
                        sb.append("      </Item>\\n")
                    }
                    sb.append("    </Item>\\n")''')

edit(VM, '''            if (item.getAttribute("class") != "Part") continue''',
'''            val itemClass = item.getAttribute("class")
            if (itemClass != "Part" && itemClass != "WedgePart" && itemClass != "CornerWedgePart") continue''')

edit(VM, '''            val pitch = kotlin.math.atan2(readNumber(cf, "R21", 0f), readNumber(cf, "R22", 1f))
            val yaw = kotlin.math.asin((-readNumber(cf, "R20", 0f)).coerceIn(-1f, 1f))
            val roll = kotlin.math.atan2(readNumber(cf, "R10", 0f), readNumber(cf, "R00", 1f))''',
'''            val sphereMesh = childElements(item).any { child ->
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
            val roll = kotlin.math.atan2(r[3], r[0])''')

edit(VM, '''                    mesh = PrimitiveGenerator.createBox(
                        readNumber(size, "X", 1f),
                        readNumber(size, "Y", 1f),
                        readNumber(size, "Z", 1f)
                    ),''',
'''                    mesh = when (shape) {
                        "ball" -> PrimitiveGenerator.createUVSphere()
                        "cylinder" -> PrimitiveGenerator.createCylinder()
                        "wedge" -> PrimitiveGenerator.createWedge(sx, sy, sz)
                        "corner" -> PrimitiveGenerator.createCornerWedge(sx, sy, sz)
                        else -> PrimitiveGenerator.createBox(sx, sy, sz)
                    },''')

edit(VM, '''                        rotationDeg = Vec3(pitch * toDeg, yaw * toDeg, roll * toDeg)
                    )''',
'''                        rotationDeg = Vec3(pitch * toDeg, yaw * toDeg, roll * toDeg),
                        scale = when (shape) {
                            "ball" -> Vec3(sx, sy, sz)
                            "cylinder" -> Vec3(sy, sx, sz)
                            else -> Vec3.ONE
                        }
                    )''')

# ---------------------------------------------------------------------------
# 8) Select several objects: move / rotate / scale / duplicate / delete
# ---------------------------------------------------------------------------
edit(VM, "    val selectedNodeId: String? = null,\n",
     "    val selectedNodeId: String? = null,\n    val multiSelect: Boolean = false,\n    val extraSelectedIds: Set<String> = emptySet(),\n")
edit(VM, "selectedNodeId = firstSelectable,",
     "selectedNodeId = firstSelectable,\n                    extraSelectedIds = emptySet(),")
edit(VM, "selectedNodeId = if (updateSelection) newSelectedId else state.selectedNodeId,",
     "selectedNodeId = if (updateSelection) newSelectedId else state.selectedNodeId,\n                extraSelectedIds = if (updateSelection) emptySet() else state.extraSelectedIds,")

edit(VM, '''            state.copy(selectedNodeId = validId, postProcessSelected = false)''',
'''            val primary = state.selectedNodeId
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
            }''')

edit(VM, "    fun selectPostProcess() {",
'''    fun toggleMultiSelect() {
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

    fun selectPostProcess() {''')

edit(VM, '''    fun deleteSelected() {
''', '''    fun deleteSelected() {
        if (_uiState.value.extraSelectedIds.isNotEmpty()) {
            deleteMany(selectedTargets(_uiState.value))
            return
        }
''')
edit(VM, '''    fun duplicateSelected() {
''', '''    fun duplicateSelected() {
        if (_uiState.value.extraSelectedIds.isNotEmpty()) {
            duplicateMany(selectedTargets(_uiState.value))
            return
        }
''')

# Gizmo drag applies to every selected object
with open(root + VM, encoding="utf-8") as f:
    text = f.read()
start = text.index("        val current = target.transform\n        val nextTransform = when (state.gizmoTool) {")
end = text.index("    fun commitGizmoDrag()", start)
block = text[start:end]
calc = block[:block.index("        mutateScene(undoLabel")]
calc = calc.replace("        val current = target.transform\n        val nextTransform = when (state.gizmoTool) {",
                    "        fun moved(current: Transform): Transform = when (state.gizmoTool) {")
calc = calc.rstrip() + "\n\n"
apply_all = """        val ids = selectedTargets(state).filter { !it.locked }.map { it.id }.toSet()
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

"""
with open(root + VM, "w", encoding="utf-8") as f:
    f.write(text[:start] + calc + apply_all + text[end:])

# Button in the bottom bar
edit(SCREEN, '''                            ObjectQuickActionBar(
                                hasSelection = state.selectedNodeId != null,''',
'''                            ObjectQuickActionBar(
                                multiSelect = state.multiSelect,
                                onToggleMulti = { viewModel.toggleMultiSelect() },
                                hasSelection = state.selectedNodeId != null,''')
edit(SCREEN, '''private fun ObjectQuickActionBar(
    hasSelection: Boolean,''', '''private fun ObjectQuickActionBar(
    multiSelect: Boolean,
    onToggleMulti: () -> Unit,
    hasSelection: Boolean,''')
edit(SCREEN, '''                label = "Duplicate Selected",
                enabled = hasSelection,
                containerOverride = Color.Transparent,
                tintOverride = MaterialTheme.colorScheme.onSurface,
                iconSizeDp = 17,
                onClick = onDuplicate,
                onShowTooltip = onShowTooltip
            )
''', '''                label = "Duplicate Selected",
                enabled = hasSelection,
                containerOverride = Color.Transparent,
                tintOverride = MaterialTheme.colorScheme.onSurface,
                iconSizeDp = 17,
                onClick = onDuplicate,
                onShowTooltip = onShowTooltip
            )
            StudioTooltipIconButton(
                icon = Icons.Rounded.LibraryAddCheck,
                label = "تحديد متعدد",
                active = multiSelect,
                iconSizeDp = 18,
                onClick = onToggleMulti,
                onShowTooltip = onShowTooltip
            )
''')
edit("ui/studio/InspectorPanels.kt",
     "val isSelected = node.id == state.selectedNodeId && !state.postProcessSelected",
     "val isSelected = (node.id == state.selectedNodeId || node.id in state.extraSelectedIds) && !state.postProcessSelected")

# Outline every selected object in the 3D view
VV = "engine/render/ViewportView.kt"
FH = "engine/render/FilamentViewportHost.kt"
edit(SCREEN, "                        selectedNodeId = state.selectedNodeId,\n                        shadingMode",
     "                        selectedNodeId = state.selectedNodeId,\n                        extraSelectedIds = state.extraSelectedIds,\n                        shadingMode")
edit(VV, "    onSculptStrokeEnd: () -> Unit = {}\n) {",
     "    onSculptStrokeEnd: () -> Unit = {},\n    extraSelectedIds: Set<String> = emptySet()\n) {")
edit(VV, "            selectedNodeId = selectedNodeId,\n            shadingMode = shadingMode,",
     "            selectedNodeId = selectedNodeId,\n            extraSelectedIds = extraSelectedIds,\n            shadingMode = shadingMode,")
edit(FH, "    onFilamentUnavailable: () -> Unit,\n    modifier: Modifier = Modifier\n) {",
     "    onFilamentUnavailable: () -> Unit,\n    modifier: Modifier = Modifier,\n    extraSelectedIds: Set<String> = emptySet()\n) {")
edit(FH, "    val currentSelectedOutlineCache by rememberUpdatedState(selectedOutlineCache)\n",
'''    val currentSelectedOutlineCache by rememberUpdatedState(selectedOutlineCache)
    val currentExtraSelectedIds by rememberUpdatedState(extraSelectedIds)
    val extraMeshes = extraSelectedIds.mapNotNull { scene.findNode(it)?.mesh }
    val extraOutlineCaches = remember(extraMeshes) { extraMeshes.map { buildSelectedOutlineCache(it) } }
    val currentExtraOutlineCaches by rememberUpdatedState(extraOutlineCaches)
''')
edit(FH, "            // 3. 3D Light Icons for all visible light nodes",
'''            for (extraId in currentExtraSelectedIds) {
                val extra = currentScene.findNode(extraId) ?: continue
                if (!extra.visible || extraId == selId) continue
                drawSelectedOutlineOverlay(
                    scene = currentScene,
                    node = extra,
                    outlineCache = currentExtraOutlineCaches.firstOrNull { it.mesh === extra.mesh },
                    vp = vp,
                    eye = eye,
                    width = w,
                    height = h,
                    outlineColor = Color(currentSettings.outlineColorHex),
                    strokeWidth = (2.4f * currentSettings.outlineThickness).coerceIn(1.2f, 6.0f)
                )
            }

            // 3. 3D Light Icons for all visible light nodes''')

# ---------------------------------------------------------------------------
# 9) The reset-camera button now cycles: front, side, top, default
# ---------------------------------------------------------------------------
edit(SCREEN, "onResetCamera = { renderer.camera.reset() },",
'''onResetCamera = {
                            viewIndex = (viewIndex + 1) % 4
                            val viewName = when (viewIndex) {
                                1 -> { renderer.camera.setPresetView(0f, 0f); "أمام" }
                                2 -> { renderer.camera.setPresetView(90f, 0f); "جنب" }
                                3 -> { renderer.camera.setPresetView(0f, 88f); "فوق" }
                                else -> { renderer.camera.reset(); "الافتراضي" }
                            }
                            viewModel.showTooltip("المنظر: " + viewName)
                        },''')
edit(SCREEN, '''                icon = Icons.Rounded.RestartAlt,
                contentDescription = "Reset Camera",''', '''                icon = Icons.Rounded.ViewInAr,
                contentDescription = "تبديل المنظر",''')
edit(SCREEN, "    val importLauncher = rememberLauncherForActivityResult(",
     "    var viewIndex by remember { mutableIntStateOf(0) }\n\n    val importLauncher = rememberLauncherForActivityResult(")
add_imports(SCREEN, "androidx.compose.runtime.mutableIntStateOf",
            "androidx.compose.material.icons.rounded.LibraryAddCheck",
            "androidx.compose.material.icons.rounded.ViewInAr")


# ---------------------------------------------------------------------------
# 10) Clear the 3D view every frame, so old lines do not stay on screen
# ---------------------------------------------------------------------------
edit("engine/render/FilamentViewportHost.kt", "            view.camera = filamentCamera\n",
'''            view.camera = filamentCamera
            filamentRenderer.clearOptions = filamentRenderer.clearOptions.apply {
                clear = true
                setClearColor(0.0, 0.0, 0.0, 1.0)
            }
''')


# ---------------------------------------------------------------------------
# 11) The sky texture must be uploadable, otherwise sky and sky light are missing
# ---------------------------------------------------------------------------
edit("engine/render/FilamentViewportHost.kt",
     ".usage(Texture.Usage.SAMPLEABLE or Texture.Usage.GEN_MIPMAPPABLE)",
     ".usage(Texture.Usage.SAMPLEABLE or Texture.Usage.UPLOADABLE or Texture.Usage.GEN_MIPMAPPABLE)")


# ---------------------------------------------------------------------------
# 12) rustudio look: floating panels over a full screen 3D view
# ---------------------------------------------------------------------------
def replace_between(name, start_mark, end_mark, new):
    with open(root + name, encoding="utf-8") as f:
        text = f.read()
    assert text.count(start_mark) == 1, name + ": not found: " + start_mark
    assert text.count(end_mark) == 1, name + ": not found: " + end_mark
    a = text.index(start_mark)
    b = text.index(end_mark)
    with open(root + name, "w", encoding="utf-8") as f:
        f.write(text[:a] + new + text[b:])

def write(name, content):
    with open(root + name, "w", encoding="utf-8") as f:
        f.write(content)

write("ui/studio/RuChrome.kt", """package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.render.OrbitCamera
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal object Ru {
    val blue = Color(0xFF315DFE)
    val panel = Color(0xF5151921)
    val text = Color(0xFFF2F3F5)
    val dim = Color(0x59F2F3F5)
    val line = Color(0x33FFFFFF)
}

@Composable
internal fun RuLtr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

@Composable
internal fun RuPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier = modifier, shape = RoundedCornerShape(14.dp), color = Ru.panel, contentColor = Ru.text) {
        content()
    }
}

@Composable
internal fun RuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    color: Color = Ru.text
) {
    val tint = if (enabled) color else Ru.dim
    Column(
        modifier = Modifier
            .width(48.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Ru.blue else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = label, color = tint, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RuDivider() {
    Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(28.dp).background(Ru.line))
}

@Composable
internal fun RuRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    RuPanel(modifier) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) { content() }
    }
}

@Composable
internal fun RuScrollRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    RuPanel(modifier) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) { content() }
    }
}

@Composable
internal fun RuRail(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    RuPanel(modifier) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) { content() }
    }
}

@Composable
internal fun RuPlayPill(isPlaying: Boolean, fps: Int, showFps: Boolean, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    RuRow(modifier) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Ru.blue)
                .clickable(onClick = onPlay)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Text(text = if (isPlaying) "إيقاف" else "تشغيل", color = Color.White, fontSize = 13.sp)
        }
        if (showFps) {
            Text(
                text = fps.toString() + " fps",
                color = Ru.text.copy(alpha = 0.6f),
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
    }
}

private class CubeFace(val name: String, val normal: Vec3, val corners: List<Vec3>)

private val CUBE_FACES = listOf(
    CubeFace("فوق", Vec3(0f, 1f, 0f), listOf(Vec3(-1f, 1f, -1f), Vec3(1f, 1f, -1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f))),
    CubeFace("تحت", Vec3(0f, -1f, 0f), listOf(Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, -1f, 1f), Vec3(-1f, -1f, 1f))),
    CubeFace("أمام", Vec3(0f, 0f, 1f), listOf(Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f))),
    CubeFace("خلف", Vec3(0f, 0f, -1f), listOf(Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f))),
    CubeFace("يمين", Vec3(1f, 0f, 0f), listOf(Vec3(1f, -1f, -1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(1f, 1f, -1f))),
    CubeFace("يسار", Vec3(-1f, 0f, 0f), listOf(Vec3(-1f, -1f, -1f), Vec3(-1f, -1f, 1f), Vec3(-1f, 1f, 1f), Vec3(-1f, 1f, -1f)))
)

/** Small cube that shows where the camera looks from. Tap it to jump between views. */
@Composable
internal fun RuViewCube(camera: OrbitCamera, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var yaw by remember { mutableStateOf(camera.yawDeg) }
    var pitch by remember { mutableStateOf(camera.pitchDeg) }
    LaunchedEffect(camera) {
        while (true) {
            yaw = camera.yawDeg
            pitch = camera.pitchDeg
            delay(50L)
        }
    }
    val tap by rememberUpdatedState(onClick)
    val labelPaint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(40, 44, 52)
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    Canvas(modifier = modifier.size(68.dp).pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }) {
        val y = yaw * 0.017453292f
        val p = pitch * 0.017453292f
        val eye = Vec3(cos(p) * sin(y), sin(p), cos(p) * cos(y))
        val right = Vec3(cos(y), 0f, -sin(y))
        val up = Vec3(-sin(p) * sin(y), cos(p), -sin(p) * cos(y))
        val half = size.minDimension * 0.27f
        val mid = Offset(size.width / 2f, size.height / 2f)
        fun dot(a: Vec3, b: Vec3) = a.x * b.x + a.y * b.y + a.z * b.z
        fun project(v: Vec3) = Offset(mid.x + dot(v, right) * half, mid.y - dot(v, up) * half)

        for (face in CUBE_FACES) {
            val facing = dot(face.normal, eye)
            if (facing <= 0.02f) continue
            val points = face.corners.map { project(it) }
            val path = Path()
            path.moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
            path.close()
            val shade = 0.70f + 0.25f * facing
            drawPath(path, Color(shade, shade, shade, 0.93f), style = Fill)
            drawPath(path, Color(0x66333A44), style = Stroke(width = 1.dp.toPx()))
            if (facing > 0.45f) {
                val c = project(face.normal)
                labelPaint.textSize = 10.sp.toPx()
                drawIntoCanvas { it.nativeCanvas.drawText(face.name, c.x, c.y + labelPaint.textSize * 0.35f, labelPaint) }
            }
        }
    }
}

@Composable
internal fun RuEyeButton(hidden: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    RuPanel(modifier) {
        Box(modifier = Modifier.size(40.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (hidden) "إظهار الواجهة" else "إخفاء الواجهة",
                tint = Ru.text,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
internal fun RuSelectionBar(
    title: String,
    single: Boolean,
    locked: Boolean,
    visible: Boolean,
    onDuplicate: () -> Unit,
    onLock: () -> Unit,
    onVisibility: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    RuLtr {
        RuRow(modifier) {
            Text(
                text = title,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp).widthIn(max = 90.dp)
            )
            RuItem(Icons.Rounded.ContentCopy, "نسخ", onDuplicate)
            if (single) {
                RuItem(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, "قفل", onLock, active = locked)
                RuItem(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible) "إخفاء" else "إظهار", onVisibility)
            }
            RuItem(Icons.Rounded.Delete, "حذف", onDelete, color = Color(0xFFFF6B6B))
        }
    }
}
""")

replace_between(SCREEN,
    "    Surface(\n        modifier = Modifier.fillMaxSize(),\n        color = MaterialTheme.colorScheme.background\n    ) {\n",
    "    if (showAddDialog) {",
'''    var menuOpen by remember { mutableStateOf(false) }
    var colorOpen by remember { mutableStateOf(false) }
    var hideUi by remember { mutableStateOf(false) }

    val cycleView: () -> Unit = {
        viewIndex = (viewIndex + 1) % 4
        val viewName = when (viewIndex) {
            1 -> { renderer.camera.setPresetView(0f, 0f); "أمام" }
            2 -> { renderer.camera.setPresetView(90f, 0f); "جنب" }
            3 -> { renderer.camera.setPresetView(0f, 88f); "فوق" }
            else -> { renderer.camera.reset(); "الافتراضي" }
        }
        viewModel.showTooltip("المنظر: " + viewName)
    }
    val panelOpen = showHierarchy || state.inspectorExpanded
    val bottomSpace = if (state.timelineExpanded) 160.dp else 12.dp
    val openTab: (InspectorTab) -> Unit = {
        showHierarchy = false
        viewModel.setInspectorTab(it)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
    ) {
        ViewportView(
            scene = state.scene,
            selectedNodeId = state.selectedNodeId,
            extraSelectedIds = state.extraSelectedIds,
            shadingMode = state.shadingMode,
            interactionMode = state.interactionMode,
            gizmoTool = state.gizmoTool,
            showGrid = state.showGrid,
            renderer = renderer,
            settings = settings,
            modifier = Modifier.fillMaxSize(),
            onFpsUpdate = { viewModel.setRenderFps(it) },
            onSelectNode = { viewModel.selectNode(it) },
            onGizmoDrag = { axis, delta, _ -> viewModel.applyGizmoDelta(axis, delta) },
            onGizmoDragEnd = { viewModel.commitGizmoDrag() },
            onSculptStroke = { _, worldHitPos -> viewModel.applySculptAt(worldHitPos) },
            onSculptStrokeEnd = { viewModel.commitSculptStroke() }
        )

        if (hideUi) {
            RuEyeButton(
                hidden = true,
                onClick = { hideUi = false },
                modifier = Modifier.align(AbsoluteAlignment.BottomRight).padding(6.dp)
            )
        } else {
        // Top bar: menu, tools and add, as three floating panels
        RuLtr {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RuRow {
                    RuItem(Icons.Rounded.Menu, "القائمة", { menuOpen = !menuOpen }, active = menuOpen)
                    RuItem(Icons.AutoMirrored.Rounded.Undo, "تراجع", { viewModel.undo() }, enabled = state.canUndo)
                    RuItem(Icons.AutoMirrored.Rounded.Redo, "إعادة", { viewModel.redo() }, enabled = state.canRedo)
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    RuScrollRow {
                        val tool = state.gizmoTool
                        val selected = state.selectedNodeId != null
                        RuItem(Icons.Rounded.NearMe, "تحديد", { viewModel.setGizmoTool(GizmoTool.SELECT) }, active = tool == GizmoTool.SELECT)
                        RuItem(Icons.Rounded.OpenWith, "تحريك", { viewModel.setGizmoTool(GizmoTool.MOVE) }, active = tool == GizmoTool.MOVE)
                        RuItem(Icons.Rounded.OpenInFull, "تحجيم", { viewModel.setGizmoTool(GizmoTool.SCALE) }, active = tool == GizmoTool.SCALE)
                        RuItem(Icons.Rounded.RotateRight, "تدوير", { viewModel.setGizmoTool(GizmoTool.ROTATE) }, active = tool == GizmoTool.ROTATE)
                        RuDivider()
                        RuItem(Icons.Rounded.LibraryAddCheck, "متعدد", { viewModel.toggleMultiSelect() }, active = state.multiSelect)
                        RuItem(Icons.Rounded.Straighten, if (state.snapToGrid) "محاذاة " + state.gridStep.toString().removeSuffix(".0") else "محاذاة", {
                            val steps = listOf(0.25f, 0.5f, 1f, 2f)
                            val next = if (!state.snapToGrid) steps.first() else steps.firstOrNull { it > state.gridStep }
                            onSettingsChanged(
                                if (next == null) settings.copy(snapToGrid = false)
                                else settings.copy(snapToGrid = true, gridStep = next)
                            )
                        }, active = state.snapToGrid)
                        RuItem(Icons.Rounded.CenterFocusStrong, "تركيز", onFrameCamera)
                        RuDivider()
                        RuItem(Icons.Rounded.Palette, "اللون", { colorOpen = !colorOpen }, active = colorOpen, enabled = selected)
                        RuItem(Icons.Rounded.Texture, "المادة", { openTab(InspectorTab.MATERIAL) }, enabled = selected)
                        RuItem(if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff, "الأرضية", { viewModel.toggleGrid() }, active = state.showGrid)
                        RuItem(Icons.Rounded.Contrast, "تظليل", {
                            val index = SHADING_PILLS.indexOfFirst { it.mode == state.shadingMode }
                            val next = SHADING_PILLS[(index + 1) % SHADING_PILLS.size]
                            viewModel.setShadingMode(next.mode)
                            viewModel.showTooltip(next.label)
                        })
                    }
                }
                RuRow {
                    RuItem(Icons.Rounded.Add, "إضافة", { showAddDialog = true })
                    RuItem(Icons.Rounded.ViewInAr, "مكعب", { viewModel.addPrimitive("Cube") })
                }
            }
        }

        // Mode selector, under the menu
        Box(
            modifier = Modifier
                .align(AbsoluteAlignment.TopLeft)
                .padding(top = 64.dp, start = 6.dp, end = 6.dp)
        ) {
            ModeSelectorPill(
                mode = state.interactionMode,
                onSelectMode = { viewModel.setInteractionMode(it) }
            )
        }

        if (!panelOpen) {
            RuLtr {
                if (state.timelineExpanded || state.scene.clips.any { it.tracks.isNotEmpty() }) {
                    RuPlayPill(
                        isPlaying = state.isPlaying,
                        fps = state.renderFps,
                        showFps = settings.showStatsOverlay,
                        onPlay = { viewModel.togglePlay() },
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp)
                    )
                } else if (settings.showStatsOverlay) {
                    RuPanel(modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp)) {
                        Text(state.renderFps.toString() + " fps", fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
            }
            RuViewCube(
                camera = renderer.camera,
                onClick = cycleView,
                modifier = Modifier.align(AbsoluteAlignment.TopRight).absolutePadding(top = 62.dp, right = 66.dp)
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = !state.statusMessage.isNullOrBlank(),
            enter = fadeIn(tween(160)) + slideInVertically { -it },
            exit = fadeOut(tween(180)) + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 112.dp)
        ) {
            StatusToastPill(message = state.statusMessage.orEmpty())
        }

        // Edit and sculpt tools
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomSpace, start = 12.dp, end = 12.dp)
        ) {
            if (isEditMode) {
                EditModeActionBar(
                    interactionMode = state.interactionMode,
                    onSelectSubMode = { viewModel.setInteractionMode(it) },
                    onMeshOp = { op -> viewModel.runMeshOp(op) },
                    onShowTooltip = { viewModel.showTooltip(it) }
                )
            } else if (state.interactionMode == InteractionMode.SCULPT) {
                SculptQuickActionBar(
                    invert = state.sculptInvert,
                    symmetryX = state.sculptSymmetryX,
                    onSubdivide = { viewModel.subdivideSelectedForSculpt() },
                    onToggleInvert = { viewModel.setSculptInvert(!state.sculptInvert) },
                    onToggleSymmetryX = { viewModel.setSculptSymmetry(x = !state.sculptSymmetryX) },
                    onUndo = { viewModel.undo() },
                    onShowTooltip = { viewModel.showTooltip(it) }
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = state.timelineExpanded,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(tween(150)),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(tween(140)),
            modifier = Modifier
                .align(AbsoluteAlignment.BottomLeft)
                .absolutePadding(left = 6.dp, right = 66.dp, bottom = 6.dp)
                .fillMaxWidth()
                .height(152.dp)
        ) {
            RuPanel(modifier = Modifier.fillMaxSize()) {
                TimelinePanel(state = state, viewModel = viewModel, modifier = Modifier.fillMaxSize())
            }
        }

        // Explorer and properties float next to the side rail
        val panelMemory = remember { booleanArrayOf(false) }
        if (panelOpen) panelMemory[0] = !state.inspectorExpanded
        androidx.compose.animation.AnimatedVisibility(
            visible = panelOpen,
            enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(160)) { it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.CenterRight)
                .absolutePadding(top = 62.dp, bottom = 6.dp, right = 66.dp)
        ) {
            if (panelMemory[0]) {
                RuPanel(modifier = Modifier.width(220.dp).fillMaxHeight()) {
                    Column {
                        RuPanelHeader("العناصر") { showHierarchy = false }
                        HierarchyExplorerPanel(state = state, viewModel = viewModel, modifier = Modifier.fillMaxWidth().weight(1f))
                    }
                }
            } else {
                RuPanel(modifier = Modifier.width(280.dp).fillMaxHeight()) {
                    Column {
                        RuPanelHeader("الخصائص") {
                            showHierarchy = false
                            viewModel.toggleInspector()
                        }
                        InspectorPanel(state = state, viewModel = viewModel, modifier = Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }

        // Side rail
        EditorSideRail(
            showHierarchy = showHierarchy,
            showInspector = state.inspectorExpanded && !state.postProcessSelected,
            showPostFx = state.inspectorExpanded && state.activeTab == InspectorTab.POST_FX,
            showTimeline = state.timelineExpanded,
            onToggleHierarchy = { showHierarchy = !showHierarchy },
            onToggleInspector = { viewModel.toggleInspector() },
            onPostFx = { showHierarchy = false; viewModel.selectPostProcess() },
            onTimeline = { viewModel.toggleTimeline() },
            onImport = { importLauncher.launch(arrayOf("*/*")) },
            onExport = { showExportDialog = true },
            onSettings = onOpenSettings,
            modifier = Modifier
                .align(AbsoluteAlignment.CenterRight)
                .absolutePadding(top = 62.dp, bottom = 52.dp, right = 6.dp)
        )

        RuEyeButton(
            hidden = false,
            onClick = { hideUi = true; menuOpen = false; colorOpen = false },
            modifier = Modifier.align(AbsoluteAlignment.BottomRight).padding(6.dp)
        )

        // Actions for the selected object, sliding up from the bottom
        val selectedNode = state.selectedNodeId?.let { state.scene.findNode(it) }
        val barMemory = remember { arrayOf(selectedNode) }
        if (selectedNode != null) barMemory[0] = selectedNode
        androidx.compose.animation.AnimatedVisibility(
            visible = selectedNode != null && !panelOpen && !menuOpen && !isEditMode &&
                state.interactionMode != InteractionMode.SCULPT && !state.timelineExpanded,
            enter = fadeIn(tween(160)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(160)) { it },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
        ) {
            val node = barMemory[0]
            if (node != null) {
                val extra = state.extraSelectedIds.size
                RuSelectionBar(
                    title = if (extra > 0) (extra + 1).toString() + " مجسمات" else node.name,
                    single = extra == 0,
                    locked = node.locked,
                    visible = node.visible,
                    onDuplicate = { viewModel.duplicateSelected() },
                    onLock = { viewModel.toggleLock(node.id) },
                    onVisibility = { viewModel.toggleVisibility(node.id) },
                    onDelete = { viewModel.deleteSelected() }
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = colorOpen && state.selectedNodeId != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { -it / 3 },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 62.dp)
        ) {
            RuColorPanel(
                onPick = { picked ->
                    viewModel.updateMaterial {
                        it.copy(baseColor = floatArrayOf(picked.red, picked.green, picked.blue, 1f))
                    }
                },
                onClose = { colorOpen = false }
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = menuOpen,
            enter = fadeIn(tween(200)) + slideInHorizontally(tween(220, easing = LinearOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(150)) + slideOutHorizontally(tween(160)) { -it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.TopLeft)
                .padding(top = 62.dp, bottom = 6.dp)
                .absolutePadding(left = 6.dp)
        ) {
            val close = { menuOpen = false }
            RuMenuPanel(
                title = state.scene.metadata.name,
                tabs = listOf("المشروع", "التحكم", "العرض"),
                onClose = close
            ) { tab ->
                when (tab) {
                    0 -> {
                        RuSection("الملف")
                        RuPair("المشاريع", { close(); onBackToHub() }, "حفظ", { close(); viewModel.saveProject() })
                        RuPair("استيراد", { close(); importLauncher.launch(arrayOf("*/*")) }, "تصدير / صورة", { close(); showExportDialog = true })
                        RuSection("المجسم")
                        RuPair("إضافة مجسم", { close(); showAddDialog = true }, "الإعدادات", { close(); onOpenSettings() })
                    }
                    1 -> {
                        RuToggle("المحاذاة أثناء التحريك", state.snapToGrid) {
                            onSettingsChanged(settings.copy(snapToGrid = !state.snapToGrid))
                        }
                        RuSection("خطوة التحريك")
                        val steps = listOf(0.25f, 0.5f, 1f, 2f, 4f)
                        RuChips(steps.map { it.toString().removeSuffix(".0") to (it == state.gridStep) }) {
                            onSettingsChanged(settings.copy(snapToGrid = true, gridStep = steps[it]))
                        }
                        RuSection("خطوة التدوير")
                        val angles = listOf(5f, 15f, 30f, 45f, 90f)
                        RuChips(angles.map { it.toInt().toString() + "°" to (it == state.angleSnapDeg) }) {
                            onSettingsChanged(settings.copy(snapToGrid = true, angleSnapDeg = angles[it]))
                        }
                        RuSection("الكاميرا")
                        RuPair("تركيز", onFrameCamera, "تبديل المنظر", cycleView)
                    }
                    else -> {
                        RuToggle("الأرضية", state.showGrid) { viewModel.toggleGrid() }
                        RuToggle("عدّاد الإطارات", settings.showStatsOverlay) {
                            onSettingsChanged(settings.copy(showStatsOverlay = !settings.showStatsOverlay))
                        }
                        RuSection("التظليل")
                        for (row in SHADING_PILLS.chunked(3)) {
                            RuChips(row.map { it.label to (it.mode == state.shadingMode) }) { viewModel.setShadingMode(row[it].mode) }
                        }
                    }
                }
            }
        }
        }
    }

''')

with open(root + SCREEN, "a", encoding="utf-8") as f:
    f.write("""
@Composable
private fun EditorSideRail(
    showHierarchy: Boolean,
    showInspector: Boolean,
    showPostFx: Boolean,
    showTimeline: Boolean,
    onToggleHierarchy: () -> Unit,
    onToggleInspector: () -> Unit,
    onPostFx: () -> Unit,
    onTimeline: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    RuRail(modifier) {
        RuItem(Icons.Rounded.AccountTree, "العناصر", onToggleHierarchy, active = showHierarchy)
        RuItem(Icons.Rounded.Tune, "الخصائص", onToggleInspector, active = showInspector)
        RuItem(Icons.Rounded.AutoAwesome, "المؤثرات", onPostFx, active = showPostFx)
        RuItem(Icons.Rounded.Timeline, "التحريك", onTimeline, active = showTimeline)
    }
}
""")

edit(VM, 'undoLabel = if (nextVisible) "Show ${target.name}" else "Hide ${target.name}"',
     'undoLabel = if (nextVisible) "إظهار ${target.name}" else "إخفاء ${target.name}"')

add_imports(SCREEN,
    "androidx.compose.animation.core.LinearOutSlowInEasing",
    "androidx.compose.foundation.layout.absolutePadding",
    "androidx.compose.ui.AbsoluteAlignment",
    "androidx.compose.material.icons.rounded.Menu",
    "androidx.compose.material.icons.rounded.SportsEsports",
    "androidx.compose.material.icons.rounded.Palette",
    "androidx.compose.material.icons.rounded.Texture",
    "androidx.compose.ui.unit.sp",
    "androidx.compose.material.icons.rounded.Visibility",
    "androidx.compose.material.icons.rounded.VisibilityOff",
    "androidx.compose.material.icons.rounded.ViewInAr",
    "androidx.compose.material.icons.rounded.NearMe",
    "androidx.compose.material.icons.rounded.OpenWith",
    "androidx.compose.material.icons.rounded.OpenInFull",
    "androidx.compose.material.icons.rounded.RotateRight",
    "androidx.compose.material.icons.rounded.Straighten")

# ---------------------------------------------------------------------------
# 13) Home screen like rustudio: top bar, side menu, grid of places
# ---------------------------------------------------------------------------
HUB = "ui/hub/ProjectHubScreen.kt"

# "Open file" on the home screen: new project, then import into it once it has loaded
with open(root + VM, encoding="utf-8") as f:
    text = f.read()
mark = "    fun loadProject(projectId: String) {\n"
assert text.count(mark) == 1
a = text.index(mark)
b = text.index("\n        }\n    }\n", a)
text = text[:b] + r'''
            val queued = pendingImport
            pendingImport = emptyList()
            if (queued.isNotEmpty()) importModel(queued)''' + text[b:]
text = text.replace(mark, "    var pendingImport: List<Uri> = emptyList()\n\n" + mark)
with open(root + VM, "w", encoding="utf-8") as f:
    f.write(text)

edit("MainActivity.kt", "onOpenProject = { projectId ->",
     r'''onImportFile = { projectId, uris ->
                                    studioViewModel.pendingImport = uris
                                    studioViewModel.loadProject(projectId)
                                    activeProjectId = projectId
                                },
                                onOpenProject = { projectId ->''')

edit(HUB, "    onOpenSettings: () -> Unit = {}\n) {",
     "    onOpenSettings: () -> Unit = {},\n    onImportFile: (String, List<android.net.Uri>) -> Unit = { _, _ -> }\n) {")
edit(HUB, "var activeFilter by remember { mutableStateOf(HubFilter.ALL) }",
     "var activeFilter by remember { mutableStateOf(HubFilter.RECENT) }")

replace_between(HUB, "    Scaffold(\n", "    createDialogTemplate?.let",
r'''    var showTemplates by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val createdId = withContext(Dispatchers.IO) {
                    val scene = ProjectStorage.createProjectFromTemplate(
                        context = context,
                        name = "ملف مستورد " + (projects.size + 1),
                        template = HUB_TEMPLATES.first().id,
                        unitSystem = settings.unitSystem
                    )
                    ProjectStorage.saveProject(context, scene)
                    scene.metadata.id
                }
                refreshTrigger++
                onImportFile(createdId, uris)
            }
        }
    }

    Scaffold(
        containerColor = Color(0xFF1A1B20),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(Color(0xFF212327))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.width(174.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.mipmap.ic_launcher),
                            contentDescription = null,
                            modifier = Modifier.size(26.dp)
                        )
                        Text("RoModel", color = Color.White, fontSize = 17.sp)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = {
                            searchQuery = it
                            showTemplates = false
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        cursorBrush = SolidColor(Color(0xFF335FFF)),
                        modifier = Modifier.weight(1f),
                        decorationBox = { field ->
                            Row(
                                modifier = Modifier
                                    .height(34.dp)
                                    .background(Color(0xFF1A1B20), RoundedCornerShape(10.dp))
                                    .border(1.dp, Color(0xFF34363D), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color(0xFFB9BBC2), modifier = Modifier.size(17.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text("ابحث عن مشروع...", color = Color(0xFF8A8D95), fontSize = 13.sp)
                                    }
                                    field()
                                }
                            }
                        }
                    )
                    RuRoundButton(Icons.Rounded.Refresh, "تحديث") { refreshTrigger++ }
                    RuRoundButton(Icons.Rounded.Settings, "الإعدادات", onOpenSettings)
                }
                HorizontalDivider(color = Color(0xFF34363D))

                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    Column(
                        modifier = Modifier
                            .width(190.dp)
                            .fillMaxHeight()
                            .background(Color(0xFF212327))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RuSideButton("مشروع جديد", Icons.Rounded.Add, Color(0xFF335FFF)) { createDialogTemplate = "Blank" }
                        Spacer(modifier = Modifier.height(2.dp))
                        RuSideButton("فتح ملف", Icons.Rounded.FileUpload, Color(0xFF2B2D33)) {
                            filePicker.launch(arrayOf("*/*"))
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        RuNavItem("الأخيرة", Icons.Rounded.Schedule, !showTemplates && activeFilter == HubFilter.RECENT) {
                            showTemplates = false
                            activeFilter = HubFilter.RECENT
                        }
                        RuNavItem("القوالب", Icons.Rounded.GridView, showTemplates) { showTemplates = true }
                        RuNavItem("كل المشاريع", Icons.Rounded.FolderOpen, !showTemplates && activeFilter == HubFilter.ALL) {
                            showTemplates = false
                            activeFilter = HubFilter.ALL
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        HorizontalDivider(color = Color(0xFF34363D))
                        Spacer(modifier = Modifier.height(4.dp))
                        RuSideButton(
                            if (settings.unitSystem == UnitSystem.METERS) "الوحدة: أمتار" else "الوحدة: Studs",
                            Icons.Rounded.Straighten,
                            Color(0xFF2B2D33)
                        ) {
                            val nextUnit = if (settings.unitSystem == UnitSystem.METERS) UnitSystem.STUDS else UnitSystem.METERS
                            onSettingsChanged(settings.copy(unitSystem = nextUnit))
                        }
                    }

                    VerticalDivider(color = Color(0xFF34363D))

                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 148.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp)
                    ) {
                        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                            val title = if (showTemplates) "القوالب" else if (activeFilter == HubFilter.RECENT) "المشاريع الأخيرة" else "كل المشاريع"
                            val count = if (showTemplates) HUB_TEMPLATES.size else filteredProjects.size
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(title, color = Color.White, fontSize = 16.sp)
                                Text(
                                    text = count.toString(),
                                    color = Color(0xFFB9BBC2),
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .background(Color(0xFF2B2D33), RoundedCornerShape(20.dp))
                                        .padding(horizontal = 9.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (showTemplates) {
                            items(items = HUB_TEMPLATES, key = { "template_" + it.id }) { spec ->
                                RuCard(title = spec.title, subtitle = spec.subtitle, onClick = { createDialogTemplate = spec.id }) {
                                    Icon(spec.icon, contentDescription = null, tint = Color(0xFF8FA6FF), modifier = Modifier.size(46.dp))
                                }
                            }
                        } else if (filteredProjects.isEmpty()) {
                            item(key = "hub_empty_state", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = if (projects.isEmpty()) "ما في مشاريع لسا. اضغط \"مشروع جديد\"." else "ما في نتائج للبحث.",
                                    color = Color(0xFFB9BBC2),
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(vertical = 24.dp)
                                )
                            }
                        } else {
                            items(items = filteredProjects, key = { it.id }) { project ->
                                var menuOpen by remember { mutableStateOf(false) }
                                RuCard(
                                    title = project.name,
                                    subtitle = "آخر تعديل " + formatRelativeTime(project.modifiedAtEpochMs),
                                    onClick = { onOpenProject(project.id) },
                                    corner = {
                                        Box {
                                            RuRoundButton(Icons.Rounded.MoreVert, "خيارات") { menuOpen = true }
                                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                DropdownMenuItem(
                                                    text = { Text("نسخ") },
                                                    onClick = {
                                                        menuOpen = false
                                                        scope.launch {
                                                            val duplicatedName = withContext(Dispatchers.IO) {
                                                                val source = ProjectStorage.loadProject(context, project.id)
                                                                    ?: return@withContext null
                                                                val now = System.currentTimeMillis()
                                                                val copyName = "${source.metadata.name} Copy"
                                                                val duplicated = source.deepCopy().copy(
                                                                    metadata = source.metadata.copy(
                                                                        id = UUID.randomUUID().toString(),
                                                                        name = copyName,
                                                                        createdAtEpochMs = now,
                                                                        modifiedAtEpochMs = now
                                                                    )
                                                                )
                                                                ProjectStorage.saveProject(context, duplicated)
                                                                copyName
                                                            }
                                                            if (duplicatedName != null) {
                                                                refreshTrigger++
                                                                snackbarHostState.showSnackbar("تم النسخ باسم \"$duplicatedName\"")
                                                            }
                                                        }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("حذف") },
                                                    onClick = {
                                                        menuOpen = false
                                                        pendingDeleteProject = project
                                                    }
                                                )
                                            }
                                        }
                                    }
                                ) {
                                    Text(project.name.take(1), color = Color.White, fontSize = 44.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

''')

with open(root + HUB, "a", encoding="utf-8") as f:
    f.write(r'''
@Composable
private fun RuRoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .background(Color(0xFF2B2D33), RoundedCornerShape(17.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun RuSideButton(label: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(color, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun RuNavItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .background(if (selected) Color(0xFF232F55) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(20.dp)
                .background(if (selected) Color(0xFF335FFF) else Color.Transparent, RoundedCornerShape(2.dp))
        )
        Spacer(modifier = Modifier.width(9.dp))
        Icon(icon, contentDescription = null, tint = if (selected) Color(0xFF335FFF) else Color(0xFFB9BBC2), modifier = Modifier.size(17.dp))
        Spacer(modifier = Modifier.width(11.dp))
        Text(label, color = Color.White, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun RuCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    corner: @Composable () -> Unit = {},
    thumbnail: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF212327))
            .border(1.dp, Color(0xFF34363D), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.15f)
                .background(Brush.verticalGradient(listOf(Color(0xFF1D1E24), Color(0xFF262B36))))
        ) {
            Box(modifier = Modifier.align(Alignment.Center)) { thumbnail() }
            Box(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) { corner() }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color(0xFF9A9DA5), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
''')

add_imports(HUB,
    "androidx.activity.compose.rememberLauncherForActivityResult",
    "androidx.activity.result.contract.ActivityResultContracts",
    "androidx.compose.foundation.Image",
    "androidx.compose.foundation.background",
    "androidx.compose.foundation.border",
    "androidx.compose.foundation.clickable",
    "androidx.compose.foundation.rememberScrollState",
    "androidx.compose.foundation.verticalScroll",
    "androidx.compose.foundation.layout.aspectRatio",
    "androidx.compose.foundation.shape.RoundedCornerShape",
    "androidx.compose.foundation.text.BasicTextField",
    "androidx.compose.material3.DropdownMenu",
    "androidx.compose.material3.DropdownMenuItem",
    "androidx.compose.material3.HorizontalDivider",
    "androidx.compose.material3.VerticalDivider",
    "androidx.compose.material.icons.rounded.Add",
    "androidx.compose.material.icons.rounded.FileUpload",
    "androidx.compose.material.icons.rounded.FolderOpen",
    "androidx.compose.material.icons.rounded.GridView",
    "androidx.compose.material.icons.rounded.MoreVert",
    "androidx.compose.material.icons.rounded.Refresh",
    "androidx.compose.material.icons.rounded.Schedule",
    "androidx.compose.material.icons.rounded.Search",
    "androidx.compose.material.icons.rounded.Settings",
    "androidx.compose.material.icons.rounded.Straighten",
    "androidx.compose.runtime.CompositionLocalProvider",
    "androidx.compose.ui.draw.clip",
    "androidx.compose.ui.graphics.Brush",
    "androidx.compose.ui.graphics.Color",
    "androidx.compose.ui.graphics.SolidColor",
    "androidx.compose.ui.graphics.vector.ImageVector",
    "androidx.compose.ui.platform.LocalLayoutDirection",
    "androidx.compose.ui.res.painterResource",
    "androidx.compose.ui.text.TextStyle",
    "androidx.compose.ui.text.style.TextOverflow",
    "androidx.compose.ui.unit.LayoutDirection",
    "androidx.compose.ui.unit.sp")

# ---------------------------------------------------------------------------
# 14) rustudio colors, no dark edges
# ---------------------------------------------------------------------------
THEME = "ui/theme/Theme.kt"
with open(root + THEME, encoding="utf-8") as f:
    text = f.read()
a = text.index("        ThemePreset.DYNAMIC_MATERIAL_YOU -> {")
b = text.index("        ThemePreset.STUDIO_DARK ->", a)
text = text[:a] + "        ThemePreset.DYNAMIC_MATERIAL_YOU -> RuStudioColorScheme\n" + text[b:]
text = text.replace("val RoModelTypography: Typography", """private val RuStudioColorScheme: ColorScheme = StudioDarkColorScheme.copy(
    primary = Color(0xFF335FFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF335FFF),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF8FA6FF),
    onSecondary = Color(0xFF101A45),
    secondaryContainer = Color(0xFF232F55),
    onSecondaryContainer = Color(0xFFDDE3FF),
    tertiary = Color(0xFF8FA6FF),
    onTertiary = Color(0xFF101A45),
    tertiaryContainer = Color(0xFF232F55),
    onTertiaryContainer = Color(0xFFDDE3FF),
    surfaceTint = Color(0xFF335FFF),
    background = Color(0xFF1A1B20),
    surface = Color(0xFF1A1B20),
    surfaceVariant = Color(0xFF2B2D33),
    onSurfaceVariant = Color(0xFFB9BBC2),
    outline = Color(0xFF4A4D55),
    outlineVariant = Color(0xFF34363D),
    surfaceContainerLowest = Color(0xFF141519),
    surfaceContainerLow = Color(0xFF212327),
    surfaceContainer = Color(0xFF26292F),
    surfaceContainerHigh = Color(0xFF2A2F36),
    surfaceContainerHighest = Color(0xFF32373F)
)

val RoModelTypography: Typography""", 1)
with open(root + THEME, "w", encoding="utf-8") as f:
    f.write(text)

# Dark edges (vignette) are off unless the user turns them on
edit("engine/scene/SceneModel.kt", "val vignetteEnabled: Boolean = true,", "val vignetteEnabled: Boolean = false,")

# ---------------------------------------------------------------------------
# 15) Menu panel, panel headers, colors, and grid / angle snapping that really works
# ---------------------------------------------------------------------------
edit(VM, "        if (target.locked || state.gizmoTool == GizmoTool.SELECT) return\n\n        val shouldPushUndo = !gizmoDragUndoCaptured\n",
r'''        if (target.locked || state.gizmoTool == GizmoTool.SELECT) return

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

        val shouldPushUndo = !gizmoDragUndoCaptured
''')
edit(VM, "val step = delta.coerceIn(-0.4f, 0.4f)", "val step = if (snapped) amount else delta.coerceIn(-0.4f, 0.4f)")
edit(VM, "val angleDelta = delta.coerceIn(-12f, 12f)", "val angleDelta = if (snapped) amount else delta.coerceIn(-12f, 12f)")
edit(VM, "    fun applyGizmoDelta(axis: Int, delta: Float) {\n",
     "    private var snapRest = 0f\n    private var snapAxis = -1\n\n    fun applyGizmoDelta(axis: Int, delta: Float) {\n")
edit(VM, "    fun commitGizmoDrag() {\n", "    fun commitGizmoDrag() {\n        snapRest = 0f\n")

write("ui/studio/RuMenu.kt", r'''package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RuCell = Color(0xFF32373F)

@Composable
internal fun RuPanelHeader(title: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Ru.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "إغلاق", tint = Ru.text, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun RuCellButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) Ru.blue else RuCell)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ru.text, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
internal fun RuSection(title: String) {
    Text(title, color = Ru.text.copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
internal fun RuToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(RuCell)
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Ru.text, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(18.dp)
                .background(if (checked) Color(0xFF3FBF6A) else Color(0xFF5A5F68), RoundedCornerShape(9.dp))
                .padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(14.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
internal fun RuChips(options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            RuCellButton(option.first, Modifier.weight(1f), option.second) { onPick(index) }
        }
    }
}

/** The menu with three tabs, each tab is a list of sections. */
@Composable
internal fun RuMenuPanel(
    title: String,
    tabs: List<String>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    RuPanel(modifier.width(270.dp)) {
        Column {
            RuPanelHeader(title, onClose)
            Box(Modifier.padding(horizontal = 8.dp)) {
                RuChips(tabs.mapIndexed { index, name -> name to (index == tab) }) { tab = it }
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                content(tab)
            }
        }
    }
}

@Composable
internal fun RuPair(first: String, onFirst: () -> Unit, second: String, onSecond: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        RuCellButton(first, Modifier.weight(1f), onClick = onFirst)
        RuCellButton(second, Modifier.weight(1f), onClick = onSecond)
    }
}

private val RU_COLORS = listOf(
    Color(0xFFF2F3F3), Color(0xFFA3A2A5), Color(0xFF4A4D52), Color(0xFF111215),
    Color(0xFFC4281C), Color(0xFFDA8541), Color(0xFFF5CD30), Color(0xFF4B974B),
    Color(0xFF0D69AC), Color(0xFF6E99CA), Color(0xFF8C5FBF), Color(0xFF7C5C46)
)

@Composable
internal fun RuColorPanel(onPick: (Color) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    RuPanel(modifier.width(220.dp)) {
        Column(modifier = Modifier.padding(bottom = 10.dp)) {
            RuPanelHeader("اللون", onClose)
            for (row in RU_COLORS.chunked(4)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    for (color in row) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(color)
                                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(10.dp))
                                .clickable { onPick(color) }
                        )
                    }
                }
            }
        }
    }
}
''')


# ---------------------------------------------------------------------------
# 16) Smaller interface: the whole app is drawn at 77% of the phone's size
# ---------------------------------------------------------------------------
with open(root + "MainActivity.kt", encoding="utf-8") as f:
    text = f.read()
a = text.index("class MainActivity")
b = text.index("{\n", a) + 2
text = text[:b] + """    override fun attachBaseContext(newBase: android.content.Context) {
        val config = android.content.res.Configuration(newBase.resources.configuration)
        config.densityDpi = (config.densityDpi * 0.77f).toInt()
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

""" + text[b:]
with open(root + "MainActivity.kt", "w", encoding="utf-8") as f:
    f.write(text)

# ---------------------------------------------------------------------------
# 17) Google account: sign in with the browser, backup and restore on Drive
# ---------------------------------------------------------------------------
write("ui/hub/GoogleAccount.kt", r'''package com.logosforgestudios.romodel.ui.hub

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.MainActivity
import com.logosforgestudios.romodel.engine.io.ProjectStorage
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val CLIENT_ID = "758840864847-1v3j03bgnr70cokkv1rsk1v8qra3t9k8.apps.googleusercontent.com"
private const val REDIRECT_URI = "com.googleusercontent.apps.758840864847-1v3j03bgnr70cokkv1rsk1v8qra3t9k8:/oauth2redirect"
private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
private const val FILES_URL = "https://www.googleapis.com/drive/v3/files"
private const val UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"

internal object GoogleAccount {
    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("google_account", Context.MODE_PRIVATE)

    fun isSignedIn(context: Context) = prefs(context).getString("refresh", null) != null

    private fun photoFile(context: Context) = File(context.filesDir, "google_photo")

    fun photo(context: Context) =
        photoFile(context).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun base64Url(bytes: ByteArray) =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun random(): String = base64Url(ByteArray(48).also { SecureRandom().nextBytes(it) })

    fun startSignIn(context: Context) {
        val verifier = random()
        val state = random()
        prefs(context).edit().putString("verifier", verifier).putString("state", state).apply()
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val url = "https://accounts.google.com/o/oauth2/v2/auth" +
            "?client_id=" + encode(CLIENT_ID) +
            "&redirect_uri=" + encode(REDIRECT_URI) +
            "&response_type=code" +
            "&scope=" + encode("openid email profile " + DRIVE_SCOPE) +
            "&code_challenge=" + challenge +
            "&code_challenge_method=S256" +
            "&state=" + state +
            "&access_type=offline&prompt=consent"
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun signOut(context: Context) {
        prefs(context).edit().clear().apply()
        photoFile(context).delete()
    }

    private fun request(
        url: String,
        method: String = "GET",
        token: String? = null,
        contentType: String? = null,
        body: ByteArray? = null
    ): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20000
            connection.readTimeout = 30000
            if (token != null) connection.setRequestProperty("Authorization", "Bearer " + token)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType ?: "application/octet-stream")
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                val message = connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                error("HTTP " + code + " " + message.take(200))
            }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun tokenRequest(form: String): JSONObject = JSONObject(
        request(TOKEN_URL, "POST", null, "application/x-www-form-urlencoded", form.toByteArray())
            .toString(Charsets.UTF_8)
    )

    /** Runs after the browser sends the user back. Call off the main thread. */
    fun finishSignIn(context: Context, uri: Uri) {
        val saved = prefs(context)
        check(uri.getQueryParameter("state") == saved.getString("state", null)) { "انتهت صلاحية الطلب" }
        val code = uri.getQueryParameter("code") ?: error("لم تتم الموافقة")
        val tokens = tokenRequest(
            "client_id=" + encode(CLIENT_ID) +
                "&code=" + encode(code) +
                "&code_verifier=" + encode(saved.getString("verifier", "") ?: "") +
                "&redirect_uri=" + encode(REDIRECT_URI) +
                "&grant_type=authorization_code"
        )
        check(tokens.optString("scope").contains(DRIVE_SCOPE)) { "لازم توافق على صلاحية Drive" }
        val profile = JSONObject(
            request("https://www.googleapis.com/oauth2/v3/userinfo", token = tokens.getString("access_token"))
                .toString(Charsets.UTF_8)
        )
        val picture = profile.optString("picture")
        if (picture.startsWith("https://")) {
            runCatching { photoFile(context).writeBytes(request(picture)) }
        }
        saved.edit()
            .putString("refresh", tokens.getString("refresh_token"))
            .putString("username", profile.optString("given_name").ifBlank { "Google" })
            .remove("verifier")
            .remove("state")
            .apply()
    }

    private fun accessToken(context: Context): String {
        val refresh = prefs(context).getString("refresh", null) ?: error("سجّل الدخول أولاً")
        return try {
            tokenRequest(
                "client_id=" + encode(CLIENT_ID) +
                    "&refresh_token=" + encode(refresh) +
                    "&grant_type=refresh_token"
            ).getString("access_token")
        } catch (failure: IllegalStateException) {
            if (failure.message?.contains("invalid_grant") == true) {
                signOut(context)
                error("انتهى تسجيل الدخول، سجّل من جديد")
            }
            throw failure
        }
    }

    private fun driveFiles(token: String): Map<String, String> {
        val result = HashMap<String, String>()
        var page = ""
        do {
            val url = FILES_URL + "?spaces=appDataFolder&pageSize=1000&fields=nextPageToken,files(id,name)" +
                (if (page.isEmpty()) "" else "&pageToken=" + encode(page))
            val json = JSONObject(request(url, token = token).toString(Charsets.UTF_8))
            val files = json.getJSONArray("files")
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                result[file.getString("name")] = file.getString("id")
            }
            page = json.optString("nextPageToken")
        } while (page.isNotEmpty())
        return result
    }

    fun backup(context: Context): Int {
        val token = accessToken(context)
        val existing = driveFiles(token)
        val local = ProjectStorage.projectsDir(context).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".romodel") } ?: emptyList()
        for (file in local) {
            val id = existing[file.name]
            if (id != null) {
                request(UPLOAD_URL + "/" + id + "?uploadType=media", "PATCH", token, "application/json", file.readBytes())
            } else {
                val boundary = "romodel" + System.nanoTime()
                val meta = JSONObject()
                    .put("name", file.name)
                    .put("parents", org.json.JSONArray().put("appDataFolder"))
                val head = "--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
                    meta.toString() + "\r\n--" + boundary + "\r\nContent-Type: application/json\r\n\r\n"
                val body = head.toByteArray() + file.readBytes() + ("\r\n--" + boundary + "--\r\n").toByteArray()
                request(UPLOAD_URL + "?uploadType=multipart", "POST", token, "multipart/related; boundary=" + boundary, body)
            }
        }
        return local.size
    }

    private fun modifiedAt(text: String): Long =
        runCatching { JSONObject(text).getJSONObject("metadata").optLong("modifiedAtEpochMs") }.getOrDefault(0L)

    /** Adds missing projects and replaces older copies. Nothing is deleted. */
    fun restore(context: Context): Int {
        val token = accessToken(context)
        val dir = ProjectStorage.projectsDir(context)
        dir.mkdirs()
        var count = 0
        for ((name, id) in driveFiles(token)) {
            if (!name.endsWith(".romodel") || name.contains('/') || name.startsWith(".")) continue
            val data = request(FILES_URL + "/" + id + "?alt=media", token = token)
            val target = File(dir, name)
            if (target.exists() && modifiedAt(target.readText()) >= modifiedAt(data.toString(Charsets.UTF_8))) continue
            target.writeBytes(data)
            count++
        }
        return count
    }
}

/** The browser comes back here after the Google consent page. */
class GoogleRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val app = applicationContext
        if (uri != null) {
            Toast.makeText(app, "جارٍ تسجيل الدخول...", Toast.LENGTH_SHORT).show()
            Thread {
                val result = runCatching { GoogleAccount.finishSignIn(app, uri) }
                android.os.Handler(app.mainLooper).post {
                    val message = if (result.isSuccess) {
                        "تم تسجيل الدخول"
                    } else {
                        "فشل تسجيل الدخول: " + (result.exceptionOrNull()?.message ?: "")
                    }
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}

@Composable
internal fun GoogleAccountChip(onMessage: (String) -> Unit, onRestored: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf(0) }
    var accountMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }
        GoogleAccount.prefs(context).registerOnSharedPreferenceChangeListener(listener)
        onDispose { GoogleAccount.prefs(context).unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val signedIn = remember(version) { GoogleAccount.isSignedIn(context) }
    val userName = remember(version) { GoogleAccount.prefs(context).getString("username", "") ?: "" }
    val picture = remember(version) { GoogleAccount.photo(context)?.asImageBitmap() }

    fun startWork(work: () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching(work) }
            busy = false
            onMessage(result.getOrElse { "تعذر: " + (it.message ?: "") })
        }
    }

    val onTap: () -> Unit = {
        if (signedIn) {
            accountMenu = true
        } else {
            runCatching { GoogleAccount.startSignIn(context) }
                .onFailure { onMessage("لا يوجد متصفح") }
        }
    }

    Box {
        Row(
            modifier = Modifier
                .height(34.dp)
                .background(Color(0xFF2B2D33), RoundedCornerShape(17.dp))
                .clickable(onClick = onTap)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (signedIn && picture != null) {
                Image(
                    bitmap = picture,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(24.dp).clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = if (busy) "لحظة..." else if (signedIn) userName else "دخول Google",
                color = Color.White,
                fontSize = 13.sp,
                maxLines = 1
            )
        }
        DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
            DropdownMenuItem(
                text = { Text("نسخ احتياطي إلى Drive") },
                onClick = {
                    accountMenu = false
                    startWork { "تم حفظ " + GoogleAccount.backup(context) + " مشروع في Drive" }
                }
            )
            DropdownMenuItem(
                text = { Text("استرجاع من Drive") },
                onClick = {
                    accountMenu = false
                    startWork {
                        val count = GoogleAccount.restore(context)
                        scope.launch { onRestored() }
                        "تم استرجاع " + count + " مشروع"
                    }
                }
            )
            DropdownMenuItem(
                text = { Text("تسجيل الخروج") },
                onClick = {
                    accountMenu = false
                    GoogleAccount.signOut(context)
                }
            )
        }
    }
}
''')

edit(HUB, '                    RuRoundButton(Icons.Rounded.Settings, "الإعدادات", onOpenSettings)\n',
     r'''                    RuRoundButton(Icons.Rounded.Settings, "الإعدادات", onOpenSettings)
                    GoogleAccountChip(
                        onMessage = { message -> scope.launch { snackbarHostState.showSnackbar(message) } },
                        onRestored = { refreshTrigger++ }
                    )
''')

MANIFEST = "../../../../AndroidManifest.xml"
edit(MANIFEST, "    <uses-feature\n",
     '    <uses-permission android:name="android.permission.INTERNET" />\n\n    <uses-feature\n')
edit(MANIFEST, "    </application>\n",
     r'''
        <activity
            android:name=".ui.hub.GoogleRedirectActivity"
            android:exported="true"
            android:theme="@android:style/Theme.Translucent.NoTitleBar">
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="com.googleusercontent.apps.758840864847-1v3j03bgnr70cokkv1rsk1v8qra3t9k8" />
            </intent-filter>
        </activity>
    </application>
''')

# 18. Animation: make keyframes actually save and play, and a Clip-Editor style timeline
ENGINE = "engine/anim/AnimationEngine.kt"

edit(ENGINE, "if (clip.loop && clip.durationSec > 1e-5f) {",
     "if (clip.loop && clip.durationSec > 1e-5f && timeSec > clip.durationSec + 1e-4f) {")

# The original app threw away every keyframe and every evaluated pose
edit(VM, "            AnimationEngine.insertKeyframe(activeClip, targetNode, frameInt, EasingType.EASE_IN_OUT)\n            ensured\n",
     "            val updated = AnimationEngine.insertKeyframe(activeClip, targetNode, frameInt, EasingType.EASE_IN_OUT)\n            ensured.copy(clips = ensured.clips.map { if (it.id == updated.id) updated else it })\n")
edit(VM, "            AnimationEngine.deleteKeyframe(activeClip, selectedId, frameInt)\n            scene\n",
     "            val updated = AnimationEngine.deleteKeyframe(activeClip, selectedId, frameInt)\n            scene.copy(clips = scene.clips.map { if (it.id == updated.id) updated else it })\n")
replace_between(VM, "    private fun recordAutoKeyframe(", "    private fun ensureActiveClip(",
'''    private fun recordAutoKeyframe(scene: StudioScene, nodeId: String, frame: Float): StudioScene {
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

''')
replace_between(VM, "        if (clip != null) {\n            AnimationEngine.applyClipAtFrame(state.scene, clip, clamped)", "    fun togglePlayback()",
'''        _uiState.update { current ->
            val active = getActiveClip(current.scene)
            current.copy(
                scene = if (active != null) AnimationEngine.applyClipAtFrame(current.scene, active, clamped) else current.scene,
                currentFrame = clamped,
                sceneVersion = current.sceneVersion + 1
            )
        }
    }

''')
edit(VM, "                        if (clip != null) {\n                            AnimationEngine.applyClipAtFrame(state.scene, clip, nextFrame)\n                        }\n",
     "                        setFrame(nextFrame)\n")
replace_between(VM, "                if (clip != null) {\n                    AnimationEngine.applyClipAtFrame(state.scene, clip, nextFrame)\n", "    private fun stopPlayback()",
'''                _uiState.update { current ->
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

''')

edit(VM, "    fun setFps(fps: Int) = setClipFps(fps)\n", '''    fun setFps(fps: Int) = setClipFps(fps)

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
''')
add_imports(VM,
    "com.logosforgestudios.romodel.engine.scene.Keyframe",
    "com.logosforgestudios.romodel.engine.scene.AnimationTrack")

write("ui/studio/RuTimeline.kt", """package com.logosforgestudios.romodel.ui.studio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.logosforgestudios.romodel.engine.scene.EasingType
import kotlin.math.roundToInt

private val EASINGS = listOf(
    EasingType.LINEAR to "خطي",
    EasingType.EASE_IN_OUT to "ناعم",
    EasingType.EASE_IN to "تسارع",
    EasingType.EASE_OUT to "تباطؤ",
    EasingType.STEP to "ثابت"
)

@Composable
private fun TlButton(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, color: Color = Ru.text) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Ru.blue else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun TlChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Ru.line.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Ru.text, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
internal fun RuTimeline(
    state: StudioUiState,
    viewModel: StudioViewModel,
    mode: Int,
    onMode: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clip = state.scene.clips.firstOrNull { it.id == state.scene.activeClipId } ?: state.scene.clips.firstOrNull()
    val fps = (clip?.fps ?: state.fps).coerceIn(1, 120)
    val total = ((clip?.durationSec ?: 4f) * fps).roundToInt().coerceAtLeast(1)
    val frame = state.currentFrame.roundToInt().coerceIn(0, total)
    val tracks = clip?.tracks.orEmpty()
    val keyFrames = tracks.flatMap { t -> t.keyframes.map { (it.timeSec * fps).roundToInt() } }.distinct().sorted()
    val rows: List<Pair<String?, String>> = listOf<Pair<String?, String>>(null to "الملخص") +
        state.scene.nodes
            .filter { node -> node.id == state.selectedNodeId || tracks.any { it.nodeId == node.id } }
            .map { it.id to it.name }

    var toolsOpen by remember { mutableStateOf(false) }
    var easingOpen by remember { mutableStateOf(false) }
    var durationText by remember { mutableStateOf<String?>(null) }

    RuLtr {
        RuPanel(modifier) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp)) {
                Row(modifier = Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("محرر التحريك", color = Ru.text, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                    Spacer(modifier = Modifier.weight(1f))
                    TlButton(Icons.Rounded.FiberManualRecord, "تسجيل تلقائي", { viewModel.toggleAutoKey() }, active = state.autoKey, color = Color(0xFFFF6B6B))
                    TlButton(Icons.Rounded.VerticalSplit, "تقسيم", { onMode(if (mode == 1) 0 else 1) }, active = mode == 1)
                    TlButton(if (mode == 2) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "ملء الشاشة", { onMode(if (mode == 2) 0 else 2) }, active = mode == 2)
                    TlButton(Icons.Rounded.Close, "إغلاق", onClose)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    TlButton(Icons.Rounded.SkipPrevious, "للبداية", { viewModel.setFrame(0f) })
                    TlButton(Icons.Rounded.FastRewind, "المفتاح السابق", { viewModel.setFrame((keyFrames.lastOrNull { it < frame } ?: 0).toFloat()) })
                    TlButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "تشغيل", { viewModel.togglePlay() }, active = state.isPlaying)
                    TlButton(Icons.Rounded.FastForward, "المفتاح التالي", { viewModel.setFrame((keyFrames.firstOrNull { it > frame } ?: total).toFloat()) })
                    TlButton(Icons.Rounded.SkipNext, "للنهاية", { viewModel.setFrame(total.toFloat()) })
                    TlButton(Icons.Rounded.Repeat, "تكرار", { viewModel.toggleClipLoop() }, active = clip?.loop != false)
                    TlChip(frame.toString() + " / " + total, { durationText = total.toString() })
                    TlChip(fps.toString() + " fps", { viewModel.setClipFps(if (fps == 24) 30 else if (fps == 30) 60 else 24) })
                    Box {
                        TlChip("نوع الحركة ▾", { easingOpen = true })
                        DropdownMenu(expanded = easingOpen, onDismissRequest = { easingOpen = false }) {
                            for ((easing, label) in EASINGS) {
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    easingOpen = false
                                    viewModel.setKeyEasing(easing)
                                })
                            }
                        }
                    }
                    Box {
                        TlChip("أدوات ▾", { toolsOpen = true })
                        DropdownMenu(expanded = toolsOpen, onDismissRequest = { toolsOpen = false }) {
                            val tools: List<Pair<String, () -> Unit>> = listOf(
                                "أسرع مرتين" to { viewModel.scaleClipTime(0.5f) },
                                "أبطأ مرتين" to { viewModel.scaleClipTime(2f) },
                                "عكس الحركة" to { viewModel.reverseClip() },
                                "حذف كل مفاتيح المجسم" to { viewModel.clearNodeKeys() }
                            )
                            for ((label, action) in tools) {
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    toolsOpen = false
                                    action()
                                })
                            }
                        }
                    }
                }

                TimeSheet(
                    rows = rows,
                    keys = rows.map { (id, _) ->
                        if (id == null) keyFrames
                        else tracks.filter { it.nodeId == id }.flatMap { t -> t.keyframes.map { (it.timeSec * fps).roundToInt() } }.distinct()
                    },
                    selectedId = state.selectedNodeId,
                    current = state.currentFrame,
                    total = total,
                    onSeek = { viewModel.setFrame(it.toFloat()) },
                    onSelect = { viewModel.selectNode(it) },
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 3.dp)
                )

                if (tracks.isEmpty()) {
                    Text(
                        "حدد مجسم واضغط «+ مفتاح»، ثم غيّر الوقت وحرّك المجسم واضغط «+ مفتاح» مرة ثانية",
                        color = Ru.text.copy(alpha = 0.65f),
                        fontSize = 10.sp,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    TlChip("+ مفتاح", { viewModel.insertKeyframe() })
                    TlChip("حذف مفتاح", { viewModel.deleteKeyframe() })
                    TlChip("نسخ", { viewModel.copyKeyframe() })
                    TlChip("لصق", { viewModel.pasteKeyframe() })
                    TlChip("تراجع", { viewModel.undo() })
                    TlChip("إعادة", { viewModel.redo() })
                }
            }
        }
    }

    val editing = durationText
    if (editing != null) {
        AlertDialog(
            onDismissRequest = { durationText = null },
            title = { Text("مدة التحريك") },
            text = {
                OutlinedTextField(
                    value = editing,
                    onValueChange = { durationText = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("عدد الإطارات") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val frames = editing.toIntOrNull()
                    if (frames != null && frames > 0) viewModel.setClipDuration(frames.toFloat() / fps)
                    durationText = null
                }) { Text("تأكيد") }
            },
            dismissButton = { TextButton(onClick = { durationText = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun TimeSheet(
    rows: List<Pair<String?, String>>,
    keys: List<List<Int>>,
    selectedId: String?,
    current: Float,
    total: Int,
    onSeek: (Int) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val seek by rememberUpdatedState(onSeek)
    val scrub = Modifier
        .pointerInput(total) {
            detectTapGestures { p -> seek(frameAt(p.x, size.width, total, 10.dp.toPx())) }
        }
        .pointerInput(total) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                seek(frameAt(change.position.x, size.width, total, 10.dp.toPx()))
            }
        }
    val paint = remember {
        android.graphics.Paint().apply {
            color = android.graphics.Color.rgb(170, 175, 185)
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
        }
    }
    val nameWidth = 96.dp
    val rowHeight = 24.dp

    Column(modifier) {
        Row(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            Spacer(modifier = Modifier.width(nameWidth))
            Canvas(modifier = Modifier.weight(1f).height(16.dp).then(scrub)) {
                val pad = 10.dp.toPx()
                val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                paint.textSize = 9.sp.toPx()
                val step = (total / 8).coerceAtLeast(1)
                for (f in 0..total step step) {
                    val x = pad + usable * f / total
                    drawIntoCanvas { it.nativeCanvas.drawText(f.toString(), x, size.height - 4.dp.toPx(), paint) }
                }
                val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
                drawLine(Ru.blue, Offset(x, size.height - 3.dp.toPx()), Offset(x, size.height), 4.dp.toPx())
            }
        }
        Row(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            Column(modifier = Modifier.width(nameWidth)) {
                for ((id, name) in rows) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .background(if (id != null && id == selectedId) Ru.blue.copy(alpha = 0.3f) else Color.Transparent)
                            .clickable(enabled = id != null) { if (id != null) onSelect(id) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(name, color = Ru.text, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Canvas(modifier = Modifier.weight(1f).height(rowHeight * rows.size).then(scrub)) {
                val pad = 10.dp.toPx()
                val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                val h = rowHeight.toPx()
                val r = 4.5.dp.toPx()
                val step = (total / 8).coerceAtLeast(1)
                for (i in rows.indices) {
                    if (i % 2 == 0) drawRect(Color.White.copy(alpha = 0.04f), Offset(0f, i * h), Size(size.width, h))
                }
                for (f in 0..total step step) {
                    val x = pad + usable * f / total
                    drawLine(Color.White.copy(alpha = 0.08f), Offset(x, 0f), Offset(x, size.height), 1f)
                }
                keys.forEachIndexed { i, frames ->
                    for (f in frames) {
                        val x = pad + usable * f.coerceIn(0, total) / total
                        val y = i * h + h / 2f
                        val diamond = Path().apply {
                            moveTo(x, y - r)
                            lineTo(x + r, y)
                            lineTo(x, y + r)
                            lineTo(x - r, y)
                            close()
                        }
                        drawPath(diamond, if (f == current.roundToInt()) Color.White else Color(0xFF9AA4B8))
                    }
                }
                val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
                drawLine(Ru.blue, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
        }
    }
}

private fun frameAt(x: Float, width: Int, total: Int, pad: Float): Int {
    val usable = (width - pad * 2f).coerceAtLeast(1f)
    return (((x - pad) / usable).coerceIn(0f, 1f) * total).roundToInt()
}
""")

replace_between(SCREEN,
    "        androidx.compose.animation.AnimatedVisibility(\n            visible = state.timelineExpanded,",
    "        // Explorer and properties float next to the side rail\n", "")
edit(SCREEN, "    var hideUi by remember { mutableStateOf(false) }\n",
     "    var hideUi by remember { mutableStateOf(false) }\n    var timelineMode by remember { mutableStateOf(0) }\n")
edit(SCREEN, "onTimeline = { viewModel.toggleTimeline() },",
'''onTimeline = {
                if (!state.timelineExpanded) {
                    showHierarchy = false
                    if (state.inspectorExpanded) viewModel.toggleInspector()
                }
                viewModel.toggleTimeline()
            },''')
edit(SCREEN, "        androidx.compose.animation.AnimatedVisibility(\n            visible = menuOpen,",
'''        // Animation editor: docked at the bottom, half screen, or full screen
        androidx.compose.animation.AnimatedVisibility(
            visible = state.timelineExpanded,
            enter = fadeIn(tween(200)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(160)) { it / 3 },
            modifier = Modifier
                .align(AbsoluteAlignment.BottomLeft)
                .absolutePadding(left = 6.dp, right = if (timelineMode == 0) 66.dp else 6.dp, bottom = 6.dp)
        ) {
            RuTimeline(
                state = state,
                viewModel = viewModel,
                mode = timelineMode,
                onMode = { timelineMode = it },
                onClose = { viewModel.toggleTimeline() },
                modifier = when (timelineMode) {
                    1 -> Modifier.fillMaxWidth(0.55f).fillMaxHeight()
                    2 -> Modifier.fillMaxSize()
                    else -> Modifier.fillMaxWidth().height(250.dp)
                }.padding(top = if (timelineMode == 0) 0.dp else 6.dp)
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = menuOpen,''')

print("features added")
