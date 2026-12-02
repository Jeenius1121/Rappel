package com.rappel.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rappel.app.RappelApp
import com.rappel.app.data.Prefs
import com.rappel.app.reminders.Notifications
import java.util.concurrent.TimeUnit

/** Vérification périodique des mises à jour, installation quand l'appli n'est pas utilisée. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!Prefs.autoUpdate) return Result.success()
        val rel = Updater.check() ?: return Result.success()
        if (RappelApp.isInForeground) {
            // Ne pas fermer l'appli sous les yeux de l'utilisateur : on réessaiera après.
            runSoon(applicationContext, delayMinutes = 20)
            return Result.success()
        }
        Updater.downloadAndInstall(applicationContext, rel)
        return Result.success()
    }

    companion object {
        private const val PERIODIC = "update-check"
        private const val SOON = "update-soon"

        private fun constraints() = Constraints.Builder()
            .setRequiredNetworkType(if (Prefs.updateWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(3, TimeUnit.HOURS)
                .setConstraints(constraints())
                .setInitialDelay(10, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun runSoon(context: Context, delayMinutes: Long) {
            val req = OneTimeWorkRequestBuilder<UpdateWorker>()
                .setConstraints(constraints())
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, req)
        }
    }
}

/** Résultat de l'installation d'une mise à jour. */
class InstallResultReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.rappel.app.INSTALL_RESULT"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                Updater.setState(Updater.State.Idle)
                if (RappelApp.isInForeground) {
                    try {
                        context.startActivity(confirm)
                        return
                    } catch (_: Exception) {
                    }
                }
                val pi = PendingIntent.getActivity(
                    context, 77, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                Notifications.simple(
                    context, Notifications.ID_UPDATE, Notifications.CH_UPDATES,
                    "Nouvelle version de Rappel prête",
                    "Touche ici pour l'installer. Astuce : autorise « Installer des applis inconnues » pour Rappel " +
                        "et les prochaines mises à jour se feront toutes seules.",
                    pi,
                )
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Updater.setState(Updater.State.Idle)
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "code $status"
                val text = when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation annulée."
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Version incompatible avec celle installée ($msg). Désinstalle puis réinstalle Rappel."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Pas assez d'espace pour installer la mise à jour."
                    else -> "Échec de l'installation : $msg"
                }
                Prefs.lastUpdateError = text
                Updater.setState(Updater.State.Error(text))
            }
        }
    }
}
