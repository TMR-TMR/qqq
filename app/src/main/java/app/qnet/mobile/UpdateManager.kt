package app.qnet.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class QnetUpdate(
    val versionCode: Int,
    val versionName: String,
    val releaseName: String,
    val notes: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long
)

object UpdateManager {
    private const val RELEASES_API = "https://api.github.com/repos/TMR-TMR/qqq/releases?per_page=30"
    private const val PACKAGE_NAME = "app.qnet.mobile"

    fun check(context: Context): QnetUpdate? {
        val installed = if (Build.VERSION.SDK_INT >= 28) {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode
        }
        val releases = JSONObject(readUrl(RELEASES_API)).optJSONArray("items")
        // GitHub returns a JSON array, not an object. Keep parsing explicit.
        val list = JSONArray(readUrl(RELEASES_API))
        val candidates = (0 until list.length()).mapNotNull { index ->
            val release = list.optJSONObject(index) ?: return@mapNotNull null
            if (release.optBoolean("draft", true)) return@mapNotNull null
            val assets = release.optJSONArray("assets") ?: return@mapNotNull null
            var metadataUrl: String? = null
            var apkUrl: String? = null
            var digest = ""
            var size = 0L
            for (a in 0 until assets.length()) {
                val asset = assets.optJSONObject(a) ?: continue
                when (asset.optString("name")) {
                    "qnet-update.json" -> metadataUrl = asset.optString("browser_download_url")
                    "app-debug.apk" -> {
                        apkUrl = asset.optString("browser_download_url")
                        digest = asset.optString("digest")
                        size = asset.optLong("size")
                    }
                }
            }
            if (metadataUrl == null || apkUrl == null) return@mapNotNull null
            val meta = runCatching { JSONObject(readUrl(metadataUrl!!)) }.getOrNull() ?: return@mapNotNull null
            if (meta.optString("packageName") != PACKAGE_NAME) return@mapNotNull null
            QnetUpdate(
                versionCode = meta.optInt("versionCode", 0),
                versionName = meta.optString("versionName", release.optString("tag_name")),
                releaseName = release.optString("name", "Qnet update"),
                notes = release.optString("body", "").take(3000),
                apkUrl = apkUrl!!,
                sha256 = digest.removePrefix("sha256:"),
                sizeBytes = size
            )
        }.filter { it.versionCode > installed }.sortedByDescending { it.versionCode }
        return candidates.firstOrNull()
    }

    fun downloadAndVerify(context: Context, update: QnetUpdate, onProgress: (Int) -> Unit): File {
        val target = File(context.cacheDir, "qnet-update-${update.versionCode}.apk")
        val connection = URL(update.apkUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "Qnet-Android-Updater")
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) error("GitHub download failed: HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: update.sizeBytes
            var received = 0L
            connection.inputStream.use { input ->
                target.outputStream().buffered().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        if (total > 0) onProgress(((received * 100) / total).toInt().coerceIn(0, 100))
                    }
                }
            }
            if (received == 0L || (update.sizeBytes > 0 && received != update.sizeBytes)) {
                target.delete()
                error("Downloaded APK size does not match the GitHub release.")
            }
            if (update.sha256.isNotBlank()) {
                val actual = target.inputStream().use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(128 * 1024)
                    while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }
                if (!actual.equals(update.sha256, ignoreCase = true)) {
                    target.delete()
                    error("APK integrity check failed. The downloaded file was deleted.")
                }
            }
            return target
        } finally {
            connection.disconnect()
        }
    }

    fun install(context: Context, apk: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settings)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun readUrl(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 25_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        connection.setRequestProperty("User-Agent", "Qnet-Android-Updater")
        try {
            if (connection.responseCode !in 200..299) error("GitHub check failed: HTTP ${connection.responseCode}")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
