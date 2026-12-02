package com.rappel.app.capture

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.SpeechRecognizer
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.data.SpeakMode
import com.rappel.app.parse.FrenchParser
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.triggers.HotwordService
import com.rappel.app.ui.MainActivity
import com.rappel.app.ui.theme.RappelTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Stage { LISTEN, ASK_WHAT, ASK_WHEN, ASK_TIME, CONFIRM, TYPING, EDIT, SAVED, ERROR }

data class CaptureUi(
    val stage: Stage = Stage.LISTEN,
    val draft: Draft = Draft(),
    val listening: Boolean = false,
    val partial: String = "",
    val level: Float = 0f,
    val message: String? = null,
    val countdown: Int? = null,
    val countdownTotal: Int = 3,
)

/**
 * Fenêtre de dictée, transparente, qui s'ouvre par-dessus n'importe quel écran
 * (y compris l'écran verrouillé) : écoute → comprend → demande ce qui manque → enregistre.
 */
class CaptureActivity : ComponentActivity() {

    var ui by mutableStateOf(CaptureUi())
        private set

    private lateinit var speech: SpeechController
    private var speaker: Speaker? = null
    private var source = CaptureLauncher.SRC_APP
    private var triedOffline = false
    private var countdownJob: Job? = null
    private var finishing = false
    private var pickerOpen = false

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pickerOpen = false
        if (granted) startListening() else {
            ui = ui.copy(stage = Stage.TYPING, message = "Micro non autorisé : tu peux écrire ton rappel.")
        }
    }

    private val handsFree: Boolean
        get() = source == CaptureLauncher.SRC_HOTWORD || source == CaptureLauncher.SRC_ASSIST

    private val shouldSpeak: Boolean
        get() = when (Prefs.speakMode) {
            SpeakMode.ALWAYS -> true
            SpeakMode.HANDS_FREE -> handsFree
            SpeakMode.NEVER -> false
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        isVisibleNow = true
        Notifications.cancel(this, Notifications.ID_CAPTURE)
        HotwordService.pauseForCapture()
        speech = SpeechController(this, ::onSpeech)
        readSource(intent)
        if (shouldSpeak || Prefs.speakMode != SpeakMode.NEVER) speaker = Speaker(this)

        setContent {
            RappelTheme {
                CaptureScreen(ui = ui, actions = actions)
            }
        }
        if (savedInstanceState == null) begin()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readSource(intent)
        cancelCountdown()
        speaker?.stop()
        ui = CaptureUi()
        begin()
    }

    private fun readSource(intent: Intent?) {
        source = intent?.getStringExtra(CaptureLauncher.EXTRA_SOURCE) ?: when (intent?.action) {
            Intent.ACTION_ASSIST, Intent.ACTION_VOICE_COMMAND, "android.intent.action.SEARCH_LONG_PRESS" -> CaptureLauncher.SRC_ASSIST
            else -> CaptureLauncher.SRC_SHORTCUT
        }
    }

    private fun begin() {
        triedOffline = false
        if (!speech.available()) {
            ui = ui.copy(stage = Stage.TYPING, message = "Aucun service de reconnaissance vocale sur ce téléphone : écris ton rappel.")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pickerOpen = true
            askMic.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startListening()
    }

    // --- Écoute ------------------------------------------------------------------------------

    private fun startListening() {
        cancelCountdown()
        speaker?.stop()
        ui = ui.copy(listening = true, partial = "", level = 0f, message = null)
        if (Prefs.vibrateOnListen) vibrate(30)
        speech.start(preferOffline = triedOffline)
    }

    private fun onSpeech(e: SpeechEvent) {
        when (e) {
            is SpeechEvent.Rms -> ui = ui.copy(level = ((e.db + 2f) / 12f).coerceIn(0f, 1f))
            is SpeechEvent.Partial -> ui = ui.copy(partial = e.text)
            is SpeechEvent.Final -> {
                ui = ui.copy(listening = false, level = 0f)
                if (e.candidates.isEmpty()) onNothingHeard() else handleText(e.candidates)
            }
            is SpeechEvent.Failed -> {
                ui = ui.copy(listening = false, level = 0f)
                when {
                    SpeechController.isNetworkError(e.code) && !triedOffline -> {
                        triedOffline = true
                        startListening()
                    }
                    e.code == SpeechRecognizer.ERROR_NO_MATCH || e.code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        val heard = ui.partial
                        if (heard.isNotBlank()) handleText(listOf(heard)) else onNothingHeard()
                    }
                    e.code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> lifecycleScope.launch {
                        delay(400)
                        startListening()
                    }
                    e.code == SpeechRecognizer.ERROR_CLIENT -> Unit
                    else -> fail(SpeechController.errorMessage(e.code))
                }
            }
            else -> Unit
        }
    }

    private fun onNothingHeard() {
        when (ui.stage) {
            Stage.LISTEN -> fail("Je n'ai rien entendu.")
            Stage.CONFIRM, Stage.SAVED, Stage.EDIT, Stage.TYPING, Stage.ERROR -> Unit
            else -> ui = ui.copy(message = "Je n'ai pas entendu : choisis ci-dessous ou touche le micro.")
        }
    }

    private fun fail(msg: String) {
        if (ui.stage == Stage.LISTEN || ui.stage == Stage.ERROR) {
            ui = ui.copy(stage = Stage.ERROR, message = msg)
        } else {
            ui = ui.copy(message = msg)
        }
    }

    private fun handleText(candidates: List<String>) {
        val now = java.time.LocalDateTime.now()
        when (ui.stage) {
            Stage.LISTEN, Stage.ERROR, Stage.TYPING, Stage.CONFIRM -> {
                // Parmi les transcriptions proposées, on préfère celle où une date est comprise.
                val parsed = candidates.map { it to FrenchParser.parse(it, now) }
                val best = parsed.firstOrNull { it.second.hasWhen && it.second.title.isNotBlank() } ?: parsed.first()
                ui = ui.copy(draft = Draft.from(best.second, best.first), partial = best.first, message = null)
                proceed()
            }
            Stage.ASK_WHAT -> {
                val text = candidates.first()
                val r = FrenchParser.parse(text, now)
                val title = r.title.ifBlank { text.trim() }
                ui = ui.copy(draft = ui.draft.copy(title = title, spoken = (ui.draft.spoken + " " + text).trim()).mergeWhen(r))
                proceed()
            }
            Stage.ASK_WHEN, Stage.ASK_TIME -> {
                val parsed = candidates.map { FrenchParser.parse(it, now) }
                val r = parsed.firstOrNull { it.hasWhen || it.noDate || it.allDay }
                if (r == null) {
                    ui = ui.copy(message = "Je n'ai pas compris « ${candidates.first()} ». Choisis ci-dessous ou réessaie.")
                    return
                }
                ui = ui.copy(draft = ui.draft.mergeWhen(r), message = null)
                proceed()
            }
            Stage.EDIT, Stage.SAVED -> Unit
        }
    }

    /** Pose la question suivante, ou passe à la confirmation. */
    private fun proceed() {
        val d = ui.draft
        when {
            d.needsWhat -> ask(Stage.ASK_WHAT, "Quel est le rappel ?")
            d.needsWhen -> ask(Stage.ASK_WHEN, "Pour quand ?")
            d.needsTime -> ask(Stage.ASK_TIME, "À quelle heure ?")
            else -> confirm()
        }
    }

    private fun ask(stage: Stage, question: String) {
        ui = ui.copy(stage = stage, partial = "")
        val listen = { if (Prefs.autoListenAnswer && !finishing) startListening() }
        if (shouldSpeak) speaker?.speak(question) { listen() } ?: listen() else lifecycleScope.launch {
            delay(250)
            listen()
        }
    }

    private fun confirm() {
        ui = ui.copy(stage = Stage.CONFIRM, message = null)
        if (Prefs.autoSave) startCountdown()
    }

    private fun startCountdown() {
        cancelCountdown()
        val total = Prefs.autoSaveSeconds.coerceIn(1, 10)
        countdownJob = lifecycleScope.launch {
            for (s in total downTo 1) {
                ui = ui.copy(countdown = s, countdownTotal = total)
                delay(1000)
            }
            ui = ui.copy(countdown = null)
            save()
        }
    }

    private fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        if (ui.countdown != null) ui = ui.copy(countdown = null)
    }

    // --- Enregistrement ------------------------------------------------------------------------

    private fun save() {
        cancelCountdown()
        speech.cancel()
        val d = ui.draft
        if (d.title.isBlank()) {
            ui = ui.copy(stage = Stage.EDIT, message = "Indique ce qu'il faut te rappeler.")
            return
        }
        val existing = d.id?.let { Repo.get(it) }
        val reminder = d.toReminder(existing?.id ?: Repo.newId(), existing)
        ReminderManager.save(this, reminder)
        ui = ui.copy(stage = Stage.SAVED, listening = false, message = null)
        vibrate(20)
        if (shouldSpeak) {
            speaker?.speak("C'est noté : ${reminder.title}, ${d.spokenWhen()}.") { closeSoon(300) } ?: closeSoon(1400)
        } else {
            closeSoon(1400)
        }
    }

    private fun closeSoon(ms: Long) {
        lifecycleScope.launch {
            delay(ms)
            finishCapture()
        }
    }

    private fun finishCapture() {
        if (finishing) return
        finishing = true
        speech.cancel()
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    private fun openApp() {
        val go = {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finishCapture()
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = go()
            })
        } else {
            go()
        }
    }

    private fun vibrate(ms: Long) {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        try {
            v?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    // --- Actions de l'interface ----------------------------------------------------------------

    val actions = object : CaptureActions {
        override fun dismiss() = finishCapture()
        override fun micTap() {
            if (ui.listening) speech.stop() else {
                if (ui.stage == Stage.CONFIRM || ui.stage == Stage.ERROR) ui = ui.copy(stage = Stage.LISTEN)
                startListening()
            }
        }
        override fun restart() {
            cancelCountdown()
            ui = CaptureUi()
            startListening()
        }
        override fun type() {
            cancelCountdown()
            speech.cancel()
            ui = ui.copy(stage = Stage.TYPING, listening = false, message = null)
        }
        override fun submitText(text: String) {
            if (text.isBlank()) return
            cancelCountdown()
            speech.cancel()
            ui = ui.copy(listening = false)
            when (ui.stage) {
                // Réponse écrite à une question : elle complète le rappel en cours.
                Stage.ASK_WHAT, Stage.ASK_WHEN, Stage.ASK_TIME -> handleText(listOf(text))
                else -> {
                    ui = ui.copy(stage = Stage.LISTEN)
                    handleText(listOf(text))
                }
            }
        }
        override fun chip(chip: WhenChip) {
            cancelCountdown()
            speech.cancel()
            ui = ui.copy(draft = chip.apply(ui.draft), listening = false, message = null)
            if (ui.stage == Stage.CONFIRM) return
            proceed()
        }
        override fun edit() {
            cancelCountdown()
            speech.cancel()
            speaker?.stop()
            ui = ui.copy(stage = Stage.EDIT, listening = false, message = null)
        }
        override fun update(draft: Draft) {
            cancelCountdown()
            ui = ui.copy(draft = draft)
        }
        override fun save() = this@CaptureActivity.save()
        override fun stopCountdown() = cancelCountdown()
        override fun stopListening() {
            cancelCountdown()
            if (ui.listening) {
                speech.cancel()
                ui = ui.copy(listening = false, level = 0f)
            }
        }
        override fun openApp() = this@CaptureActivity.openApp()
        override fun pickerOpened(open: Boolean) {
            pickerOpen = open
            if (open) {
                cancelCountdown()
                speech.cancel()
                ui = ui.copy(listening = false)
            }
        }
        override fun afterPick() {
            if (ui.stage != Stage.EDIT && ui.stage != Stage.CONFIRM) proceed()
        }
    }

    override fun onStop() {
        super.onStop()
        // Fenêtre éphémère : si l'utilisateur part ailleurs, on la ferme.
        if (!isChangingConfigurations && !finishing && !pickerOpen && ui.stage != Stage.SAVED) {
            finishCapture()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isVisibleNow = false
        countdownJob?.cancel()
        speech.cancel()
        speaker?.shutdown()
        HotwordService.resumeAfterCapture()
    }

    companion object {
        /** La fenêtre de dictée est à l'écran (la touche volume ne doit pas la relancer). */
        @Volatile
        var isVisibleNow = false
            private set
    }
}

interface CaptureActions {
    fun dismiss()
    fun micTap()
    fun restart()
    fun type()
    fun submitText(text: String)
    fun chip(chip: WhenChip)
    fun edit()
    fun update(draft: Draft)
    fun save()
    fun stopCountdown()
    fun stopListening()
    fun openApp()
    fun pickerOpened(open: Boolean)
    fun afterPick()
}
