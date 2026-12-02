package com.rappel.app.triggers

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.rappel.app.R
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.data.Fmt
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.ui.MainActivity
import java.time.LocalDateTime

/** Widget d'écran d'accueil : gros bouton micro + prochain rappel. */
class MicWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        update(context, manager, ids)
    }

    companion object {
        fun refresh(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val ids = manager.getAppWidgetIds(ComponentName(context, MicWidgetProvider::class.java))
                if (ids.isNotEmpty()) update(context, manager, ids)
            } catch (_: Exception) {
            }
        }

        private fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            Prefs.init(context)
            Repo.init(context)
            val now = LocalDateTime.now()
            val next = Repo.items.value
                .filter { !it.done && it.due != null }
                .mapNotNull { r -> r.eventTime(Prefs.allDayTime)?.let { r to it } }
                .filter { (r, t) -> if (r.allDay) !t.toLocalDate().isBefore(now.toLocalDate()) else t.isAfter(now.minusMinutes(5)) }
                .minByOrNull { it.second }
            val subtitle = next?.let { (r, _) -> r.title + " · " + Fmt.whenLabel(r, now) } ?: "Rien de prévu"

            val open = PendingIntent.getActivity(
                context, 12, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val dictate = CaptureLauncher.pendingIntent(context, CaptureLauncher.SRC_WIDGET, 8)
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_mic).apply {
                    setTextViewText(R.id.widget_subtitle, subtitle)
                    setOnClickPendingIntent(R.id.widget_mic, dictate)
                    setOnClickPendingIntent(R.id.widget_text, open)
                }
                manager.updateAppWidget(id, views)
            }
        }
    }
}
