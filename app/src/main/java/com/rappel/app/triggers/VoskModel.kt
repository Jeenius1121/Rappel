package com.rappel.app.triggers

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Modèle de reconnaissance vocale hors-ligne (Vosk, français, ~41 Mo) utilisé pour détecter
 * le mot-clé. Téléchargé à la demande pour ne pas alourdir l'application.
 */
object VoskModel {
    private const val TAG = "RappelVosk"
    const val URL_FR = "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip"
    const val SIZE_MB = 41

    sealed interface State {
        data object Missing : State
        data class Downloading(val percent: Int) : State
        data object Unpacking : State
        data object Ready : State
        data class Error(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Missing)
    val state: StateFlow<State> = _state.asStateFlow()
    private val mutex = Mutex()

    fun dir(context: Context): File = File(context.filesDir, "vosk-fr")

    fun isReady(context: Context): Boolean = File(dir(context), ".ready").exists()

    /** Met à jour l'état affiché (à appeler à l'ouverture des réglages). */
    fun refresh(context: Context) {
        val s = _state.value
        if (s is State.Downloading || s is State.Unpacking) return
        _state.value = if (isReady(context)) State.Ready else if (s is State.Error) s else State.Missing
    }

    /** Télécharge et installe le modèle. Renvoie true si le modèle est prêt. */
    suspend fun download(context: Context): Boolean = mutex.withLock {
        if (isReady(context)) {
            _state.value = State.Ready
            return@withLock true
        }
        withContext(Dispatchers.IO) {
            val zip = File(context.cacheDir, "vosk-fr.zip.part")
            val tmpDir = File(context.filesDir, "vosk-fr.tmp")
            try {
                _state.value = State.Downloading(0)
                fetch(URL_FR, zip)
                _state.value = State.Unpacking
                tmpDir.deleteRecursively()
                unzipStrippingRoot(zip, tmpDir)
                if (!File(tmpDir, "am").exists() && !File(tmpDir, "conf").exists()) {
                    throw IOException("archive inattendue")
                }
                val target = dir(context)
                target.deleteRecursively()
                if (!tmpDir.renameTo(target)) throw IOException("impossible d'installer le modèle")
                File(target, ".ready").writeText("ok")
                _state.value = State.Ready
                true
            } catch (e: Exception) {
                Log.w(TAG, "Téléchargement du modèle impossible", e)
                tmpDir.deleteRecursively()
                _state.value = State.Error("Téléchargement impossible : ${e.message ?: e.javaClass.simpleName}")
                false
            } finally {
                zip.delete()
            }
        }
    }

    fun delete(context: Context) {
        dir(context).deleteRecursively()
        _state.value = State.Missing
    }

    private fun fetch(url: String, out: File) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Rappel-Android")
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            var read = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = (read * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                _state.value = State.Downloading(pct)
                            }
                        }
                    }
                }
            }
            if (total > 0 && read != total) throw IOException("téléchargement incomplet")
        } finally {
            conn.disconnect()
        }
    }

    /** Décompresse l'archive en retirant le dossier racine (« vosk-model-small-fr-0.22/ »). */
    private fun unzipStrippingRoot(zip: File, target: File) {
        target.mkdirs()
        val root = target.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                val stripped = name.substringAfter('/', "")
                if (stripped.isEmpty()) continue
                val out = File(target, stripped)
                // Protection contre les chemins malveillants (« ../ »).
                if (!out.canonicalPath.startsWith(root)) throw IOException("chemin invalide dans l'archive")
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
            }
        }
    }
}
