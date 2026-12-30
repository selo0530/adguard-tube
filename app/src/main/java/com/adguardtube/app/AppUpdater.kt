package com.adguardtube.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Checks GitHub Releases for newer AdGuard Tube APKs, downloads them with progress reporting,
 * and hands the verified file to the Android package installer via FileProvider.
 */
object AppUpdater {

    data class ReleaseInfo(
        val versionName: String,
        val tagName: String,
        val apkDownloadUrl: String,
        val apkFileName: String,
        val apkSizeBytes: Long,
        val releaseNotes: String,
        val htmlUrl: String
    )

    sealed class CheckResult {
        data class UpdateAvailable(val release: ReleaseInfo) : CheckResult()
        data class UpToDate(val currentVersion: String, val latestVersion: String) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    interface DownloadCallback {
        fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long)
        fun onSuccess(apkFile: File)
        fun onError(message: String)
    }

    class DownloadHandle {
        internal val cancelled = AtomicBoolean(false)
        fun cancel() {
            cancelled.set(true)
        }
    }

    private val executor by lazy { Executors.newSingleThreadExecutor() }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 6

    /**
     * Pure semantic version comparator (handles optional "v" prefix and "-debug"/"-beta" suffixes).
     * Returns true strictly when [latestVersion] is newer than [currentVersion].
     */
    fun isNewerVersion(latestVersion: String, currentVersion: String): Boolean {
        val latestParts = parseVersionParts(latestVersion)
        val currentParts = parseVersionParts(currentVersion)
        if (latestParts.isEmpty() || currentParts.isEmpty()) return false

        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    fun normalizeVersionLabel(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            "v${trimmed.substring(1)}"
        } else {
            "v$trimmed"
        }
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (cleaned.isBlank()) return emptyList()
        return cleaned.split('.').mapNotNull { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull()
        }
    }

    /**
     * Queries GitHub's latest release API asynchronously and delivers the result on the main thread.
     */
    fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        repo: String = BuildConfig.GITHUB_REPO,
        onResult: (CheckResult) -> Unit
    ) {
        executor.execute {
            val result = try {
                val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
                val conn = openConnectionFollowingRedirects(apiUrl, acceptHeader = "application/vnd.github+json")
                try {
                    val code = conn.responseCode
                    if (code != HttpURLConnection.HTTP_OK) {
                        CheckResult.Error("HTTP $code")
                    } else {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        parseLatestReleaseJson(body, currentVersion)
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                CheckResult.Error(e.localizedMessage ?: e.javaClass.simpleName)
            }
            mainHandler.post { onResult(result) }
        }
    }

    internal fun parseLatestReleaseJson(jsonBody: String, currentVersion: String): CheckResult {
        val root = JSONObject(jsonBody)
        val tagName = root.optString("tag_name").trim()
        if (tagName.isBlank()) {
            return CheckResult.Error("Missing tag_name in release response")
        }
        val htmlUrl = root.optString("html_url")
        val releaseNotes = root.optString("body").trim()
        val latestNormalized = tagName.removePrefix("v").removePrefix("V")

        if (!isNewerVersion(latestNormalized, currentVersion)) {
            return CheckResult.UpToDate(
                currentVersion = normalizeVersionLabel(currentVersion),
                latestVersion = normalizeVersionLabel(tagName)
            )
        }

        val assets = root.optJSONArray("assets")
        var apkUrl: String? = null
        var apkName = "adguard-tube-$tagName.apk"
        var apkSize = -1L

        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                val url = asset.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                    apkUrl = url
                    apkName = name
                    apkSize = asset.optLong("size", -1L)
                    break
                }
            }
        }

        if (apkUrl.isNullOrBlank()) {
            return CheckResult.Error("No APK asset attached to release $tagName")
        }

        return CheckResult.UpdateAvailable(
            ReleaseInfo(
                versionName = normalizeVersionLabel(tagName),
                tagName = tagName,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl
            )
        )
    }

    /**
     * Downloads the release APK into app cache (`cacheDir/updates/`) with real-time progress callbacks.
     */
    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        callback: DownloadCallback
    ): DownloadHandle {
        val handle = DownloadHandle()
        val appContext = context.applicationContext

        executor.execute {
            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            // Clean up any previous cached APKs
            updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

            val safeName = release.apkFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val finalFile = File(updatesDir, safeName)
            val tempFile = File(updatesDir, "$safeName.part")

            try {
                val conn = openConnectionFollowingRedirects(release.apkDownloadUrl)
                try {
                    val code = conn.responseCode
                    if (code != HttpURLConnection.HTTP_OK) {
                        throw IllegalStateException("Download failed (HTTP $code)")
                    }

                    val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    var lastReportedPercent = -1

                    BufferedInputStream(conn.inputStream).use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                if (handle.cancelled.get()) {
                                    tempFile.delete()
                                    return@execute
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val percent = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    -1
                                }
                                if (percent != lastReportedPercent) {
                                    lastReportedPercent = percent
                                    val snapDownloaded = downloaded
                                    mainHandler.post {
                                        if (!handle.cancelled.get()) {
                                            callback.onProgress(percent, snapDownloaded, totalBytes)
                                        }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    if (handle.cancelled.get()) {
                        tempFile.delete()
                        return@execute
                    }

                    if (finalFile.exists()) finalFile.delete()
                    if (!tempFile.renameTo(finalFile)) {
                        tempFile.copyTo(finalFile, overwrite = true)
                        tempFile.delete()
                    }

                    mainHandler.post {
                        if (!handle.cancelled.get()) {
                            callback.onSuccess(finalFile)
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                tempFile.delete()
                if (!handle.cancelled.get()) {
                    val msg = e.localizedMessage ?: e.javaClass.simpleName
                    mainHandler.post { callback.onError(msg) }
                }
            }
        }
        return handle
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun installApk(context: Context, apkFile: File) {
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    private fun openConnectionFollowingRedirects(
        initialUrl: String,
        acceptHeader: String? = null
    ): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", "AdGuardTube/${BuildConfig.VERSION_NAME}")
                if (!acceptHeader.isNullOrBlank()) {
                    setRequestProperty("Accept", acceptHeader)
                }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val nextLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (nextLocation.isNullOrBlank()) {
                    throw IllegalStateException("Redirect without Location header")
                }
                currentUrl = URL(URL(currentUrl), nextLocation).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many HTTP redirects")
    }
}
