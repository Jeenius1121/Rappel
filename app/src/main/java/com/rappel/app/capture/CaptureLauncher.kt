package com.rappel.app.capture

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rappel.app.R
import com.rappel.app.RappelApp
import com.rappel.app.reminders.Notifications
import com.rappel.app.triggers.VolumeKeyService

/** Ouverture de la fenêtre de dictée depuis n'importe quel déclencheur. */
object CaptureLauncher {
    const val ACTION_CAPTURE = "com.rappel.app.CAPTURE"
    const val EXTRA_SOURCE = "source"

    const val SRC_APP = "app"
    const val SRC_TILE = "tile"
    const val SRC_WIDGET = "widget"
    const val SRC_SHORTCUT = "shortcut"
    const val SRC_VOLUME = "volume"
    const val SRC_HOTWORD = "hotword"
    const val SRC_ASSIST = "assist"
    const val SRC_NOTIFICATION = "notification"

    fun intent(context: Context, source: String): Intent =
        Intent(context, CaptureActivity::class.java)
            .setAction(ACTION_CAPTURE)
            .putExtra(EXTRA_SOURCE, source)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    fun pendingIntent(context: Context, source: String, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode, intent(context, source),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * Lance la dictée depuis l'arrière-plan (touche volume, mot-clé…).
     * Android limite l'ouverture d'écrans depuis l'arrière-plan : on passe par le service
     * d'accessibilité ou l'autorisation « afficher par-dessus » quand c'est possible, sinon
     * une notification plein écran prend le relais.
     */
    fun launchFromBackground(context: Context, source: String) {
        val a11y = VolumeKeyService.instance
        val canStart = a11y != null || RappelApp.isInForeground || Settings.canDrawOverlays(context)
        if (canStart) {
            try {
                (a11y ?: context).startActivity(intent(a11y ?: context, source))
                return
            } catch (_: Exception) {
            }
        }
        showFallbackNotification(context, source)
    }

    private fun showFallbackNotification(context: Context, source: String) {
        if (!Notifications.canPost(context)) return
        val pi = pendingIntent(context, source, 5)
        val builder = NotificationCompat.Builder(context, Notifications.CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle("🎤 Je t'écoute")
            .setContentText("Touche ici pour dicter ton rappel")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setTimeoutAfter(30_000)
            .setContentIntent(pi)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT < 34 || nm?.canUseFullScreenIntent() == true) {
            builder.setFullScreenIntent(pi, true)
        }
        try {
            NotificationManagerCompat.from(context).notify(Notifications.ID_CAPTURE, builder.build())
        } catch (_: SecurityException) {
        }
    }
}
