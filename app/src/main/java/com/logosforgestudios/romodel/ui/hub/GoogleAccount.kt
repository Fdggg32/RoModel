package com.logosforgestudios.romodel.ui.hub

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
import androidx.compose.foundation.layout.widthIn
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
import com.logosforgestudios.romodel.engine.io.ImportLimits
import com.logosforgestudios.romodel.engine.io.ProjectBackup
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
            return connection.inputStream.use { ImportLimits.bounded(it, ProjectBackup.MAX_ARCHIVE).readBytes() }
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
            ?.filter { it.isFile && it.extension in setOf("romodel", "rublend") } ?: emptyList()
        var count = 0
        for (file in local) {
            val projectId = file.nameWithoutExtension
            if (file != ProjectStorage.projectFile(context, projectId)) continue
            val name = "$projectId.romodel"
            val id = existing[name]
            val payload = ProjectBackup.pack(context, file)
            if (id != null) {
                val remote = request(FILES_URL + "/" + id + "?alt=media", token = token)
                val prior = ProjectStorage.checkedRoot(remote.toString(Charsets.UTF_8), projectId)
                val next = JSONObject(payload.toString(Charsets.UTF_8))
                val previousTime = ProjectBackup.timestamp(prior)
                val nextTime = ProjectBackup.timestamp(next)
                if (previousTime > nextTime) continue
                if (previousTime == nextTime) {
                    // Allow upgrading the same revision from a JSON-only backup.
                    val upgrade = !prior.has("embeddedTextureFiles") && next.has("embeddedTextureFiles")
                    if (!upgrade) continue
                    next.remove("embeddedTextureFiles")
                    if (prior.toString() != next.toString()) continue
                }
                request(UPLOAD_URL + "/" + id + "?uploadType=media", "PATCH", token, "application/json", payload)
            } else {
                val boundary = "romodel" + System.nanoTime()
                val meta = JSONObject()
                    .put("name", name)
                    .put("parents", org.json.JSONArray().put("appDataFolder"))
                val head = "--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
                    meta.toString() + "\r\n--" + boundary + "\r\nContent-Type: application/json\r\n\r\n"
                val body = head.toByteArray() + payload + ("\r\n--" + boundary + "--\r\n").toByteArray()
                request(UPLOAD_URL + "?uploadType=multipart", "POST", token, "multipart/related; boundary=" + boundary, body)
            }
            count++
        }
        return count
    }

    /** Adds missing projects and replaces older copies. Nothing is deleted. */
    fun restore(context: Context): Int {
        val token = accessToken(context)
        val dir = ProjectStorage.projectsDir(context)
        dir.mkdirs()
        var count = 0
        for ((name, id) in driveFiles(token)) {
            if (!name.endsWith(".romodel") || name.contains('/') || name.startsWith(".")) continue
            val data = request(FILES_URL + "/" + id + "?alt=media", token = token)
            if (ProjectBackup.restore(context, name.removeSuffix(".romodel"), data)) count++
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
                .height(44.dp)
                .widthIn(max = 132.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF233146))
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
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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
                    startWork { "المشاريع الجديدة أو المحدّثة في Drive: " + GoogleAccount.backup(context) }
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
