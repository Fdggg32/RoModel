package com.logosforgestudios.romodel.engine.io

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** The regular scene stays readable. Only the Drive copy carries the image payloads. */
internal object ProjectBackup {
    const val MAX_ARCHIVE = 48 * 1024 * 1024
    private const val IMAGE_BUDGET = 12 * 1024 * 1024
    private const val IMAGES = "embeddedTextureFiles"
    private val slots = listOf("albedo", "normal", "metallic", "roughness", "ao", "emissive")
        .map { it + "TextureUri" }

    private fun visit(root: JSONObject, action: (JSONObject, String, String) -> Unit) {
        val nodes = root.getJSONArray("nodes")
        for (i in 0 until nodes.length()) {
            val material = nodes.getJSONObject(i).optJSONObject("material") ?: continue
            for (key in slots) {
                if (material.isNull(key)) continue
                val reference = material.getString(key)
                if (reference.isNotBlank()) action(material, key, reference)
            }
        }
    }

    private fun checkImage(data: ByteArray) {
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, info)
        require(info.outWidth > 0 && info.outHeight > 0) { "صورة خامة غير صالحة" }
    }

    fun pack(context: Context, file: File): ByteArray {
        require(file.length() <= MAX_ARCHIVE) { "المشروع أكبر من حد النسخ السحابي" }
        val root = ProjectStorage.checkedRoot(file.readText(), file.nameWithoutExtension)
        val images = JSONObject()
        var left = IMAGE_BUDGET
        val granted by lazy {
            context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
        }
        visit(root) { _, _, ref ->
            if (!images.has(ref)) {
                val uri = Uri.parse(ref)
                val local = uri.scheme == "file" && uri.path?.let { path ->
                    File(path).canonicalFile.parentFile == ProjectStorage.texturesDir(context).canonicalFile
                } == true
                require(local || (uri.scheme == "content" && uri in granted)) { "أعد ربط صورة الخامة قبل النسخ" }
                val bytes = context.contentResolver.openInputStream(uri)?.use {
                    ImportLimits.bounded(it, left).readBytes()
                } ?: error("تعذر فتح صورة الخامة")
                checkImage(bytes)
                images.put(ref, Base64.encodeToString(bytes, Base64.NO_WRAP))
                left -= bytes.size
            }
        }
        if (images.length() > 0) root.put(IMAGES, images)
        return root.toString().toByteArray().also {
            require(it.size <= MAX_ARCHIVE) { "المشروع أكبر من حد النسخ السحابي" }
        }
    }

    fun timestamp(root: JSONObject) = root.getJSONObject("metadata").getLong("modifiedAtEpochMs")

    fun restore(context: Context, id: String, bytes: ByteArray): Boolean {
        require(bytes.size <= MAX_ARCHIVE)
        require(id.matches(Regex("[a-zA-Z0-9_-][a-zA-Z0-9_.-]*")))
        val root = ProjectStorage.checkedRoot(bytes.toString(Charsets.UTF_8), id)
        val target = ProjectStorage.projectFile(context, id)
        val incoming = timestamp(root)
        val currentStamp = ProjectStorage.openProject(context, id)?.scene?.metadata?.modifiedAtEpochMs
        if (currentStamp != null && currentStamp >= incoming) return false
        val images = if (root.has(IMAGES)) root.getJSONObject(IMAGES) else null
        val files = HashMap<String, String>()
        var left = IMAGE_BUDGET
        if (images != null) {
            visit(root) { material, key, ref ->
                val local = files.getOrPut(ref) {
                    val encoded = images.getString(ref)
                    require(encoded.length <= (left + 2) / 3 * 4) { "تجاوزت الخامات حد الاستعادة" }
                    val data = Base64.decode(encoded, Base64.NO_WRAP)
                    require(data.size <= left)
                    left -= data.size
                    checkImage(data)
                    val digest = MessageDigest.getInstance("SHA-256").digest(data)
                        .joinToString("") { "%02x".format(it) }
                    val file = File(ProjectStorage.texturesDir(context), "$digest.img")
                    if (!file.isFile) SafeFiles.write(file, data)
                    Uri.fromFile(file).toString()
                }
                material.put(key, local)
            }
            root.remove(IMAGES)
        }
        // Compare again under the same lock as atomic local writes.
        return synchronized(SafeFiles) {
            val current = ProjectStorage.openProject(context, id)
            if (current != null && current.scene.metadata.modifiedAtEpochMs >= incoming) {
                false
            } else {
                SafeFiles.write(target, root.toString().toByteArray(), ProjectStorage::isReadableProject)
                true
            }
        }
    }
}
