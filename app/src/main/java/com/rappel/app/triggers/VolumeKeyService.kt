package com.rappel.app.triggers

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.rappel.app.capture.CaptureActivity
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.KeyGesture
import com.rappel.app.data.Prefs

/**
 * Service d'accessibilité : un appui long (ou un double appui) sur une touche de volume
 * ouvre la dictée, depuis n'importe quel écran, même téléphone verrouillé (écran allumé).
 * Un appui normal continue de régler le volume.
 */
class VolumeKeyService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var longPending: Runnable? = null
    private var longFired = false
    private var tracking = false
    private var singlePending: Runnable? = null
    private var lastTapAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.init(this)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != Prefs.volumeKeyCode) return false
        // Pendant un appel, une vidéo ou de la musique, la touche garde son rôle habituel.
        if (!tracking && passThrough()) return false
        return when (Prefs.volumeGesture) {
            KeyGesture.LONG_PRESS -> onLongPressMode(event)
            KeyGesture.DOUBLE_PRESS -> onDoublePressMode(event)
        }
    }

    private fun passThrough(): Boolean {
        if (CaptureActivity.isVisibleNow) return true
        val am = getSystemService(AudioManager::class.java) ?: return false
        val mode = am.mode
        if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_RINGTONE) return true
        return am.isMusicActive
    }

    private fun onLongPressMode(e: KeyEvent): Boolean {
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount == 0) {
                    cancelLong()
                    tracking = true
                    longFired = false
                    val r = Runnable {
                        longPending = null
                        longFired = true
                        trigger()
                    }
                    longPending = r
                    handler.postDelayed(r, LONG_PRESS_MS)
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                cancelLong()
                if (!longFired) adjustVolume(e.keyCode)
                longFired = false
                return true
            }
        }
        return false
    }

    private fun onDoublePressMode(e: KeyEvent): Boolean {
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount > 0) return true
                val now = SystemClock.uptimeMillis()
                val pending = singlePending
                if (pending != null && now - lastTapAt < DOUBLE_PRESS_MS) {
                    handler.removeCallbacks(pending)
                    singlePending = null
                    tracking = true
                    trigger()
                } else {
                    lastTapAt = now
                    tracking = true
                    val code = e.keyCode
                    val r = Runnable {
                        singlePending = null
                        adjustVolume(code)
                    }
                    singlePending = r
                    handler.postDelayed(r, DOUBLE_PRESS_MS)
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                return true
            }
        }
        return false
    }

    private fun cancelLong() {
        longPending?.let { handler.removeCallbacks(it) }
        longPending = null
    }

    /** Rejoue l'appui court : le volume change normalement. */
    private fun adjustVolume(keyCode: Int) {
        val am = getSystemService(AudioManager::class.java) ?: return
        val dir = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { am.adjustSuggestedStreamVolume(dir, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI) }
    }

    private fun trigger() {
        vibrate()
        CaptureLauncher.launchFromBackground(this, CaptureLauncher.SRC_VOLUME)
    }

    private fun vibrate() {
        val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        runCatching { v?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private const val LONG_PRESS_MS = 450L
        private const val DOUBLE_PRESS_MS = 350L

        /** Service actif (sert aussi à ouvrir la dictée depuis l'arrière-plan). */
        @Volatile
        var instance: VolumeKeyService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, VolumeKeyService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
