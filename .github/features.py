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

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    val fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "model"
                    val input = resolver.openInputStream(uri) ?: error("تعذر فتح الملف")
                    val mesh = input.use { stream ->
                        when {
                            fileName.endsWith(".obj", ignoreCase = true) -> ModelExchange.importObj(stream, fileName)
                            fileName.endsWith(".stl", ignoreCase = true) -> ModelExchange.importStl(stream.readBytes())
                            else -> error("الصيغ المدعومة: OBJ و STL")
                        }
                    }
                    if (mesh.vertexCount == 0) error("الملف لا يحتوي على مجسم")
                    fileName.substringBeforeLast('.') to mesh
                }
            }
            result.onSuccess { (baseName, mesh) ->
                val node = createMeshNode(_uiState.value.scene, baseName, mesh)
                mutateScene(
                    undoLabel = "استيراد ${node.name}",
                    newSelectedId = node.id,
                    updateSelection = true,
                    status = "تم استيراد ${node.name}"
                ) { current ->
                    current.copy(nodes = current.nodes + node)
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
                    label = "استيراد OBJ / STL",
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
            viewModel.saveProject()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importModel(uri)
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
print("features added")
