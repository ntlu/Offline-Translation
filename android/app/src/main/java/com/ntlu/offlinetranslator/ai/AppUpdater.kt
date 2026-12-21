package com.ntlu.offlinetranslator.ai

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.ntlu.offlinetranslator.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeMb: Double,
    val hasNewerVersion: Boolean,
)

/**
 * Kiểm tra phiên bản APK mới nhất trên GitHub Releases (ntlu/Offline-Translation)
 * và tải về mở trình cài đặt trực tiếp trên điện thoại.
 */
class AppUpdater(private val context: Context) {

    companion object {
        const val RELEASES_API_URL = "https://api.github.com/repos/ntlu/Offline-Translation/releases"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkLatestRelease(): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(RELEASES_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "OfflineTranslator-Android")
            .build()

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("GitHub API lỗi HTTP ${res.code}")
            }
            val body = res.body?.string() ?: return@withContext null
            val releases = JSONArray(body)
            for (i in 0 until releases.length()) {
                val rel = releases.getJSONObject(i)
                if (rel.optBoolean("draft", false)) continue
                val assets = rel.optJSONArray("assets") ?: continue
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        val tag = rel.optString("tag_name", "")
                        val sizeBytes = asset.optLong("size", 0L)
                        return@withContext AppReleaseInfo(
                            tagName = tag,
                            title = rel.optString("name", tag),
                            notes = rel.optString("body", ""),
                            apkName = name,
                            apkUrl = asset.getString("browser_download_url"),
                            apkSizeMb = sizeBytes / (1024.0 * 1024.0),
                            hasNewerVersion = isNewerVersion(tag, BuildConfig.VERSION_NAME),
                        )
                    }
                }
            }
            null
        }
    }

    suspend fun downloadApk(
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, release.apkName)
        val req = Request.Builder().url(release.apkUrl).build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("Tải APK thất bại HTTP ${res.code}")
            }
            val body = res.body ?: throw IllegalStateException("Nội dung APK rỗng")
            val total = body.contentLength()
            var downloaded = 0L
            body.byteStream().use { input ->
                FileOutputStream(apkFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
        }
        apkFile
    }

    fun launchInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val r = parseSemver(remoteTag)
        val c = parseSemver(currentVersion)
        for (i in 0 until 3) {
            if (r[i] != c[i]) return r[i] > c[i]
        }
        return false
    }

    private fun parseSemver(ver: String): IntArray {
        val clean = ver.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        val parts = clean.split(".")
        return IntArray(3) { idx -> parts.getOrNull(idx)?.toIntOrNull() ?: 0 }
    }
}
