package com.rappel.app

import android.app.Application
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.update.UpdateWorker
import com.rappel.app.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class RappelApp : Application() {

    companion object {
        /** Portée des tâches de fond de l'application. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** L'utilisateur a l'application à l'écran (on évite alors d'installer une mise à jour). */
        val isInForeground: Boolean
            get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    override fun onCreate() {
        super.onCreate()
        // Le strict minimum, protégé : même en cas de bug ailleurs, les mises à jour
        // automatiques doivent continuer de fonctionner pour pouvoir corriger l'appli.
        Prefs.init(this)
        Repo.init(this)
        safe { Notifications.createChannels(this) }
        safe { UpdateWorker.schedule(this) }
        safe {
            if (Prefs.lastRunVersionCode != BuildConfig.VERSION_CODE) {
                Prefs.lastRunVersionCode = BuildConfig.VERSION_CODE
                ReminderManager.rescheduleAll(this)
            }
        }
        safe {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onStop(owner: LifecycleOwner) {
                    // L'utilisateur vient de quitter l'appli : bon moment pour installer une mise à jour en attente.
                    if (Prefs.autoUpdate && Prefs.latestVersionCode > BuildConfig.VERSION_CODE) {
                        UpdateWorker.runSoon(this@RappelApp, delayMinutes = 1)
                    }
                }
            })
        }
        safe { Updater.cleanup(this) }
        safe { publishShortcuts() }
    }

    /** Appui long sur l'icône de l'appli → « Dicter un rappel ». */
    private fun publishShortcuts() {
        val dictate = ShortcutInfoCompat.Builder(this, "dictate")
            .setShortLabel(getString(R.string.dictate_label))
            .setLongLabel(getString(R.string.dictate_long_label))
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_dictate))
            .setIntent(CaptureLauncher.intent(this, CaptureLauncher.SRC_SHORTCUT))
            .build()
        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(dictate))
    }

    private inline fun safe(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            Log.e("Rappel", "Erreur au démarrage", t)
        }
    }
}
