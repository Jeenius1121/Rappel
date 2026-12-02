package com.rappel.app.capture

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

sealed interface SpeechEvent {
    data object Ready : SpeechEvent
    data object Begin : SpeechEvent
    data class Rms(val db: Float) : SpeechEvent
    data object End : SpeechEvent
    data class Partial(val text: String) : SpeechEvent
    data class Final(val candidates: List<String>) : SpeechEvent
    data class Failed(val code: Int) : SpeechEvent
}

/** Reconnaissance vocale Android (celle de Google en général), en français. */
class SpeechController(private val context: Context, private val onEvent: (SpeechEvent) -> Unit) {
    private var recognizer: SpeechRecognizer? = null
    private var session = 0

    var isListening = false
        private set

    fun available(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(preferOffline: Boolean = false) {
        cancel()
        val mySession = ++session
        val r = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            onEvent(SpeechEvent.Failed(SpeechRecognizer.ERROR_CLIENT))
            return
        }
        r.setRecognitionListener(object : RecognitionListener {
            private fun live() = mySession == session
            override fun onReadyForSpeech(params: Bundle?) { if (live()) onEvent(SpeechEvent.Ready) }
            override fun onBeginningOfSpeech() { if (live()) onEvent(SpeechEvent.Begin) }
            override fun onRmsChanged(rmsdB: Float) { if (live()) onEvent(SpeechEvent.Rms(rmsdB)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (live()) onEvent(SpeechEvent.End) }
            override fun onError(error: Int) {
                if (!live()) return
                isListening = false
                onEvent(SpeechEvent.Failed(error))
            }
            override fun onResults(results: Bundle?) {
                if (!live()) return
                isListening = false
                val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                onEvent(SpeechEvent.Final(list.filter { it.isNotBlank() }))
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (!live()) return
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) onEvent(SpeechEvent.Partial(t))
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        recognizer = r
        isListening = true
        try {
            r.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            onEvent(SpeechEvent.Failed(SpeechRecognizer.ERROR_CLIENT))
        }
    }

    /** Arrête l'écoute et demande le résultat de ce qui a déjà été dit. */
    fun stop() {
        recognizer?.stopListening()
    }

    fun cancel() {
        session++
        isListening = false
        recognizer?.let {
            try {
                it.cancel()
                it.destroy()
            } catch (_: Exception) {
            }
        }
        recognizer = null
    }

    companion object {
        fun errorMessage(code: Int): String = when (code) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Je n'ai rien entendu."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                "Pas de connexion pour la reconnaissance vocale."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Autorise le micro pour dicter."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Le micro est occupé, réessaie."
            SpeechRecognizer.ERROR_AUDIO -> "Problème de micro."
            12, 13 -> "Le français n'est pas disponible pour la reconnaissance vocale. " +
                "Installe-le dans les réglages de « Reconnaissance vocale » de Google."
            else -> "La reconnaissance vocale a échoué (code $code)."
        }

        fun isNetworkError(code: Int) = code == SpeechRecognizer.ERROR_NETWORK ||
            code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || code == SpeechRecognizer.ERROR_SERVER || code == 11
    }
}

/** Synthèse vocale pour poser les questions à voix haute. */
class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private val pending = mutableListOf<Pair<String, () -> Unit>>()
    private val callbacks = mutableMapOf<String, () -> Unit>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val engine = tts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    val res = engine.setLanguage(Locale.FRANCE)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) engine.setLanguage(Locale.FRENCH)
                    engine.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) = finish(utteranceId)
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) = finish(utteranceId)
                        override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId)
                    })
                    ready = true
                    pending.forEach { (t, cb) -> speak(t, cb) }
                } else {
                    failed = true
                    pending.forEach { it.second() }
                }
                pending.clear()
            }
        }
    }

    private fun finish(id: String?) {
        main.post { id?.let { callbacks.remove(it)?.invoke() } }
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        if (failed) { onDone(); return }
        if (!ready) { pending += text to onDone; return }
        val id = UUID.randomUUID().toString()
        callbacks[id] = onDone
        // Filet de sécurité si le moteur ne rappelle jamais.
        main.postDelayed({ callbacks.remove(id)?.invoke() }, 8000)
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() {
        callbacks.clear()
        tts?.stop()
    }

    fun shutdown() {
        callbacks.clear()
        pending.clear()
        tts?.shutdown()
        tts = null
    }
}
