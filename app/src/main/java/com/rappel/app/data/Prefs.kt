package com.rappel.app.data

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

/** Quand lire les questions à voix haute. */
enum class SpeakMode { NEVER, HANDS_FREE, ALWAYS }

/** Geste sur la touche de volume qui déclenche la dictée. */
enum class KeyGesture { LONG_PRESS, DOUBLE_PRESS }

/** Réglages de l'application (SharedPreferences). */
object Prefs {
    private lateinit var sp: SharedPreferences
    private val _changes = MutableStateFlow(0)

    /** Incrémenté à chaque modification : permet à l'interface de se rafraîchir. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences("rappel_settings", Context.MODE_PRIVATE)
        sp.registerOnSharedPreferenceChangeListener(listener)
    }

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _changes.value++ }

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    private fun int(key: String, def: Int) = sp.getInt(key, def)
    private fun setInt(key: String, v: Int) = sp.edit().putInt(key, v).apply()

    // --- Dictée ---------------------------------------------------------------------------
    var speakMode: SpeakMode
        get() = runCatching { SpeakMode.valueOf(sp.getString("speakMode", null) ?: "") }.getOrDefault(SpeakMode.HANDS_FREE)
        set(v) = sp.edit().putString("speakMode", v.name).apply()

    /** Après « Pour quand ? », écouter directement la réponse. */
    var autoListenAnswer: Boolean
        get() = bool("autoListenAnswer", true)
        set(v) = setBool("autoListenAnswer", v)

    /** Enregistrer tout seul quand tout est compris (après un court compte à rebours). */
    var autoSave: Boolean
        get() = bool("autoSave", true)
        set(v) = setBool("autoSave", v)

    var autoSaveSeconds: Int
        get() = int("autoSaveSeconds", 3)
        set(v) = setInt("autoSaveSeconds", v)

    /** Ouvrir le micro dès qu'on ouvre l'application. */
    var listenOnAppOpen: Boolean
        get() = bool("listenOnAppOpen", false)
        set(v) = setBool("listenOnAppOpen", v)

    /** Bip / vibration au début de l'écoute. */
    var vibrateOnListen: Boolean
        get() = bool("vibrateOnListen", true)
        set(v) = setBool("vibrateOnListen", v)

    // --- Rappels ---------------------------------------------------------------------------
    /** Minutes avant l'événement pour prévenir, par défaut. */
    var defaultRemindBefore: Int
        get() = int("defaultRemindBefore", 0)
        set(v) = setInt("defaultRemindBefore", v)

    /** Prévenir aussi la veille, à la même heure (nouveaux rappels). */
    var defaultDayBefore: Boolean
        get() = bool("defaultDayBefore", true)
        set(v) = setBool("defaultDayBefore", v)

    /** Heure de notification des rappels « toute la journée » (minutes depuis minuit). */
    var allDayMinutes: Int
        get() = int("allDayMinutes", 9 * 60)
        set(v) = setInt("allDayMinutes", v)

    val allDayTime: LocalTime get() = LocalTime.of(allDayMinutes / 60, allDayMinutes % 60)

    var calendarSync: Boolean
        get() = bool("calendarSync", false)
        set(v) = setBool("calendarSync", v)

    var calendarId: Long
        get() = sp.getLong("calendarId", -1L)
        set(v) = sp.edit().putLong("calendarId", v).apply()

    // --- Déclencheurs ------------------------------------------------------------------------
    var volumeKeyCode: Int
        get() = int("volumeKeyCode", KeyEvent.KEYCODE_VOLUME_DOWN)
        set(v) = setInt("volumeKeyCode", v)

    var volumeGesture: KeyGesture
        get() = runCatching { KeyGesture.valueOf(sp.getString("volumeGesture", null) ?: "") }.getOrDefault(KeyGesture.LONG_PRESS)
        set(v) = sp.edit().putString("volumeGesture", v.name).apply()

    var hotwordEnabled: Boolean
        get() = bool("hotwordEnabled", false)
        set(v) = setBool("hotwordEnabled", v)

    var hotword: String
        get() = sp.getString("hotword", null)?.takeIf { it.isNotBlank() } ?: "rappel"
        set(v) = sp.edit().putString("hotword", v.trim().lowercase()).apply()

    /** Continuer d'écouter le mot-clé écran éteint (consomme plus de batterie). */
    var hotwordScreenOff: Boolean
        get() = bool("hotwordScreenOff", false)
        set(v) = setBool("hotwordScreenOff", v)

    // --- Mises à jour --------------------------------------------------------------------------
    var autoUpdate: Boolean
        get() = bool("autoUpdate", true)
        set(v) = setBool("autoUpdate", v)

    var updateWifiOnly: Boolean
        get() = bool("updateWifiOnly", false)
        set(v) = setBool("updateWifiOnly", v)

    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0L)
        set(v) = sp.edit().putLong("lastUpdateCheck", v).apply()

    /** Dernière version connue publiée (pour afficher « mise à jour disponible »). */
    var latestVersionCode: Int
        get() = int("latestVersionCode", 0)
        set(v) = setInt("latestVersionCode", v)

    var latestVersionName: String
        get() = sp.getString("latestVersionName", "") ?: ""
        set(v) = sp.edit().putString("latestVersionName", v).apply()

    var latestNotes: String
        get() = sp.getString("latestNotes", "") ?: ""
        set(v) = sp.edit().putString("latestNotes", v).apply()

    var lastUpdateError: String
        get() = sp.getString("lastUpdateError", "") ?: ""
        set(v) = sp.edit().putString("lastUpdateError", v).apply()

    /** Version installée lors du dernier démarrage (pour afficher « mis à jour »). */
    var lastRunVersionCode: Int
        get() = int("lastRunVersionCode", 0)
        set(v) = setInt("lastRunVersionCode", v)

    // --- Divers ------------------------------------------------------------------------------
    var onboardingDone: Boolean
        get() = bool("onboardingDone", false)
        set(v) = setBool("onboardingDone", v)
}
