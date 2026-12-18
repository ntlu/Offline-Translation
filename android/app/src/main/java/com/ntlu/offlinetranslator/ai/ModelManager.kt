package com.ntlu.offlinetranslator.ai

import android.content.Context
import com.ntlu.offlinetranslator.model.ModelPackageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Quản lý tải, kiểm tra SHA-256, giải nén và xóa các gói model từ GitHub Releases
 * vào App-specific Internal Storage (context.filesDir/models/<packageId>/).
 */
class ModelManager(private val context: Context) {

    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/ntlu/Offline-Translation/releases/download/models-v1/manifest.json"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val modelsRootDir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun getModelDir(packageId: String): File = File(modelsRootDir, packageId)

    fun isInstalled(packageId: String): Boolean {
        val marker = File(getModelDir(packageId), ".installed")
        return marker.exists()
    }

    fun getTotalInstalledSizeMb(): Double {
        if (!modelsRootDir.exists()) return 0.0
        val bytes = modelsRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return bytes / (1024.0 * 1024.0)
    }

    suspend fun fetchManifest(manifestUrl: String = DEFAULT_MANIFEST_URL): List<ModelPackageInfo> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(manifestUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Không tải được manifest.json (HTTP ${response.code})")
                }
                val body = response.body?.string()
                    ?: throw IllegalStateException("manifest.json trống")
                val root = JSONObject(body)
                val arr = root.getJSONArray("packages")
                val list = mutableListOf<ModelPackageInfo>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val langsArr = obj.getJSONArray("languages")
                    val langs = List(langsArr.length()) { idx -> langsArr.getString(idx) }
                    list.add(
                        ModelPackageInfo(
                            id = obj.getString("id"),
                            type = obj.getString("type"),
                            languages = langs,
                            license = obj.optString("license", ""),
                            filename = obj.getString("filename"),
                            url = obj.getString("url"),
                            sizeBytes = obj.optLong("size_bytes", 0L),
                            sizeMb = obj.optDouble("size_mb", 0.0),
                            sha256 = obj.optString("sha256", ""),
                        )
                    )
                }
                list
            }
        }

    suspend fun downloadAndInstall(
        pkg: ModelPackageInfo,
        onProgress: (Float) -> Unit,
        onStage: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val tempZip = File(context.cacheDir, "${pkg.id}.zip.part")
        val targetDir = getModelDir(pkg.id)

        try {
            onStage("downloading")
            val request = Request.Builder().url(pkg.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("Tải thất bại HTTP ${response.code}")
                }
                val body = response.body ?: throw IllegalStateException("Response rỗng")
                val total = if (body.contentLength() > 0) body.contentLength() else pkg.sizeBytes
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempZip).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }

            if (pkg.sha256.isNotBlank()) {
                onStage("verifying")
                val actualSha = computeSha256(tempZip)
                if (!actualSha.equals(pkg.sha256, ignoreCase = true)) {
                    throw IllegalStateException("Sai mã kiểm tra SHA-256 (file tải về bị lỗi)")
                }
            }

            onStage("extracting")
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()
            unzipFile(tempZip, targetDir)
            File(targetDir, ".installed").writeText(pkg.sha256)
        } finally {
            if (tempZip.exists()) tempZip.delete()
        }
    }

    fun deleteModel(packageId: String): Boolean {
        val dir = getModelDir(packageId)
        return if (dir.exists()) dir.deleteRecursively() else true
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(1024 * 1024)
            var read: Int
            while (fis.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun unzipFile(zipFile: File, destDir: File) {
        val destCanonical = destDir.canonicalPath
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            var entry = zis.nextEntry
            val buffer = ByteArray(64 * 1024)
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(destCanonical + File.separator)) {
                    throw SecurityException("Zip Slip detected: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var count: Int
                        while (zis.read(buffer).also { count = it } != -1) {
                            fos.write(buffer, 0, count)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
