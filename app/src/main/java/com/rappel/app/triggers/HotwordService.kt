package com.rappel.app.triggers

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rappel.app.R
import com.rappel.app.RappelApp
import com.rappel.app.capture.CaptureActivity
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.Prefs
import com.rappel.app.reminders.Notifications
import com.rappel.app.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.text.Normalizer

/**
 * Écoute en continu (hors-ligne, rien ne sort du téléphone) le mot-clé choisi, par exemple
 * « Rappel », puis ouvre la fenêtre de dictée.
 */
class HotwordService : Service() {

    enum class Status { STOPPED, STARTING, LISTENING, PAUSED, ERROR }

    private val handler = Handler(Looper.getMainLooper())
    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var speech: SpeechService? = null
    private var loading = false
    private val pauses = mutableSetOf<String>()
    private var lastTrigger = 0L
    private var screenReceiver: BroadcastReceiver? = null

    private val retry = Runnable { startMic() }
    private val captureSafety = object : Runnable {
        override fun run() {
            if (CaptureActivity.isVisibleNow) {
                handler.postDelayed(this, 30_000)
            } else {
                resume(PAUSE_CAPTURE)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        runCatching { LibVosk.setLogLevel(LogLevel.WARNINGS) }
        registerScreenReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.hotwordEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!goForeground()) return START_NOT_STICKY
        if (!Prefs.hotwordEnabled || !hasMicPermission(this) || !VoskModel.isReady(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        Notifications.cancel(this, Notifications.ID_HOTWORD_PAUSED)
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isInteractive && !Prefs.hotwordScreenOff) pauses += PAUSE_SCREEN else pauses -= PAUSE_SCREEN
        ensureModel()
        return START_STICKY
    }

    /** Passe en service de premier plan (obligatoire pour utiliser le micro en arrière-plan). */
    private fun goForeground(): Boolean {
        val notif = buildNotification()
        return try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(Notifications.ID_HOTWORD, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(Notifications.ID_HOTWORD, notif)
            }
            true
        } catch (e: Exception) {
            // Android 14+ refuse le micro si le service démarre en arrière-plan (redémarrage,
            // mise à jour…). On honore quand même le contrat « premier plan » avec un type neutre,
            // puis on propose à l'utilisateur de réactiver l'écoute d'une simple touche.
            Log.w(TAG, "Impossible de démarrer l'écoute en arrière-plan", e)
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching { startForeground(Notifications.ID_HOTWORD, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
            }
            notifyPaused(this)
            stopSelf()
            false
        }
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, HotwordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val dictate = CaptureLauncher.pendingIntent(this, CaptureLauncher.SRC_NOTIFICATION, 9)
        return NotificationCompat.Builder(this, Notifications.CH_LISTEN)
            .setSmallIcon(R.drawable.ic_mic)
            .setColor(ContextCompat.getColor(this, R.color.brand))
            .setContentTitle("Dis « ${Prefs.hotword.replaceFirstChar { it.titlecase() }} » pour dicter")
            .setContentText("Écoute hors-ligne : rien n'est enregistré ni envoyé.")
            .setContentIntent(dictate)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Arrêter l'écoute", stop)
            .build()
    }

    // --- Modèle et micro -------------------------------------------------------------------------

    private fun ensureModel() {
        if (model != null) {
            startMic()
            return
        }
        if (loading) return
        loading = true
        _status.value = Status.STARTING
        val path = VoskModel.dir(this).absolutePath
        RappelApp.scope.launch {
            val m = try {
                Model(path)
            } catch (e: Throwable) {
                Log.e(TAG, "Modèle illisible", e)
                null
            }
            handler.post {
                loading = false
                if (instance !== this@HotwordService) {
                    m?.close()
                    return@post
                }
                if (m == null) {
                    _status.value = Status.ERROR
                    VoskModel.delete(this@HotwordService)
                    stopSelf()
                } else {
                    model = m
                    startMic()
                }
            }
        }
    }

    private fun grammar(): String {
        val words = Prefs.hotword.split(Regex("\\s+")).filter { it.isNotBlank() }.joinToString(" ")
        return org.json.JSONArray(listOf(words, "[unk]")).toString()
    }

    private fun startMic() {
        handler.removeCallbacks(retry)
        val m = model ?: return
        if (speech != null) return
        if (pauses.isNotEmpty()) {
            _status.value = Status.PAUSED
            return
        }
        try {
            val rec = Recognizer(m, SAMPLE_RATE, grammar())
            val svc = SpeechService(rec, SAMPLE_RATE)
            recognizer = rec
            speech = svc
            svc.startListening(listener)
            _status.value = Status.LISTENING
        } catch (e: Exception) {
            // Micro occupé (appel, autre appli…) : on réessaie un peu plus tard.
            Log.w(TAG, "Micro indisponible", e)
            stopMic()
            _status.value = Status.PAUSED
            handler.postDelayed(retry, 15_000)
        }
    }

    private fun stopMic() {
        handler.removeCallbacks(retry)
        val s = speech
        speech = null
        runCatching { s?.stop() }
        runCatching { s?.shutdown() }
        runCatching { recognizer?.close() }
        recognizer = null
    }

    private fun pause(reason: String) {
        pauses += reason
        stopMic()
        _status.value = Status.PAUSED
    }

    private fun resume(reason: String) {
        pauses -= reason
        if (reason == PAUSE_CAPTURE) handler.removeCallbacks(captureSafety)
        if (pauses.isEmpty()) startMic()
    }

    private val listener = object : RecognitionListener {
        override fun onPartialResult(hypothesis: String?) = inspect(hypothesis, "partial")
        override fun onResult(hypothesis: String?) = inspect(hypothesis, "text")
        override fun onFinalResult(hypothesis: String?) = Unit
        override fun onError(exception: Exception?) {
            Log.w(TAG, "Erreur d'écoute", exception)
            stopMic()
            handler.postDelayed(retry, 5_000)
        }
        override fun onTimeout() {
            stopMic()
            startMic()
        }
    }

    private fun inspect(json: String?, key: String) {
        if (json.isNullOrBlank() || speech == null) return
        val text = runCatching { JSONObject(json).optString(key) }.getOrNull().orEmpty()
        if (text.isBlank()) return
        if (normalize(text).contains(normalize(Prefs.hotword))) onDetected()
    }

    private fun onDetected() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTrigger < 3_000 || CaptureActivity.isVisibleNow) return
        lastTrigger = now
        // On libère le micro pour la dictée ; la fenêtre nous relance en se fermant.
        pause(PAUSE_CAPTURE)
        handler.postDelayed(captureSafety, 60_000)
        vibrate()
        CaptureLauncher.launchFromBackground(this, CaptureLauncher.SRC_HOTWORD)
    }

    private fun vibrate() {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        runCatching { v?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    private fun registerScreenReceiver() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> if (!Prefs.hotwordScreenOff) pause(PAUSE_SCREEN)
                    Intent.ACTION_SCREEN_ON -> resume(PAUSE_SCREEN)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        screenReceiver = r
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopMic()
        runCatching { model?.close() }
        model = null
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
        if (instance === this) instance = null
        _status.value = Status.STOPPED
        super.onDestroy()
    }

    companion object {
        private const val TAG = "RappelHotword"
        private const val ACTION_STOP = "com.rappel.app.HOTWORD_STOP"
        private const val SAMPLE_RATE = 16000f
        private const val PAUSE_CAPTURE = "capture"
        private const val PAUSE_SCREEN = "screen"

        @Volatile
        private var instance: HotwordService? = null

        private val _status = MutableStateFlow(Status.STOPPED)
        val status: StateFlow<Status> = _status.asStateFlow()

        fun hasMicPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Démarre l'écoute. À appeler quand l'application est à l'écran. */
        fun start(context: Context) {
            if (!Prefs.hotwordEnabled || !hasMicPermission(context) || !VoskModel.isReady(context)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, HotwordService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Démarrage refusé", e)
                notifyPaused(context)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HotwordService::class.java))
            Notifications.cancel(context, Notifications.ID_HOTWORD_PAUSED)
        }

        /** Relance l'écoute si le système l'autorise ; sinon, notification « touche pour réactiver ». */
        fun startOrNotify(context: Context) {
            if (!Prefs.hotwordEnabled) return
            if (!hasMicPermission(context) || !VoskModel.isReady(context)) {
                notifyPaused(context)
                return
            }
            // Depuis Android 11, le micro n'est accessible en arrière-plan que si l'écoute a été
            // lancée depuis l'écran de l'application (ou un service d'accessibilité actif).
            val allowed = Build.VERSION.SDK_INT < 30 || RappelApp.isInForeground || VolumeKeyService.instance != null
            if (allowed) start(context) else notifyPaused(context)
        }

        fun notifyPaused(context: Context) {
            val intent = Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_START_HOTWORD, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(
                context, 11, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            Notifications.simple(
                context, Notifications.ID_HOTWORD_PAUSED, Notifications.CH_UPDATES,
                "Écoute du mot-clé en pause",
                "Touche ici pour la réactiver (Android l'exige après un redémarrage ou une mise à jour).",
                pi,
            )
        }

        /** La fenêtre de dictée s'ouvre : on libère le micro. */
        fun pauseForCapture() {
            instance?.let { svc -> svc.handler.post { svc.pause(PAUSE_CAPTURE) } }
        }

        /** La fenêtre de dictée se ferme : on reprend l'écoute (un court délai libère le micro). */
        fun resumeAfterCapture() {
            instance?.let { svc -> svc.handler.postDelayed({ svc.resume(PAUSE_CAPTURE) }, 800) }
        }

        /** Le mot-clé a changé : on recrée le module d'écoute. */
        fun reload() {
            instance?.let { svc ->
                svc.handler.post {
                    svc.stopMic()
                    svc.startMic()
                }
            }
        }

        private fun normalize(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()
    }
}
