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
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import com.logosforgestudios.romodel.engine.scene.GizmoTool
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Undo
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

private val TL_BG = Color(0xFF0F1218)
private val TL_BOX = Color(0xFF1C2029)
private val TL_ROW = 24.dp

@Composable
private fun TlDivider() {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
}

@Composable
private fun TlMenu(label: String, items: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TlChip(label, { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((text, action) in items) {
                DropdownMenuItem(text = { Text(text) }, onClick = {
                    expanded = false
                    action()
                })
            }
        }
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
    val nodes = state.scene.nodes.filter { node -> node.id == state.selectedNodeId || tracks.any { it.nodeId == node.id } }
    val rows: List<Pair<String?, String>> = listOf<Pair<String?, String>>(null to "الملخص") + nodes.map { it.id to it.name }
    val keys = rows.map { (id, _) ->
        if (id == null) keyFrames
        else tracks.filter { it.nodeId == id }.flatMap { t -> t.keyframes.map { (it.timeSec * fps).roundToInt() } }.distinct()
    }
    var durationText by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    RuLtr {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .background(TL_BG)
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            // Title bar
            Row(
                modifier = Modifier.fillMaxWidth().height(38.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("محرر التحريك", color = Ru.text, fontSize = 13.sp, maxLines = 1)
                Spacer(modifier = Modifier.weight(1f))
                TlButton(Icons.Rounded.RotateRight, "تدوير", { viewModel.setGizmoTool(GizmoTool.ROTATE) }, active = state.gizmoTool == GizmoTool.ROTATE)
                TlButton(Icons.Rounded.OpenWith, "تحريك", { viewModel.setGizmoTool(GizmoTool.MOVE) }, active = state.gizmoTool == GizmoTool.MOVE)
                TlButton(Icons.Rounded.Undo, "تراجع", { viewModel.undo() })
                TlButton(Icons.Rounded.Redo, "إعادة", { viewModel.redo() })
                TlButton(Icons.Rounded.VerticalSplit, "تقسيم", { onMode(if (mode == 1) 0 else 1) }, active = mode == 1)
                TlButton(if (mode == 2) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "ملء الشاشة", { onMode(if (mode == 2) 0 else 2) }, active = mode == 2)
                TlButton(Icons.Rounded.Close, "إغلاق", onClose)
            }
            TlDivider()

            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // Left: transport and animated parts
                Column(modifier = Modifier.weight(0.47f).fillMaxHeight()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TlMenu("⋯", listOf<Pair<String, () -> Unit>>(
                            "تغيير المدة" to { durationText = total.toString() },
                            "أسرع مرتين" to { viewModel.scaleClipTime(0.5f) },
                            "أبطأ مرتين" to { viewModel.scaleClipTime(2f) },
                            "عكس الحركة" to { viewModel.reverseClip() }
                        ))
                        TlButton(Icons.Rounded.SkipPrevious, "للبداية", { viewModel.setFrame(0f) })
                        TlButton(Icons.Rounded.FastRewind, "المفتاح السابق", { viewModel.setFrame((keyFrames.lastOrNull { it < frame } ?: 0).toFloat()) })
                        TlButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "تشغيل", { viewModel.togglePlay() }, active = state.isPlaying)
                        TlButton(Icons.Rounded.FastForward, "المفتاح التالي", { viewModel.setFrame((keyFrames.firstOrNull { it > frame } ?: total).toFloat()) })
                        TlButton(Icons.Rounded.SkipNext, "للنهاية", { viewModel.setFrame(total.toFloat()) })
                        TlButton(Icons.Rounded.Repeat, "تكرار", { viewModel.toggleClipLoop() }, active = clip?.loop != false)
                        TlChip(frame.toString() + " / " + total, { durationText = total.toString() })
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().height(24.dp).background(TL_BOX).padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text("العناصر (" + nodes.size + ")", color = Ru.text.copy(alpha = 0.6f), fontSize = 11.sp)
                    }
                    Column(modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)) {
                        rows.forEachIndexed { index, (id, name) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(TL_ROW)
                                    .background(
                                        if (id != null && id == state.selectedNodeId) Ru.blue.copy(alpha = 0.28f)
                                        else if (index % 2 == 0) Color.White.copy(alpha = 0.04f) else Color.Transparent
                                    )
                                    .clickable(enabled = id != null) { if (id != null) viewModel.selectNode(id) }
                                    .padding(start = if (id == null) 8.dp else 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(name, color = Ru.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (id == null) {
                                    TlButton(Icons.Rounded.Add, "إضافة مفتاح", { viewModel.insertKeyframe() })
                                } else {
                                    TlMenu("⋯", listOf<Pair<String, () -> Unit>>(
                                        "إضافة مفتاح" to { viewModel.selectNode(id); viewModel.insertKeyframe() },
                                        "حذف المفتاح الحالي" to { viewModel.selectNode(id); viewModel.deleteKeyframe() },
                                        "حذف كل مفاتيحه" to { viewModel.selectNode(id); viewModel.clearNodeKeys() }
                                    ))
                                }
                            }
                        }
                        if (tracks.isEmpty()) {
                            Text(
                                "حدد مجسم واضغط +، غيّر الوقت، حرّك المجسم، واضغط + مرة ثانية",
                                color = Ru.text.copy(alpha = 0.6f),
                                fontSize = 10.sp,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TlChip("+ مفتاح", { viewModel.insertKeyframe() })
                        TlChip(fps.toString() + " fps", { viewModel.setClipFps(if (fps == 24) 30 else if (fps == 30) 60 else 24) })
                        TlChip(if (state.autoKey) "● تسجيل تلقائي" else "○ تسجيل تلقائي", { viewModel.toggleAutoKey() })
                    }
                }

                Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.14f)))

                // Right: dope sheet
                Column(modifier = Modifier.weight(0.53f).fillMaxHeight()) {
                    TimeSheet(
                        keys = keys,
                        current = state.currentFrame,
                        total = total,
                        fps = fps,
                        scroll = scroll,
                        onSeek = { viewModel.setFrame(it.toFloat()) },
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                    TlDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().height(35.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TlButton(Icons.Rounded.ChevronLeft, "إطار للخلف", { viewModel.setFrame((frame - 1).coerceAtLeast(0).toFloat()) })
                        TlButton(Icons.Rounded.ChevronRight, "إطار للأمام", { viewModel.setFrame((frame + 1).coerceAtMost(total).toFloat()) })
                        TlButton(Icons.Rounded.ContentCopy, "نسخ المفتاح", { viewModel.copyKeyframe() })
                        TlButton(Icons.Rounded.ContentPaste, "لصق المفتاح", { viewModel.pasteKeyframe() })
                        TlButton(Icons.Rounded.Delete, "حذف المفتاح", { viewModel.deleteKeyframe() })
                        TlMenu("نوع الحركة ▾", EASINGS.map { (easing, label) ->
                            label to { viewModel.setKeyEasing(easing) }
                        })
                    }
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
    keys: List<List<Int>>,
    current: Float,
    total: Int,
    fps: Int,
    scroll: ScrollState,
    onSeek: (Int) -> Unit,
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
            color = android.graphics.Color.rgb(190, 195, 205)
            textAlign = android.graphics.Paint.Align.LEFT
            isAntiAlias = true
        }
    }
    // Label every "nice" number of seconds, about eight labels across
    val seconds = total.toFloat() / fps
    val step = listOf(0.1f, 0.25f, 0.5f, 1f, 2f, 5f, 10f, 20f, 30f).firstOrNull { seconds / it <= 8f } ?: 60f
    val labels = (seconds / step + 0.001f).toInt()

    Column(modifier) {
        // The ruler lines up with the transport and header rows on the left
        Canvas(modifier = Modifier.fillMaxWidth().height(60.dp).then(scrub)) {
            val pad = 10.dp.toPx()
            val usable = (size.width - pad * 2f).coerceAtLeast(1f)
            paint.textSize = 11.sp.toPx()
            drawRect(Color(0xFF1C2029), Offset(0f, 36.dp.toPx()), Size(size.width, 24.dp.toPx()))
            for (i in 0..labels * 5) {
                val x = pad + usable * (i * step / 5f) / seconds
                val major = i % 5 == 0
                drawLine(Color.White.copy(alpha = 0.3f), Offset(x, size.height - (if (major) 12.dp else 5.dp).toPx()), Offset(x, size.height), 1f)
                if (major) {
                    val value = (i / 5) * step
                    val text = if (step < 1f) (Math.round(value * 100f) / 100f).toString() else value.toInt().toString()
                    drawIntoCanvas { it.nativeCanvas.drawText(text, x + 3.dp.toPx(), size.height - 8.dp.toPx(), paint) }
                }
            }
            val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
            drawCircle(Ru.blue, 5.dp.toPx(), Offset(x, 40.dp.toPx()))
            drawLine(Ru.blue, Offset(x, 40.dp.toPx()), Offset(x, size.height), 2.dp.toPx())
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val sheetHeight = maxOf(maxHeight, TL_ROW * keys.size)
            Box(modifier = Modifier.fillMaxSize().verticalScroll(scroll)) {
                Canvas(modifier = Modifier.fillMaxWidth().height(sheetHeight).then(scrub)) {
                    val pad = 10.dp.toPx()
                    val usable = (size.width - pad * 2f).coerceAtLeast(1f)
                    val h = TL_ROW.toPx()
                    val r = 5.dp.toPx()
                    var row = 0
                    while (row * h < size.height) {
                        if (row % 2 == 0) drawRect(Color.White.copy(alpha = 0.04f), Offset(0f, row * h), Size(size.width, h))
                        row++
                    }
                    for (i in 0..labels * 5) {
                        val x = pad + usable * (i * step / 5f) / seconds
                        drawLine(Color.White.copy(alpha = if (i % 5 == 0) 0.16f else 0.07f), Offset(x, 0f), Offset(x, size.height), 1f)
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
                            drawPath(diamond, if (f == current.roundToInt()) Color.White else Color(0xFF8D93A0))
                        }
                    }
                    val x = pad + usable * current.coerceIn(0f, total.toFloat()) / total
                    drawLine(Ru.blue, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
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
                    else -> Modifier.fillMaxWidth().fillMaxHeight(0.52f)
                }.padding(top = if (timelineMode == 0) 0.dp else 6.dp)
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = menuOpen,''')

import re
# 19. The user's R6 and R15 models replace the generated rig meshes
import base64, os
GEN = "engine/mesh/PrimitiveGenerator.kt"
os.makedirs(root + "../../../../resources/rigs", exist_ok=True)
for rig_name, rig_data in (("r6", """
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
UfX3Kqr+XkXV36uQv1fxf0ofMJE=
"""), ("r15", """
eNrtfQeYHcXR7YxEFBlExiQRhMk57e0hI0AEkcEimmQjQEhEkUQymJyRyCByFDnt9hAtojHGNsYY88hgTM5g8Dt1bvfozOy9q7uA
3+/3+2q+6To76unqUJ2mqvomSTJDMtmg3XfZLcG/bNqnnk74L33anXfC4vksXzxj1G0/z435nC8OMOoOe2sf4mXmf9Td3P8wxhl5
13ru3hcH5H23+NKoe75fjdjefXavkf4P335q1H08fgHi6755y70w9gJ/AdIDdd+8tQ/x+HHP82957uJze1/ScTEd8MuEbxb54s5i
/pHPLOYTZcikLFksy8lrn8dy9Zl2Q/fgFAuzXCusuq17H2W0NHdcMcumWOgl5v9Q8Jzm+PmY52Om3dCwixhxXIhj72bhXUszi2mC
VxZ5nTPqFeNbu9Qf7J7e9GXjW3tp6bndt5/cRb5TLbtoNsNcl5HvnGMvyPp3/pJ85/MHG3YRI44LcezdLLxraWYxTfDKIq+xs51g
fDvsnee+eIZ8ZzmgM+vzuzeMb22VIf/I8LfxrQ1+6ulszm1nNL61Lb/91LCLGHFcjIN3s/CupZmFNI1XFnkFvp3Ct0v4dgnfLuHb
JXy7hG+X8O0Svl3Cl7xCPXdJPXdJPXupZy/17KWevdSzl3r2Us9dUs/kFeTKi1x5kSsvcuVFrrzIlRe58iJXXuTKi1yRV+inXvqp
N/kPfdNbvwj90Vs/Cn3QW18L/Y449DXGCf3LS59imqEfkVcYK7z1rzCGMH4YH7z10zAmeOvLYRzw1t9D3ycO/Z1xQh/nu6Ff+zAu
ZYEXxy/g0aCuNvxKPh+BvM969BTEv7rmw9pDpw8lPvPd42tTLt6HGDLSpVjieHnXS5pe+NrfxPh/i0eM9+x9ygDS80EOjU/Exj/G
sXzFdy2/MU0rh5fxKubBWR5C3hzei3l2SC+WxWS/pljiOHnXaZoy5nsZ861didHO1t6Mg/b3MubzXcOQES9jvskNscmajPkmW8Qm
dzLmU+bicxnzKX8xHRnzjW8W+cqYb/nMYj7RH5h/9A/rJ8w/+o31H+YZ/cn6leWTfRH9zfLGvgjsIra+F+NYv43vIs0spGl9nrww
BthYQF4YG2yMIC+MGTZ2kJeNNxhTyMvGG2AXsY0vMY6NTeFdSzMLadq4lof2tfGOvDD+2ThovGxctPGRvPD/Nm6SF8ZRwy5ixHEx
jo2/8V0bl0OaHcKrJrxqwqsmvGrCqya8asKrJrxqwqsmdViTOnRSh07q0EkdOqlDJ3XopA5rUodOZMOJbDiRDSey4UQ2nMiGE9lw
IhtOZMNJP3LSj5z0HSf9xUkfcdIvnPQFJ/LvVOZl7PUyJnuZF7zMC17GZy9zhJex2st84WXc9jJ3eBnDvcwjXsZzL3OKl7Hdy/zi
ZZz3Mtd4mU+9zKde5tNc5tNc5tNc5tNc5lMv86mX+dTLmsHLmsHLmiGXNUMua4Zc1gy5rBm8rBm8rBm8rIu8rItyWRflsi7KZV2U
y7ool3VRLusiL+siL2s/L2u/XNZ+uaz9cln75bL2y2Xtl8vaz8vaz8v61sv61sv6Npf1bS7r21zWt7msb72sb72sb72s4b2s4b2s
4XNZw+eyhs9lDZ/LGt7LGt7LGt7LPsjLPsjL3sfLfsfLHsfLvsbLXsbL/sXLnsXm/TyuPQZ+9jAxqF/r9KHE02BeGzrwc8pq5y+P
8sNOXieP642Aud4IcWoWJ7zr7N2QprM0sTbI45pnmtDXELfro+v+yTRB/cz7jiEej7Iv+sElBa+AySvEqSFOfLdm74Y0naX5UMi/
rVuQJ2Lk0dIlRhpdZ+41kumDxvhdfWfeL+Ka4RCnZnHCu87eDWk6SxN5ymW9R4y6KTDybunmYc3W+ciFV7M/gkbcARrj2Hoqvuvs
3YiRZk141YRXTXjVhFeH8OoQXjXhVRNeNeUldViTOqxJHdakDmtShzWpw5rUYU3qsCZ16EQ2nMhGTWTDiWw4kQ0nsuFENmoiG05k
w4nMO5F5JzLvROadyLwTmXci805k3onMl/Ypun/RPIT52vplaS8T5m7ru6V9TZjH2b91jxPmdI4But8J8zuf694nzPVMp7oPinx1
TxTWAMyn7FOqe6KiHcOax8uax8uaJ5c1Ty5rnlzWPLmsebyseZhmZf9VyGpY13lZ13lZ1+WyrstlXZfLui6XdZ2XdZ2lWd3rFf0x
rF29rF1zWbvmsnbNZe2ay9o1l7VrLmtXplnZVxZjjvDtEr5dwrdL+HYJ3y7h2yV8u4RvdQ9bjKtSz17q2Us9e6lnL/XspZ691HOX
1HN1v1zMHSJXXuTKi1x5kSsvcuVFrrzIlRe5qu7Ni/lR+qmXvumlP3rpg176nZe+5qV/eelT1e8Axbpa19u6ltb1s66ZdZ2sa2Nd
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
PDw5AuERyZEIj8QIsBvuWRDOgl6zG+5FES4KSdsN9+oIV0fr7IZ7U4SbskTboUxHYWg8GtcxQMfiPgbXcUDH4z4O16+ATsD9K1wn
Av0a94m4TgI6GfdJuE4BOhX3KbhOAzod92m4zgA6CPcZuA4GOgZ8zsR1FnkcA3pWcjZ5HAd6dnIOefwK9JzkXPI4EfTc5DzyOAn0
vOR88jgF9PxkDHmcBjomGUseZ4CORY0djJTPTC7AdSF5nAV6YXIReZwNelFyMXmcA3pxcgl5nAt6SXIpeZwHemlyGXmcD3pZcjl5
jAG9PLmCPMaCXoF2OQQpX5CMw3UleVwIemVyFXlcBHpVcjV5XAx6dXINeVwCek1yLXlcCnptch15XAZ6XXI9eVwOen1yA3lcAXoD
Wv9QpDwuuRHXTeRxJehNyc3kcRXozckt5HE16C3JePK4BnR8cit5XAt6a3IbeVwHeltyO3lcD3p7cgd53AB6B2RsFFK+MbkT113k
cRPoXcnd5HEz6N3JPeRxC+g9yb3kMR703uQ+8rgV9L7kfvK4DfT+pJM8bgftTLrI4w7QLkjyYUj5zsTjysnjLtA8eYA87gZ9IHmQ
PO4BfTB5iDzuBX0oeZg87gN9OHmEPO4HfSR5lDw6QR9NfkMeXaC/QX85HCn7ZAKux8gjB30seZw8HgB9PHmCPB4EfSJ5kjweAn0y
eYo8HgZ9KnmaPB4BfTr5LXk8Cvrb5Bny+A3oM+iVRyDlCVgFpJj9jcdjXBpMRh6Pg9pawHg8AWprAePxJKitBYzHU6C2FjAeT4Pa
WsB4/BbU1gLG4xlQWwscmfwueTb5Pa7ngP6A+zlcfwT6E+4/4noe6M+4n8f1AtBfcL+A60Wgv+J+EddLQH/D/RKul4H+D+6Xcb0C
tA/uV3DtC/Qc+LyK6zXyeA70teR18vgj6OvJG+TxPOgbyZvk8QLom8lb5PEi6FvJ2+TxEujbyTvk8TLoO8nfyeMV0L9jzNwXKb+a
vIvrH+TxGug/kvfI43XQ95L3yeMN0PeTD8jjTdAPkg/J4y3QD5OPyONt0I+Sj8njHdCPk0/I4++gn2Bk3g8pv5t8iusz8vgH6GfJ
5+TxHujnyRfk8T7oF8mX5PEB6JfJV+TxIehXydfk8RHo18k35PEx6DfJP8njE9B/YvwfjpQ/Tb7F9R15fAb6XfIv8vgc9F8QGuPx
hYlPmpLHl6n960MeX6V9cPUlj6/TvrgmI49v0slwTU4e/0wnBxoB9F3ybToFrinJ47t0SlxTkce/0qlwTW08cE+Nq5/xwN0P1zTG
A/c0uKY1HrinxTWd8cA9Ha7pjQf+mj6dHnPZCKQ8RToDrhmNB+4Zcc1EHlOBzpTOTB5Tg86czkIe/UBnSfuTxzSg/dNZyWNa0FnT
2chjOtDZ0tmNB/6aPZ0dM+ZIpDxDOgeuOcljRtA507nIYybQudK5yWNm0LnTechjFtB50p+QR3/Qn6TzksesoPOm85HHbKDzpfMb
D/w1fzo/5uUDkPIcmC1HJ0eRx5yYLTFnksdcmC0xZ5LH3JgtMWeSxzyYLTFnksdPMFtiziSPeTFbYs4kj/kwW2LONB64T+eceSB6
17PpArgWZD/7fbogrgHsB6+mA3AtRDl9N10I18KUo0/ThXEtYu2MexFci7IdpgBdNB3IepoBdGC6mJUDfy2WLoYZeTRSXiD9Ka7F
jQfuxXEtYTxwL4FrSeOBe0lcSxkP3EvhWpo8FgFdOl2GPBYFXSZdljwGgi6bLmc88Ndy6XKYkY9Gyj9Nl8e1AnksDrpCuiJ5LAG6
YroSeSwJulK6MnksBbpyugp5LA26SroqeSwDumq6GnksC7paurrxwF+rp6tjRj4TKS+fduCqkccKoLXUkceKoC7NyGMl0CxdgzxW
Bl0jXZM8VgFdM12LPFYFXStdmzxWA107Xcd44K910nUwI1+AlDvSdXGtRx410PXS9cnDga6fDiKPDHRQugF5rAG6QboheawJumG6
EXmsBbpROpg81gYdnG5sPPDXxunGmJHHIeV1001wbUoe64Fumm5GHuuDbpYOIY9BoEPSzcljA9DN0y3IY0PQLdItyWMj0C3Trchj
MOhW6dbGA39tnW6NGflGpLxJug2ubcljU9Bt0+3IYzPQ7dLtyWMI6Pbpz8hjc9CfpUPJYwvQoekO5LEl6A7pjuSxFeiO6U7GA3/t
lO6EGflOpLxNujOuXchjW9Bd0l3JYzvQXdOfk8f2oD9PdyOPn4Hulu5OHkNBd0/3II8dQPdI9ySPHUH3TPcyHvhrr3QvzMgeKe/M
vcNm5LEL9yzrkceu3Ct1kMfPuUdbjjx2495wIHnszj3pvOSxB/fC/cljT+7B+xgP3Lb3T4F+kf4y3RvXMKB9cA/DtS/Qfrj3xTUc
aH/cw3GNABqJewSuA4AOxH0AroOADsZ9EK5DgA7FfQiuUUCH4R6F63CgYeBzBK4jyWMY6JHpUeSxL+hR6WjyGA46Oj2aPEaAHp0e
Qx4HgB6THkseB4Eemx5HHoeAHpceTx6jQI9PfwV0JPicgOtE8jgS9MT01+RxFOiv05PIYzToSenJ5HE06MnpKeRxDOgp6ankcSzo
qelp5HEc6Gnp6eRxPOjp6RlAJ4LPmbjOIo8TQc9KzyaPX4OenZ5DHieBnpOeSx4ng56bnkcep4Cel55PHqeCnp+OIY/TQMekY8nj
dNCx6QVAZ4HPhbguIo+zQC9KLyaPs0EvTi8hj3NAL0kvJY9zQS9NLyOP80AvSy8nj/NBL0+vII8xoFek48hjLOi49Eqgi8DnKlxX
k8dFoFen15DHxaDXpNeSxyWg16bXkceloNel15PHZaDXpzeQx+WgN6Q3kscVoDemN5HHONCb0puBrgafW3CNJ4+rQcent5LHNaC3
preRx7Wgt6W3k8d1oLend5DH9aB3pHeSxw2gd6Z3kceNoHeld5PHTaB3p/cAjQefe3HdRx7jQe9L7yePW0HvTzvJ4zbQzrSLPG4H
7Uo9edwB6tOcPO4EzdMHyOMu0AfSB8njbtAH04eA7gOfh3E9Qh73gT6SPkoe94M+mv6GPDpBf5NOII8u0AnpY+ThQR9LHyePHPTx
9AnyeAD0ifRJ8ngQ9Mn0qfShZLrNf7HnXgdsNXz47iPWHLEP1ccwTw3f/O71L922ZNY3mN3Y50Bge+bfHjE+M5fOx+/b0W5ieyZx
nLzrJI6TdzWO8tI09d2YB3vPfzDXZcSg/gW4nyKOA415s/dimpmkafydvJtJmk7edZKmk3T03VIcSV/rKuLV17nw6pg3xZavUrkk
D5m8W6pbrUNJs1lZSm1XqXN/Q59pY/sa5v8LdhJH2ytrJg9axth2TzxwbFH/hrWNpH1L7ajtpeWN8StlL+pfnjuJ7yqypG2nclJq
a3m3lJ8Xr3rNP3bHqu5TuKe/i8/lj17+pHstyCLqirIR6o3p/AUm0Rb3mZdXd9/str1/CGbhz8HN7G2oHt5FfPwd65xt9+ezD8yn
htn2+adu5r7YaIJ/dePn3B14/61hJ+eTvbS0OxXuBX+9caq8P57N/8hFDmoZuhkcO/N+7u9Hfp1Pd+Ze5qLg/jTZnDlobXak8/m6
V+TmOmJuIm/svJaZv/P5JzBbmOqOVenWJm2tcuIquIjzuzd2zmd8Y2e29Z9gKh54eUnfo4zGl3E+gRl74FWSVe1TUoelOtE4lfYq
6lnrX/LG8oY8aHlL9SB1RfP10L4e9Rnb17/1wSWxvfzziBfa1EseaHIf2tdLfvwXv30htqN/E2qX0I4e7RLbzlseQrtzvAvt6D9/
7I7Ydv4v5sZQb/dSPUvdalvkUoel/EgdVuPEetZxqTqmxfEh4toMQxfLK+OVjifx3axBnPhuzENpPJT6LOVT61PrUOuqibypXJVk
TPum9jvtX9qPtO80kXOtH9b//bttzzgqYyJLpbFCxpmSjImc6FihsqHjg8pDaUzQvlPtF7G/SJ61vUpzq6ZTwUUcHR+0byrWPij1
2Sw/Wp95P6guTZ0J2grOeompDrU0tulXawVHXpnw/T44+zdjy2sWyvdDcPYj4aYq6yY46yX+X2E+b+0n8tYTzmBG0WVmG8uMe74l
vAb6qh31MzveNXzJPZt3w+oyZeYNeOZOH7pYKQ7dUuEuYi4s68PUYN57NqfLjj6nG/7YCzrsueF5Bn7eGXF8DpOMHONNZwWrOUQr
mCaZhpG3HrH1CRwZprhUXsVab83iNIuv2ExNvn5lkJW5JbxAMJ+2owXMJNXqHPXbEoYZj58cdW+mt82wxbf6tvirgSfaxV0SMJ5Z
W5eeW5sifzTRjdjaUJ+H9u2weo3tG3F83iw/6q7R7LniFmXi+/a/ntI0c6nRPT03Myf0S29rHjOJgqmPt7KPemWQR110DZjogjap
/MQ0S1jSz2L6JjMhfZqFmXuu8TRz4BYwvwvYMQ7RnL0FPFrym6+L9hoQ3GIUj4QJIOSnGza5wfxUxTFNG0+YN8hNK7ian1Zwszw0
w70Zi2BJdX0wp0poUGUGVFNQfToljab6UWU6DQ2lpqea1AyZzDxqOtzT0zSiP8L+NFky86TZaJg0F02P5qLR0dw0aZob9zw0MFoQ
4YI0I5o/GBMtTIOhgQgH0kTIzIF+SkOgpWjqsyzC5YCXoXnPCvjbDHqWpfnOKjQFWpYmO2aoszL+XpXvrA66LI2CVsR7y+B/lsfd
gaer0yxoNRr5rIywg2ZAjuY6joY6a9EUZy0a4Zh5jhn5rA1Tm7VBN0C4AQ111qOZz3owtTGjHDPnGQTzmkH428x5NoR5jRnfmAnP
YJiGmPHNprg2xifxTWhmMwTh5rg3o5nN5jSrMROaLWk8Y4YydTOcbREOBd2BRjY70LxmFxrQ7IK7bjyzJ0IznDGzmd1pMDMMoRnL
7A1qhjJ7QzW6N+j+CPfH/+yNp8Px/8OgyByGJyMRQs2IJyOgAjwA4YE0pDkIoanOzJDmYFwHwjTDzGkORXgojUIOgVGDGeGYAc2+
NJ05HCo8M6Q5CrhuCnMMFHlH0/jFjFssNHMYM245lkYux9LE5Vio6U5DaCYux9I85gQaypxI8xYLzVjGzE1ODMYsZmJyIo1LTqRZ
yYkwIDHzlLE0GrmYZiEX0yDkctDL8PcVUCxdgvtSIDP2uAK3GZmYgceVuK+iwci1NOa4AeENNAsx84ybaJhxK00vbqXRxW0047gN
9+00r7gT4Z0wp6h/zhy838ETP2fCAz/0vi/9e9hO7zns5LhtdcdhCxE+iRnOwzaFcd4//1SnWOJk8q6TNPVdTVPf1TRLedB07PPF
XiPGc1sT4tiWS3lpHjKNI+/6JnkrlUvilN4VzC0dPn3EsvMzSPjEmE+BkwrCZzbi8PkzxvHyrpc4Xt7VOMpL0yy9G+IwL7YFBI6f
gS1O/HxILPmJn1f5PHxejc+dpOMkHSfxS3EkD0546buluqqUsZEsNZVJeVfr1r03/dY8VakiD93kzeLYaVHh3fuDXBVtpG0RsMZp
Vm/Fp+KQppN3VTZK9SzpeMmblrfcLyaWsSRLzfpXA1nKpA4zkcP4SThij08pWd9zj+Ynk3fwSeXLP3zHz2+Wd3yC4Oc6y/PHS04f
P7dkeJcnQ+HTkfvHVMvysxM+CbvvDnqczy0NOxXDPk29hlOw7PSYpza4j5947v7tC84f9Lj//b5jKF/26cc+I19wqbe0/Kc4FeZ8
bK3sM9DvP7reXYKTUf/53pnsm8fVP4XEunIiMyzjt/By+GiRd+wUJCd5c1IuJ+Vykk+n70qdOCmXk3pwUi4nZXFSRiflclIWJ2V0
Ui4nZcmkjE7qvFn8Ut+UPltKR9+txImyWpJ/HWd6qH+Vt6ItHl95MGXsCXiWqrzpeKX9IsS/P6iJGvWpYmx8ZI6zdZws5BlqltLY
pWOa5kH7Pj411vHKg2Ocar+ujsOleTP0ZR1ztG/y1Lh/Hf4+07F+jf8nFnnTvlOSN5VJeZefamOa2u+0bwrfkvxo+pJOqb9Iv4jy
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
PNzQ8h2xfbpD2Y1PCWt8wZaHLObf6grbP6r/9HkLcYxXFnnZgW3r19Nu6bngRH7YoFWcYztsn19bwfHQV9ZnA9xZwdwK2mfguHW0
z8Cot244xKGKAJ8cKScNcEcFM2/84dv62JfL54ASDnGy8CmYPBXbvWP4dBBwlJMMlq7ka/1qaDjcT3CMo+XNJq8fPkhL+fBD0SUs
caqql0456F1xRwNM69v4gwnY2jfEIQ4PHRxVlxGzYLU4HQMaHK6J5y4+N1xP54EfbYte35rPEbbncWset+VxS26WowOD9eiSsg23
LfhyYRset+Bx+52JtWfcbttBaoO42e7tNnsot8BDaaVZt9DcmVtmPd5sL26R9wrbZDvGzDbIw7gZHo5rGLfJtvndnweY2SEzB3JD
fBCPLxuBeyS3ySPDBthi2WFmB3FLfBCfHsQN8rSDd9+j7VPd9qlu+1S3farbPtVtn+q2T3Xbp7rtU932qW77VLd9qts+1W2f6rZP
ddunuu1T3fapbvtUt32q//N9qvk1s+1S3XapbrtUt12q2y7VbZfqtkt126W67VLddqluu1S3XarbLtVtl+q2S3XbpbrtUt12qW67
VLddqtsu1W2X6rZLdduluu1S3XapbrtU/wCX6qlM69b2qG57VLc9qtse1W2P6rZHddujuu1R3faobntUtz2q2x7V/3Ue1f1of7jl
fiNG7scvVvtdfFtotjNMJpyN42++c2jE/vWXljbs1738ScUxToGH77qJYc4ZwPZuFuSsSDPEycNzTbPgFd7l+k7SzIRXJmlmwiuT
NDNJsxRf0zlkxl0Z/+PxC2SSt0zzgDhMx+IorqRf8JU0S3VSqiuMvah399LSc5fqJDynlYHWjz7Xdxu0hdZnrPOiLfCuWwwWVuHd
iXVef15Pv0n9G//AN6uUpXi3IjMT8zCRb0yHFhla59oWirVu9V1tU8tXTF/lQcsS4vBdbUd9rm1aiaN8VcYKWdL60TQ1bxU5rMp8
7DtFnVdwNU4ufa2b3FbkWfvmRDxRljT/JTlpUJ+Z1GeMP1E+u/PNRX60TqIMxDznJawyOTGf99v+IYxZ1Txr+hFbfEtndEX+q/mv
tlchz/Z3HA8tTfP1rOStVFeIU4x78d1SnEp/KdKsv1u0Y0inm/yENEvPqzIc0mwUv6jzyMvk3OLH8S1iTUfrpEkdap7zBljLVe2P
jepT285oU76V9qKWMWiW7F9nA1zEgRaPcmT+f63gXvjbGM7k3Zaw5LOKY55LWHn9G7DtyWxvZGvMpvjNumYq7wFTi4q9Hes/4I4m
2OJ421dg3e1svxix7Rf1+QTUl/mANcO2N8Jeh2XCOrsZjlYdnWLtobijgm3vZWW3tXs3vEawDq/iRvFvh+UArGIc9l1N8UPII8rr
q7gLdY+9Eb+htBDH9i+2j6EsNcAdVRz2Fp2CO5rgqL2N2uKS5rgJ7hwgexPBHT1g2wvanrCzCa7Gsb2U7YkVdzTBMZ1c0swlzUbY
9nZmaaS4swdcLZOOUx0DGmvSOyv7qkLzrpYDop2tavDz8I2Ic18r2G7zTZy3/h2xITYLOJMV/N0M8/uKWUj0gE3znMfvY61g66vG
3/bfPwB/L798sUxpCX9/q8ln/h/tjxes7JEXr/hVLita6p72x2vJHnm9sE/eiF6O9X3ypvRq3KzwY9w87JNtj7x12CfbHnn7sE+2
PfKOhR9jXbtc1yzvRu3y7mG3vBeo7Zb3BN6TGuX6vnkYd87Dw275AO6QD+ZOeBS0wYcWGuGJ3oemCY4+haYHPoGeiCdTB3wKtb+n
4C/zPzwFYT+eRVbsnrNBd6waGnEQv6Qut+8YruYCjqu/bB34QYTVn+G40imel+LvuonhuHoyHHfMRfqSTibv2moopplJOvF5XOEW
cfRdSb8UX59jhUgcdswxb6X4EqdaJ7nFERxX1kXZ9TnSN6z1kEk9aHyt87iaLuotpBNXoDHNTHiV6kHrrVI/Gj/yrdYPn4f6Ub5F
XWkdKtZ0NH1JsyxLks8GbR1Xx0W7VOpkIhZZkndt1W04rr4bybCmX5Xbop4rWPMc6yev4KKuNJ+YqczOM2kV2/sygzXEtrKTGawR
tlnL4mY9YJupsviltBVsu2jjY7PTD8C9PUniP3XH07LN2L95x9PN3rAV3MButUf8A+zkentKRO9OfcBc2n31EVcecdVhJz3EVccs
csLDnAjnLFYbc8uKYz75Kj9AVh2Lyspj8Sarj+VlBbJyaRXSgXVIB/7KaC1Xq1jL2ZpkHa5L6r9jzml78O57juYxIKduVi92Orl/
ccFn/evb/8S9c8gf6ZRkhtnRcRuYDpXm7GoqfnPIMgynIXf7XevZu7k5cz1w7Mw0KbD4loY5aOH/6FBp+Msh/3BXY2uKd/Np4Vh3
DLbW9u5Mi7zjToGzLeLkUw472Y0YvwDjzDx+ATrqWpw54JhnTg0WZzo4KaVTLOztmMVZsyP4KcyOLZv7qteIceRcPsPFt/GzieQh
k7w5KZeTcjkpl5M8O8mzk3w6yaeTvDnJm5P8ZOHIJ4tPPH1wHDOn1v7fflpgHLXmZoNTl+HJ8AzOvzRfMAczMwmwfFuew5GU5iDA
I/Ds+XWH/NEcefn8ShxfaA5e9nwTmB5EB1vD0QmxQZ1wUrOj58xBz7DVbThwIObTSz695JPxrYzn1481jGXMpez8JBCPApSy0JkN
ded+h4lQyuWlXIxzEw5EgCNmLmX0UkbGAY7HJsby+koZo5yX5Fbaixht6qO8oa09ylCSvSAPPsot5MSbbJtMQm69ya3Kp8nYd1+9
6MfjU22Qf3/yb66NfcSOdGIcHGHpn8FnDPavLb70+JTBOFh4+fzw92NZSK3/mjlSNCmz5/GQCpTdS3lzqZPiEAPUpw/HF9rzPPR9
q3Nzdo/17GM9mzmQtJfHMYixvXxoL5MHL/LggzxYu/vQ7iY/frZwOIIdJwh5i3Lire+rvIkcqlw5qVsnde6kvUr9UercSXs5aWvt
s07ay0lbO2kXJ+3lpB2dtIuT9nLSjk7aJZN2yaQdnbSjkzbKpF2ctJeTNnXSXpm0kZO2c9JecZyxNnLSdk7aK5M2ctJ2Oo6Vxjdp
Oydji5OxQse6bmNgHBsr6cSxQsdDJ+ODjodOxgQdD52MA6V5QZ/L/FiaL2TuK80dMq+V5g6Zy0pzh8pwRVaLebmCC76Kde5WrPnR
OVfzo/NstU8FrPNFxIXDOOpTMeu7Mv/GsVrnLJ3Xms2PKm8qnyrP2hea9iPtd9pPtV/rvK9zvc7vOj7IuKFzTS51kktd6Vyj85fO
dzo/VufN6nzqZT71IX6sEx23dcwvzRE6p+gcpPOazoNS9pbWe7qu0zqsrjEUxzGhiuM6pIKLcUCwrhN0TNC1gY4J2l9KfV/n7iqO
c43O9Tq/6Pyu84XO6TpHCNb5WucInaN1LtB53FXn9DjOC9Z5Wcd5nYt1bPfVMTzOxdjQ8ejCZeqmfC1hMw1boO7Yq1idQ5vFodrI
PqEbTuqmet2eYzNrDrE9YnOAvafulNoIZ5LnHnHIW0845jOTfGaSn25Y8lDg4GTbI7YNuannxiJ/PeFoplfBTvKsmM65VSffJnWS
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
LyRL336R0spsfK3OTL2vbWfx8SuZPv6mQahPbWsvZfdSFi9l9FJ2L3Xipa50zM8r81EsY2kel3rwUj9e6s1LfXopu5eyeym7l/KW
ZEZlSeVc5M2J/JTkvCr/sW61PkXGSn1BZUz7gowhpbFL1yS6VpE8R5nhmKzlFZxLnFJ5pb93S0fGkIi7paNjReDVLZ3YRoK7pRNl
UsaQbunoeBhwt3TkXZ0XdO0U4+s4o/2u2r+KsUvHNx27RG6r/bpaXify32zdxXGvMl807DvN+ku1zuPcoWXRPl7FcaxTrOOAjm/N
1u067mmf1XFJ+2ml75Swjv+KY9+s4tivK7jojzr+V8f8OHdrf9T5vYKLvqnr+ep58/Zp1WzpW30ez6dvFYd0uuFKmpnwzYTvJJ83
wyF+Ls/z7/M8phlO2OGn/fDLwcVZ7Pa8Ce6s4vBu6bl9PlcscXJ5txHuqGLJWy557pDfBFDcOQk8KU/giLvCKVqW/x8LVz/7d1Mx
VNQN8d2OHnBN0m+GG52Pr2d763NTW7SCO+UM8t7mWXGjPFRxZzj7ml6xEcvzqkqlKPuA1nBRJ+PKuJnqp6df3bUTkeJZ8g1/JfYH
4ph+gYMJQ7fn3xOb75O7eRI4nG/fCHcFTBWveegqxil5Lv7Cr+BM0ukRhzz0hCOvElZeFb7N2qsoVzxFsEl5C9ykrnpVDwHnreKQ
/zzknzio6Gk6JvWQSz00fTfgVjyoNX3Lu5e2KHCl7fg81GdXpX1zyX9DLLKah9+ziWUp4V7+kntP6cQy9oRjuXrEPchSVy9ku4Rj
3Vbq83vJf5SZBn2hhCtnyDfCeQu4+G2EHnDeAi74jmuO8xZwJnNOM9zKfJXJ72H0ZHZRjdPZAE8qP/HEyphms7Lr73M0U5drHC1X
zE8VR76Tqttqmr1Vy3e0cKKIPu/RP9N+kfyzMqYshhMQOwTHOE7i94T13c5qOmK+priROUZnDyerTOokFtgbDC6ZHvSh8UEf3H2D
v+cUNDWonzVRNzFo5cSJuunAbMF8oHe/mdD9172XkpMa6z6gdVV/3Qd01SanNdrpE2vj3pq/w22qe1PSx99GqKviN5Nf1a4r0U2p
vk04q/FnxTkUUU1eP6vx51SN1xXjuxfK8b0RxjMbo/JbT2q08yfsrMb9eWqjnUQxIqi57USKg4Niu67AjudSHIbwMGBTVR8VfrPg
WIT138k2tfVxQXF9XLczK05AeAJ/t8BOrTg1nFoRf8PgtPArBmeGXzI4D+jcoLQ2NfVZuM/mrxJcwN8nOIdqa0Omzjbl9blUV5+L
+zyGF4NeyF8rGAOF9VikchnQZcD2SwaXF79fcFn4Ze1xfGJK7frva9d/y+Dq4vcMrkZ4NZXa1wQ19rUIr4UK+Voqs6/Fbf97I9Xb
pvg2Bff1VHJfj/sGhreD3srf4b4DSm77Ne7bw29y228i3M3fQriHv8h9F8N7+RsJ9rsI9/MXEe7nryLYLyLcj/B+/kLCg1Brd+Lu
opL7EYSP8FcSTLX9MO5H+DsJE4Ki+3H5hYT46wimtv4jfwHhz/wNhPjLB/FXD15DWP/Vg9eogH6VqufXqHR+Deh1hKZ+fg3/9y7C
v0P9/BqQqqA/An4PaucPQD/G/Qmu96mCfh+K588Qmur5fSqf30fsr6hy/opq52+phDal89dUOX9rSmdQqKOhdf5nVe2Mq286OcLJ
0ynSKdOp0qkRTp32S6cBnhLhtKD98GQ6hNOl0+OaLp0B4QzpjLhmSGdCOFM6M65Z0v4I+6ez1n8hPTprJ8FZe/QPdtbGF/D/lc7a
+HLddtZuO2u3nbXbztptZ+22s3avnLUxd7SdtdvO2m1n7bazdttZu+2s3XbWbjtrt521287aP9RZ235Zu5GztjxvO2u3nbXbztpt
Z+22s3bbWbvtrN121m47a7edtdvO2m1n7f8KZ21quKOv9ui2r/aP6qvdqu91b327/xt8tXvjJ92qP3dL/tk/gs93U7/qVn2sm/lG
N/Wl/vF9plvy4e6FL3irfuptX+22r3bbV7vtq9321W77ard9tdu+2m1f7f//fbVb9b3urW/3f4Ovdit+0t/Xt7tH/+Ze+nw386tW
H7pe+1gPaODfXPH//nf7TLfkw92in11v/NTbvtptX+22r3bbV7vtq9321W77ard9tdu+2j/AV3sV6vDren31087EV3sd6N7XpT5+
cPDVHkRt/cbUwm9KHXzdU3tI8NbeOujRtw++2qYx36Htq9321W77av8P+GpPzWPH19tvvwNsoOqC40cYrXfx/2fNX9cG1B0yDdMo
OzqwAvvXX1rasMUxnEX8xs5rZTEOMB0Cw7uGNc2aqfbeeG1L5aVpMr45DyGOpl9KB04sht0n+OwOpzhiczICNr7E5uhi2OIoDuXK
Yn4G1J2ZNU33wcW3xfixXE7yY9jiFPFD3rJQ3pi+ptMofi7xq3VebQurN+NbKrvmX+NonWi5Qt0y/5pnzZvgUnnlXW3rqgzE+Fpv
pXaRvGm7q4ypnKg8dJOlCs6kDru1hZRX09c8lOpN6rNadi1jST5DPkttIXmryklMc3V7f46zD+Rn3/Pwedjq6gqo3wL2V27/E386
HKwqmHGqbVrJQzU/sU6qbaSyGuvQS/yYThFf6rZZ3282hpTkQfuj9FN++sOnxnzgZw8T26fDRjjEyaaFQ509h+E6sX1ubYRDHG6X
bWtpeboW7+MzoxmTKmbZLM48Az83FZZ9avXPvnt8gRHHPuFy2bc+0rU0kZ9scSyZFWucXsY3/gW2/7fP1FbeUA/EGkefa3yNI5jb
l/jptgWchzrJUCeKffgsbWqZVp7bUp04bqNRn1QJ6vMW4ljaVsb4iTyTz+iZfAq3OPETdhY/YRuGTCjulDhxO9PIGJl1YluXD8c9
3w3HT9gtYKoA1q0bLvsJeAbVlfGNmHmTOCzzhrX9uVWBLJoRtMWJmGWXOGp4HvPpJM+Gu8UJC4Jim1txOrDtlG2rFBeG8+aoEbfC
wcDcX4L8jAwG5YJrp8O5KH6engTubIJ7G7+36YSt8n3dDMmnQFjfyk3NTVx9+2Zbt+nD9q1sAD5H2Lz1vG2LW7a4XWu0VVtOtmsr
hS2bmV+vJls2J8drrcVtW32rth43axty81Y3ot6QG7eNQG37tlEwpd4oHLg1GHc0qd4c/7cxwo1pWr1JcRiXbe+2oOH0tvh7C272
tqD59HaMsQ03ftsgRjyua2se2LU1N4NbI/YOuHfEbVvCbXHvyO3iTslUZnTZXqm2V6rtlWp7pdpeqbZXqu2Vanul2l6ptleq/2kr
1f8LbruiBw==
""")):
    with open(root + "../../../../resources/rigs/" + rig_name + ".bin", "wb") as f:
        f.write(base64.b64decode(rig_data))

write("engine/mesh/RigModels.kt", """package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import java.io.DataInputStream
import java.util.zip.InflaterInputStream

/** Body parts of the bundled character models, measured in studs around each part's centre. */
internal object RigModels {

    class Part(val offset: Vec3, private val positions: FloatArray, private val normals: FloatArray, private val indices: IntArray) {
        fun mesh(stud: Float): MeshData = MeshData(
            vertices = FloatArray(positions.size) { positions[it] * stud },
            normals = normals.copyOf(),
            uvs = FloatArray(positions.size / 3 * 2),
            indices = indices.copyOf()
        )
    }

    private val r6 by lazy { load("r6") }
    private val r15 by lazy { load("r15") }

    fun r6(name: String): Part = r6.getValue(name)

    fun r15(name: String): Part = r15.getValue(name)

    private fun load(rig: String): Map<String, Part> {
        val stream = checkNotNull(RigModels::class.java.getResourceAsStream("/rigs/" + rig + ".bin"))
        return DataInputStream(InflaterInputStream(stream).buffered()).use { input ->
            val parts = HashMap<String, Part>()
            repeat(input.readInt()) {
                val name = input.readUTF()
                val offset = Vec3(input.readFloat(), input.readFloat(), input.readFloat())
                val count = input.readInt()
                val positions = FloatArray(count * 3) { input.readFloat() }
                val normals = FloatArray(count * 3) { input.readFloat() }
                val indices = IntArray(input.readInt()) { input.readUnsignedShort() }
                parts[name] = Part(offset, positions, normals, indices)
            }
            parts
        }
    }
}
""")

def gen_sub(start, stop, changes):
    with open(root + GEN, encoding="utf-8") as f:
        text = f.read()
    a = text.index(start)
    b = text.index(stop, a) if stop else len(text)
    body = text[a:b]
    for old, new, count in changes:
        assert body.count(old) == count, "rig patch: " + old
        body = body.replace(old, new)
    with open(root + GEN, "w", encoding="utf-8") as f:
        f.write(text[:a] + body + text[b:])

LIGHT = 'MaterialData(name = %s, baseColor = floatArrayOf(0.80f, 0.80f, 0.82f, 1.0f), roughness = 0.6f, metallic = 0.0f)'

gen_sub("fun createR6RigNodes(", "fun createR15RigNodes(", [
    ("createBeveledBox(sizeStuds.x * stud, sizeStuds.y * stud, sizeStuds.z * stud, bevel = 0.028f * stud)",
     "RigModels.r6(partName).mesh(stud)", 1),
    ("transform = Transform(position = localOffset),",
     "transform = Transform(position = RigModels.r6(partName).offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),", 1),
    ("createR6HeadMesh(diameter = 1.25f * stud, height = 1.2f * stud, segments = 24),", 'RigModels.r6("Head").mesh(stud),', 1),
    ("transform = Transform(position = Vec3(0f, 0.6f * stud, 0f)),",
     'transform = Transform(position = RigModels.r6("Head").offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),', 1),
    ('torsoMaterial("R6_Torso")', LIGHT % '"R6_Torso"', 1),
    ('skinMaterial("R6_Head")', LIGHT % '"R6_Head"', 1),
    ('skinMaterial("R6_RightArm")', LIGHT % '"R6_RightArm"', 1),
    ('skinMaterial("R6_LeftArm")', LIGHT % '"R6_LeftArm"', 1),
    ('legMaterial("R6_RightLeg")', LIGHT % '"R6_RightLeg"', 1),
    ('legMaterial("R6_LeftLeg")', LIGHT % '"R6_LeftLeg"', 1),
])

with open(root + GEN, encoding="utf-8") as f:
    text = f.read()
a = text.index("fun createR15RigNodes(")
body = text[a:]
start = body.index("val raw = if (useR6Head) {")
stop = body.index("val weighted = bindMeshToBone(raw, boneId)", start)
body = body[:start] + "val raw = RigModels.r15(partName).mesh(stud)\n            " + body[stop:]
old = "transform = Transform(position = Vec3(offsetStuds.x * stud, offsetStuds.y * stud, offsetStuds.z * stud)),"
assert body.count(old) == 1
body = body.replace(old, "transform = Transform(position = RigModels.r15(partName).offset.let { Vec3(it.x * stud, it.y * stud, it.z * stud) }),")
# Joints follow the proportions of the new model
for bone, pos in (("HumanoidRootPart", "0f, 2.0f, 0f"), ("UpperTorso_Bone", "0f, 0.45f, 0f"), ("Head_Bone", "0f, 1.50f, 0f"),
                  ("LeftUpperArm_Bone", "-1.5f, 1.05f, 0f"), ("RightUpperArm_Bone", "1.5f, 1.05f, 0f"),
                  ("LeftLowerArm_Bone", "0f, -0.47f, 0f"), ("RightLowerArm_Bone", "0f, -0.47f, 0f"),
                  ("LeftHand_Bone", "0f, -0.75f, 0f"), ("RightHand_Bone", "0f, -0.75f, 0f"),
                  ("LeftLowerLeg_Bone", "0f, -0.82f, 0f"), ("RightLowerLeg_Bone", "0f, -0.82f, 0f"),
                  ("LeftFoot_Bone", "0f, -0.93f, 0f"), ("RightFoot_Bone", "0f, -0.93f, 0f")):
    body, n = re.subn(r'(addBone\("%s", \w+, )Vec3\([^)]*\)' % bone, lambda m: m.group(1) + "Vec3(" + pos + ")", body)
    assert n == 1, bone
for part in ("LowerTorso", "UpperTorso", "Head", "LeftUpperArm", "LeftLowerArm", "LeftHand", "RightUpperArm",
             "RightLowerArm", "RightHand", "LeftUpperLeg", "LeftLowerLeg", "LeftFoot", "RightUpperLeg",
             "RightLowerLeg", "RightFoot"):
    body, n = re.subn(r'(?:torso|skin|leg)Material\("R15_%s"\)' % part, lambda m: LIGHT % ('"R15_' + part + '"'), body)
    assert n == 1, part
with open(root + GEN, "w", encoding="utf-8") as f:
    f.write(text[:a] + body)

print("features added")
