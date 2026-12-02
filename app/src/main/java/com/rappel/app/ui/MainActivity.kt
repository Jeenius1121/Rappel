package com.rappel.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rappel.app.RappelApp
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.Prefs
import com.rappel.app.reminders.Notifications
import com.rappel.app.triggers.HotwordService
import com.rappel.app.ui.theme.RappelTheme
import com.rappel.app.update.Updater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private enum class Screen { AGENDA, SETTINGS }

    private var screen by mutableStateOf(Screen.AGENDA)
    private var resumeTick by mutableIntStateOf(0)
    private var highlight by mutableStateOf<Long?>(null)
    private var startHotwordOnResume = false

    private var notifAskedByUserAt = 0L

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        resumeTick++
        // Réponse instantanée = Android n'a même pas affiché la question (refus définitif) :
        // on ouvre directement les réglages de notification de l'appli.
        if (!granted && notifAskedByUserAt > 0 && SystemClock.elapsedRealtime() - notifAskedByUserAt < 500) {
            openNotificationSettings()
        }
        notifAskedByUserAt = 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        savedInstanceState?.getString(STATE_SCREEN)?.let { name ->
            screen = Screen.entries.firstOrNull { it.name == name } ?: Screen.AGENDA
        }
        val fresh = savedInstanceState == null
        readIntent(intent)

        setContent {
            RappelTheme {
                when (screen) {
                    Screen.AGENDA -> AgendaScreen(
                        resumeTick = resumeTick,
                        highlight = highlight,
                        onHighlightConsumed = { highlight = null },
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onDictate = ::dictate,
                        onRequestNotifications = ::requestNotifications,
                    )
                    Screen.SETTINGS -> SettingsScreen(
                        resumeTick = resumeTick,
                        onBack = { screen = Screen.AGENDA },
                        onDictate = ::dictate,
                        onRequestNotifications = ::requestNotifications,
                    )
                }
            }
        }

        if (fresh) {
            // Première ouverture : on demande tout de suite l'autorisation des notifications.
            if (Build.VERSION.SDK_INT >= 33 && !Notifications.canPost(this) && !Prefs.onboardingDone) {
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (Prefs.listenOnAppOpen && highlight == null && !startHotwordOnResume) {
                dictate()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        intent ?: return
        val id = intent.getLongExtra(EXTRA_HIGHLIGHT, -1L)
        if (id >= 0) {
            highlight = id
            screen = Screen.AGENDA
        }
        if (intent.getBooleanExtra(EXTRA_START_HOTWORD, false)) startHotwordOnResume = true
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) screen = Screen.SETTINGS
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        if (startHotwordOnResume) {
            startHotwordOnResume = false
            HotwordService.start(this)
        } else if (Prefs.hotwordEnabled && HotwordService.status.value == HotwordService.Status.STOPPED) {
            // L'appli est à l'écran : c'est le bon moment pour relancer l'écoute si elle s'est arrêtée.
            HotwordService.start(this)
        }
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck > UPDATE_CHECK_INTERVAL_MS) {
            RappelApp.scope.launch { Updater.check() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_SCREEN, screen.name)
    }

    private fun dictate() {
        startActivity(CaptureLauncher.intent(this, CaptureLauncher.SRC_APP))
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifAskedByUserAt = SystemClock.elapsedRealtime()
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // Autorisation accordée mais notifications coupées dans les réglages.
            openNotificationSettings()
        }
    }

    private fun openNotificationSettings() {
        if (Notifications.canPost(this)) return
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
        }
    }

    companion object {
        const val EXTRA_HIGHLIGHT = "highlight"
        const val EXTRA_START_HOTWORD = "start_hotword"
        const val EXTRA_OPEN_SETTINGS = "open_settings"
        private const val STATE_SCREEN = "screen"
        private const val UPDATE_CHECK_INTERVAL_MS = 30 * 60_000L
    }
}
