package com.rappel.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.rappel.app.BuildConfig
import com.rappel.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mises à jour automatiques : l'application interroge les « Releases » GitHub du dépôt,
 * télécharge le nouvel APK et l'installe elle-même (sans action sur Android 12+ une fois
 * l'autorisation « Installer des applis inconnues » accordée).
 */
object Updater {
    private const val TAG = "RappelUpdate"

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String,
        val size: Long,
    )

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val percent: Int) : State
        data object Installing : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE

    /** Autorisation « Installer des applis inconnues » accordée à Rappel ? */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Mises à jour totalement silencieuses possibles ? (Android 12+) */
    fun silentPossible(context: Context): Boolean = Build.VERSION.SDK_INT >= 31 && canInstall(context)

    fun installPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    private fun parseVersionCode(tag: String): Int? =
        Regex("(\\d+)\\D*$").find(tag)?.groupValues?.get(1)?.toIntOrNull()

    /** Dernière publication sur GitHub (null s'il n'y en a pas). */
    suspend fun fetchLatest(): Release? = withContext(Dispatchers.IO) {
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Rappel-Android")
            when (conn.responseCode) {
                404 -> return@withContext null
                in 200..299 -> Unit
                else -> throw IOException("GitHub a répondu ${conn.responseCode}")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name")
            val code = parseVersionCode(tag) ?: return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            var url: String? = null
            var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                    url = a.optString("browser_download_url")
                    size = a.optLong("size")
                    break
                }
            }
            if (url.isNullOrEmpty()) return@withContext null
            Release(
                versionCode = code,
                versionName = json.optString("name").removePrefix("Rappel ").ifEmpty { tag },
                apkUrl = url,
                notes = json.optString("body"),
                size = size,
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Vérifie s'il existe une version plus récente. */
    suspend fun check(): Release? {
        _state.value = State.Checking
        return try {
            val rel = fetchLatest()
            Prefs.lastUpdateCheck = System.currentTimeMillis()
            if (rel != null && rel.versionCode > currentVersionCode) {
                Prefs.latestVersionCode = rel.versionCode
                Prefs.latestVersionName = rel.versionName
                Prefs.latestNotes = rel.notes
                _state.value = State.Available(rel)
                rel
            } else {
                Prefs.latestVersionCode = rel?.versionCode ?: 0
                _state.value = State.UpToDate
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vérification impossible", e)
            _state.value = State.Error("Impossible de vérifier les mises à jour (${e.message ?: "réseau"})")
            null
        }
    }

    /** Télécharge puis installe la version donnée. */
    suspend fun downloadAndInstall(context: Context, rel: Release) = mutex.withLock {
        try {
            val file = download(context, rel)
            _state.value = State.Installing
            withContext(Dispatchers.IO) { install(context, file) }
            Prefs.lastUpdateError = ""
        } catch (e: Exception) {
            Log.e(TAG, "Mise à jour impossible", e)
            val msg = "Mise à jour impossible : ${e.message ?: e.javaClass.simpleName}"
            Prefs.lastUpdateError = msg
            _state.value = State.Error(msg)
        }
    }

    private suspend fun download(context: Context, rel: Release): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "rappel-${rel.versionCode}.apk")
        if (target.exists() && isValidApk(context, target, rel.versionCode)) return@withContext target
        dir.listFiles()?.forEach { it.delete() }
        val tmp = File(dir, "download.tmp")
        _state.value = State.Downloading(0)
        var url = URL(rel.apkUrl)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) {
            conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "Rappel-Android")
            val code = conn.responseCode
            if (code in 300..399 && redirects < 5) {
                val loc = conn.getHeaderField("Location") ?: throw IOException("Redirection invalide")
                url = URL(url, loc)
                conn.disconnect()
                redirects++
                continue
            }
            if (code !in 200..299) throw IOException("Téléchargement : erreur $code")
            break
        }
        try {
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: rel.size
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                _state.value = State.Downloading(pct)
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (!tmp.renameTo(target)) throw IOException("Écriture impossible")
        if (!isValidApk(context, target, rel.versionCode)) {
            target.delete()
            throw IOException("Fichier téléchargé invalide")
        }
        target
    }

    private fun isValidApk(context: Context, file: File, expectedCode: Int): Boolean {
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return false
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
        return info.packageName == context.packageName && code == expectedCode
    }

    private fun install(context: Context, file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            file.inputStream().use { input ->
                session.openWrite("rappel.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setAction(InstallResultReceiver.ACTION)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pi.intentSender)
        }
    }

    /** Méthode de secours : ouvre l'installateur Android classique sur l'APK téléchargé. */
    fun manualInstallIntent(context: Context): Intent? {
        val dir = File(context.cacheDir, "updates")
        val apk = dir.listFiles { f -> f.name.endsWith(".apk") }?.maxByOrNull { it.lastModified() } ?: return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun setState(s: State) {
        _state.value = s
    }

    /** Supprime les APK téléchargés devenus inutiles. */
    fun cleanup(context: Context) {
        File(context.cacheDir, "updates").listFiles()?.forEach { f ->
            val code = Regex("rappel-(\\d+)\\.apk").find(f.name)?.groupValues?.get(1)?.toIntOrNull()
            if (code == null || code <= currentVersionCode) f.delete()
        }
    }
}
