package de.alphaview.monitor.data

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import de.alphaview.monitor.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val releaseNotes: String,
)

sealed class AppUpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateCheckResult()
    data class UpToDate(val currentVersionName: String) : AppUpdateCheckResult()
    data class Error(val message: String) : AppUpdateCheckResult()
}

/**
 * 1-Tap GitHub Releases In-App-Updater für AlphaView:
 * - Nutzt automatisch das beim CI-Build eingebettete öffentliche Repository (BuildConfig.GITHUB_REPO).
 * - Routet Anfragen gezielt über ein Internet-fähiges Netz (z. B. Mobilfunk/Heim-WLAN), selbst wenn
 *   das Gerät noch im Kamera-WLAN hängt.
 * - Lädt die signierte APK mit Fortschrittsanzeige in den privaten Cache und startet den Android-Installer.
 */
class AppUpdateManager(private val context: Context) {

    private val updatesDir: File = File(context.cacheDir, "alphaview_updates").apply { mkdirs() }

    fun currentVersionCode(): Int = BuildConfig.VERSION_CODE

    fun currentVersionName(): String = BuildConfig.VERSION_NAME

    fun configuredRepo(): String = BuildConfig.GITHUB_REPO.trim()

    fun canInstallPackages(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun buildUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun buildInstallIntent(apkFile: File): Intent {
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

    suspend fun checkForUpdate(repoOverride: String = ""): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = repoOverride.trim().ifBlank { configuredRepo() }
        if (repo.isBlank() || !repo.contains("/")) {
            return@withContext AppUpdateCheckResult.Error(
                "GitHub-Repository noch nicht im Build hinterlegt (ab nächstem GitHub-Build automatisch aktiv)."
            )
        }

        val client = buildInternetOkHttpClient(connectSec = 6L, readSec = 12L)
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AlphaView-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@withContext AppUpdateCheckResult.Error(
                        "Noch kein GitHub-Release gefunden (evtl. läuft der Build auf GitHub noch oder Repo ist privat)."
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateCheckResult.Error("GitHub-Antwort fehlgeschlagen (HTTP ${resp.code}).")
                }

                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name").trim()
                val releaseName = json.optString("name").trim()
                val notes = json.optString("body").trim()
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url").trim()
                            apkSize = asset.optLong("size", 0L)
                            break
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    return@withContext AppUpdateCheckResult.Error("Im neuesten GitHub-Release wurde keine APK-Datei gefunden.")
                }

                val remoteCode = parseRemoteVersionCode(tagName, releaseName)
                if (remoteCode == null) {
                    return@withContext AppUpdateCheckResult.Error("Versionsnummer im Release ($tagName) nicht lesbar.")
                }

                val displayVersion = if (releaseName.isNotBlank()) {
                    releaseName.removePrefix("AlphaView").trim().ifBlank { "v2.0.$remoteCode" }
                } else {
                    "v2.0.$remoteCode"
                }

                if (remoteCode > BuildConfig.VERSION_CODE) {
                    AppUpdateCheckResult.UpdateAvailable(
                        AppUpdateInfo(
                            versionCode = remoteCode,
                            versionName = displayVersion,
                            downloadUrl = apkUrl,
                            sizeBytes = apkSize,
                            releaseNotes = notes,
                        )
                    )
                } else {
                    AppUpdateCheckResult.UpToDate("v${BuildConfig.VERSION_NAME}")
                }
            }
        }.getOrElse {
            AppUpdateCheckResult.Error(
                "Keine Internetverbindung für Update-Check (evtl. nur Kamera-WLAN aktiv)."
            )
        }
    }

    suspend fun downloadApk(
        info: AppUpdateInfo,
        onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        if (!updatesDir.exists()) updatesDir.mkdirs()
        // Alte gecachte APKs aufräumen, damit kein Speicher verschwendet wird
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
                runCatching { old.delete() }
            }
        }

        val targetFile = File(updatesDir, "AlphaView-${info.versionCode}.apk")
        val tempFile = File(updatesDir, "AlphaView-${info.versionCode}.apk.part")
        val client = buildInternetOkHttpClient(connectSec = 10L, readSec = 60L)
        val req = Request.Builder()
            .url(info.downloadUrl)
            .header("User-Agent", "AlphaView-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val total = body.contentLength().takeIf { it > 0L } ?: info.sizeBytes
                var downloaded = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded < 100_000L) {
                    runCatching { tempFile.delete() }
                    return@withContext null
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(100)
                targetFile
            }
        }.getOrElse {
            runCatching { tempFile.delete() }
            null
        }
    }

    private fun parseRemoteVersionCode(tagName: String, releaseName: String): Int? {
        Regex("""build[-_]?(\d+)""", RegexOption.IGNORE_CASE)
            .find(tagName)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        Regex("""\d+\.\d+\.(\d+)""")
            .find(releaseName)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        Regex("""(\d+)""")
            .findAll(tagName).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return null
    }

    private fun buildInternetOkHttpClient(connectSec: Long, readSec: Long): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectSec, TimeUnit.SECONDS)
            .readTimeout(readSec, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
        findValidatedInternetNetwork()?.let { net ->
            builder.socketFactory(net.socketFactory)
        }
        return builder.build()
    }

    private fun findValidatedInternetNetwork(): Network? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val networks = runCatching { cm.allNetworks }.getOrNull() ?: return null
        return networks.firstOrNull { net ->
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }
}
