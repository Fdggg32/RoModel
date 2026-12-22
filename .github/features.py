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

print("features added")
