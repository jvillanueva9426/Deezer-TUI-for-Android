package com.deezertui.android.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.deezertui.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class AppUpdateInfo(
    val versionName: String,
    val tagName: String,
    val releaseNotes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
)

object AppUpdater {
    private const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/jvillanueva9426/Deezer-TUI-for-Android/releases/latest"
    private const val UPDATES_DIR = "updates"
    private const val MAX_REDIRECTS = 5
    const val AUTO_CHECK_INTERVAL_MS: Long = 12L * 60L * 60L * 1000L // 12 hours

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    /**
     * Semantic version comparison (major.minor.patch). Returns true if remoteVersion > currentVersion.
     */
    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remote = parseSemVer(remoteVersion)
        val current = parseSemVer(currentVersion)
        for (i in 0 until 3) {
            if (remote[i] != current[i]) {
                return remote[i] > current[i]
            }
        }
        return false
    }

    private fun parseSemVer(raw: String): IntArray {
        val clean = normalizeVersion(raw).substringBefore('-').substringBefore('+')
        val parts = clean.split('.')
        return IntArray(3) { idx ->
            parts.getOrNull(idx)?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        }
    }

    /**
     * Selects the best APK asset matching the device's primary ABI, falling back to universal
     * or a generic APK if no ABI-specific split is present.
     */
    fun selectBestApkAsset(
        assets: List<ReleaseAsset>,
        supportedAbis: List<String>,
    ): ReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) && it.downloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null

        for (abi in supportedAbis) {
            val suffix = "-${abi.lowercase()}.apk"
            apks.firstOrNull { it.name.lowercase().endsWith(suffix) }?.let { return it }
        }

        apks.firstOrNull { it.name.lowercase().endsWith("-universal.apk") }?.let { return it }

        val knownAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86", "riscv64")
        val generic = apks.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            knownAbis.none { abi -> lower.endsWith("-$abi.apk") }
        }
        return generic ?: apks.first()
    }

    suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val conn = openConnectionWithRedirects(
            urlStr = LATEST_RELEASE_API_URL,
            accept = "application/vnd.github+json",
            userAgent = "Deezer-TUI-Android/$currentVersion",
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub API HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return@withContext null
            }
            val tagName = json.optString("tag_name", "").trim()
            val versionName = normalizeVersion(tagName)
            if (versionName.isEmpty() || !isNewerVersion(versionName, currentVersion)) {
                return@withContext null
            }

            val assetsArr = json.optJSONArray("assets")
            val assets = mutableListOf<ReleaseAsset>()
            if (assetsArr != null) {
                for (i in 0 until assetsArr.length()) {
                    val obj = assetsArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "")
                    val url = obj.optString("browser_download_url", "")
                    val size = obj.optLong("size", 0L)
                    if (name.isNotEmpty() && url.isNotEmpty()) {
                        assets.add(ReleaseAsset(name = name, downloadUrl = url, sizeBytes = size))
                    }
                }
            }

            val chosen = selectBestApkAsset(assets, Build.SUPPORTED_ABIS.toList())
                ?: return@withContext null

            AppUpdateInfo(
                versionName = versionName,
                tagName = tagName,
                releaseNotes = json.optString("body", "").trim(),
                apkUrl = chosen.downloadUrl,
                apkName = chosen.name,
                apkSizeBytes = chosen.sizeBytes,
                htmlUrl = json.optString(
                    "html_url",
                    "https://github.com/jvillanueva9426/Deezer-TUI-for-Android/releases/latest",
                ),
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val updatesDir = File(context.applicationContext.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val safeName = "deezer-tui-v${update.versionName}.apk"
        val target = File(updatesDir, safeName)
        val tmp = File(updatesDir, "$safeName.tmp")
        if (tmp.exists()) tmp.delete()

        val conn = openConnectionWithRedirects(
            urlStr = update.apkUrl,
            accept = "application/octet-stream",
            userAgent = "Deezer-TUI-Android/${BuildConfig.VERSION_NAME}",
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Download failed (HTTP $code)")
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: update.apkSizeBytes
            var downloaded = 0L
            var lastReported = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= 64 * 1024) {
                            lastReported = downloaded
                            onProgress(downloaded, totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, totalBytes.coerceAtLeast(downloaded))

            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    fun cleanupOldUpdates(context: Context) {
        runCatching {
            val updatesDir = File(context.applicationContext.cacheDir, UPDATES_DIR)
            updatesDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun openConnectionWithRedirects(
        urlStr: String,
        accept: String,
        userAgent: String,
    ): HttpURLConnection {
        var currentUrl = urlStr
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10_000
                readTimeout = 20_000
                requestMethod = "GET"
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", userAgent)
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirect without Location header")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many HTTP redirects")
    }
}
