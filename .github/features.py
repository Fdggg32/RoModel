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
# 12) Editor layout: labelled tool bar on top, panel rail on the right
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

replace_between(SCREEN,
    "            // Compact Material You Top Studio Bar\n",
    "            // Main 3-Pane Workspace",
'''            // Labelled tool bar
            EditorTopBar(
                projectName = state.scene.metadata.name,
                state = state,
                onBack = onBackToHub,
                onUndo = { viewModel.undo() },
                onRedo = { viewModel.redo() },
                onTool = { viewModel.setGizmoTool(it) },
                onMulti = { viewModel.toggleMultiSelect() },
                onSnap = { onSettingsChanged(settings.copy(snapToGrid = !state.snapToGrid)) },
                onFocus = onFrameCamera,
                onView = {
                    viewIndex = (viewIndex + 1) % 4
                    val viewName = when (viewIndex) {
                        1 -> { renderer.camera.setPresetView(0f, 0f); "أمام" }
                        2 -> { renderer.camera.setPresetView(90f, 0f); "جنب" }
                        3 -> { renderer.camera.setPresetView(0f, 88f); "فوق" }
                        else -> { renderer.camera.reset(); "الافتراضي" }
                    }
                    viewModel.showTooltip("المنظر: " + viewName)
                },
                onGrid = { viewModel.toggleGrid() },
                onShading = {
                    val index = SHADING_PILLS.indexOfFirst { it.mode == state.shadingMode }
                    val next = SHADING_PILLS[(index + 1) % SHADING_PILLS.size]
                    viewModel.setShadingMode(next.mode)
                    viewModel.showTooltip(next.label)
                },
                onDuplicate = { viewModel.duplicateSelected() },
                onDelete = { viewModel.deleteSelected() },
                onAdd = { showAddDialog = true }
            )

''')

replace_between(SCREEN,
    "                    // Left-Edge Vertical Floating Tool Strip",
    "                    // Bottom-Center Floating Quick-Action Bar",
'''                    // Panels and file actions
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
                        onSave = { viewModel.saveProject() },
                        onSettings = onOpenSettings,
                        modifier = Modifier
                            .align(AbsoluteAlignment.CenterRight)
                            .padding(top = 8.dp, bottom = if (state.timelineExpanded) 156.dp else 8.dp)
                            .padding(horizontal = 6.dp)
                    )

''')

replace_between(SCREEN,
    "                        } else {\n                            ObjectQuickActionBar(",
    "                    // Bottom Sliding Timeline Drawer",
'''                        }
                    }

''')

edit(SCREEN, '''                    // Top-Left Floating Mode Pill & Stats Chip
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)''', '''                    // Top-Left Floating Mode Pill & Stats Chip
                    Row(
                        modifier = Modifier
                            .align(AbsoluteAlignment.TopLeft)''')

with open(root + SCREEN, "a", encoding="utf-8") as f:
    f.write('''
@Composable
private fun EditorItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true
) {
    val content = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
        active -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = Modifier
            .width(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = content, modifier = Modifier.size(20.dp))
        Text(text = label, color = content, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun EditorTopBar(
    projectName: String,
    state: StudioUiState,
    onBack: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTool: (GizmoTool) -> Unit,
    onMulti: () -> Unit,
    onSnap: () -> Unit,
    onFocus: () -> Unit,
    onView: () -> Unit,
    onGrid: () -> Unit,
    onShading: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onAdd: () -> Unit
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth().height(54.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                EditorItem(Icons.AutoMirrored.Rounded.ArrowBack, projectName, onBack)
                EditorItem(Icons.AutoMirrored.Rounded.Undo, "تراجع", onUndo, enabled = state.canUndo)
                EditorItem(Icons.AutoMirrored.Rounded.Redo, "إعادة", onRedo, enabled = state.canRedo)
                VerticalDivider(modifier = Modifier.height(30.dp))
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    val tool = state.gizmoTool
                    val hasSelection = state.selectedNodeId != null
                    EditorItem(Icons.Rounded.NearMe, "تحديد", { onTool(GizmoTool.SELECT) }, active = tool == GizmoTool.SELECT)
                    EditorItem(Icons.Rounded.OpenWith, "تحريك", { onTool(GizmoTool.MOVE) }, active = tool == GizmoTool.MOVE)
                    EditorItem(Icons.Rounded.OpenInFull, "تحجيم", { onTool(GizmoTool.SCALE) }, active = tool == GizmoTool.SCALE)
                    EditorItem(Icons.Rounded.RotateRight, "تدوير", { onTool(GizmoTool.ROTATE) }, active = tool == GizmoTool.ROTATE)
                    VerticalDivider(modifier = Modifier.height(30.dp))
                    EditorItem(Icons.Rounded.LibraryAddCheck, "متعدد", onMulti, active = state.multiSelect)
                    EditorItem(Icons.Rounded.Straighten, "محاذاة", onSnap, active = state.snapToGrid)
                    EditorItem(Icons.Rounded.CenterFocusStrong, "تركيز", onFocus)
                    EditorItem(Icons.Rounded.ViewInAr, "منظر", onView)
                    EditorItem(if (state.showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff, "شبكة", onGrid, active = state.showGrid)
                    EditorItem(Icons.Rounded.Contrast, "تظليل", onShading)
                    VerticalDivider(modifier = Modifier.height(30.dp))
                    EditorItem(Icons.Rounded.ContentCopy, "نسخ", onDuplicate, enabled = hasSelection)
                    EditorItem(Icons.Rounded.Delete, "حذف", onDelete, enabled = hasSelection)
                }
                EditorItem(Icons.Rounded.Add, "إضافة", onAdd, active = true)
            }
        }
    }
}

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
    onSave: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            EditorItem(Icons.Rounded.AccountTree, "العناصر", onToggleHierarchy, active = showHierarchy)
            EditorItem(Icons.Rounded.Tune, "الخصائص", onToggleInspector, active = showInspector)
            EditorItem(Icons.Rounded.AutoAwesome, "المؤثرات", onPostFx, active = showPostFx)
            EditorItem(Icons.Rounded.Timeline, "التحريك", onTimeline, active = showTimeline)
            EditorItem(Icons.Rounded.FileUpload, "استيراد", onImport)
            EditorItem(Icons.Rounded.FileDownload, "تصدير", onExport)
            EditorItem(Icons.Rounded.Save, "حفظ", onSave)
            EditorItem(Icons.Rounded.Settings, "الإعدادات", onSettings)
        }
    }
}
''')

add_imports(SCREEN,
    "androidx.compose.foundation.clickable",
    "androidx.compose.foundation.verticalScroll",
    "androidx.compose.runtime.CompositionLocalProvider",
    "androidx.compose.ui.AbsoluteAlignment",
    "androidx.compose.ui.platform.LocalLayoutDirection",
    "androidx.compose.ui.unit.LayoutDirection",
    "androidx.compose.ui.unit.sp",
    "androidx.compose.material.icons.rounded.NearMe",
    "androidx.compose.material.icons.rounded.OpenWith",
    "androidx.compose.material.icons.rounded.OpenInFull",
    "androidx.compose.material.icons.rounded.RotateRight",
    "androidx.compose.material.icons.rounded.Straighten")

print("features added")
