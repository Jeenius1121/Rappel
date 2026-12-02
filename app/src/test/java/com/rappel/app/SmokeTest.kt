package com.rappel.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.view.KeyEvent
import com.rappel.app.data.Reminder
import com.rappel.app.reminders.Notifications
import com.rappel.app.reminders.ReminderManager
import com.rappel.app.triggers.MicWidgetProvider
import com.rappel.app.triggers.VolumeKeyService
import org.junit.Assert.assertNull
import java.time.LocalDateTime
import android.content.Intent
import android.os.Looper
import android.view.ViewGroup
import com.rappel.app.capture.CaptureActivity
import com.rappel.app.capture.CaptureLauncher
import com.rappel.app.capture.Chips
import com.rappel.app.capture.Stage
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/**
 * Vérifie que les écrans s'ouvrent sans planter et qu'une dictée va jusqu'au bout,
 * dans un Android simulé. Bloque la publication d'une mise à jour défectueuse.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SmokeTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun idle(ms: Long = 200) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before fun setUp() {
        // Une image toutes les 16 ms (comme un vrai écran) : tests plus rapides.
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        Prefs.init(app)
        Repo.init(app)
        Prefs.lastUpdateCheck = System.currentTimeMillis() // pas d'accès réseau pendant les tests
        Prefs.onboardingDone = true
        Prefs.autoListenAnswer = false
    }

    private fun hasContent(activity: android.app.Activity): Boolean =
        activity.findViewById<ViewGroup>(android.R.id.content).childCount > 0

    @Test fun agendaSAffiche() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        idle()
        assertTrue(hasContent(activity))
    }

    @Test fun reglagesSAffichent() {
        val intent = Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        idle()
        assertTrue(hasContent(activity))
    }

    @Test fun dicteeEcriteJusquALEnregistrement() {
        val activity = Robolectric.buildActivity(CaptureActivity::class.java, CaptureLauncher.intent(app, CaptureLauncher.SRC_TILE))
            .setup().get()
        idle()
        // Pas de reconnaissance vocale dans l'Android simulé : la fenêtre propose d'écrire.
        assertEquals(Stage.TYPING, activity.ui.stage)

        activity.actions.submitText("faire les courses demain à 18h")
        idle()
        assertEquals(Stage.CONFIRM, activity.ui.stage)
        assertEquals("Faire les courses", activity.ui.draft.title)
        assertEquals(LocalDate.now().plusDays(1), activity.ui.draft.date)
        assertEquals(LocalTime.of(18, 0), activity.ui.draft.time)

        // Formulaire de modification, puis enregistrement.
        activity.actions.edit()
        idle()
        assertEquals(Stage.EDIT, activity.ui.stage)
        activity.actions.save()
        idle()
        assertEquals(Stage.SAVED, activity.ui.stage)
        val saved = Repo.items.value.firstOrNull { it.title == "Faire les courses" }
        assertNotNull(saved)
        assertEquals(LocalTime.of(18, 0), saved!!.due!!.toLocalTime())
    }

    @Test fun questionPourQuandPuisEnregistrementAutomatique() {
        val activity = Robolectric.buildActivity(CaptureActivity::class.java, CaptureLauncher.intent(app, CaptureLauncher.SRC_WIDGET))
            .setup().get()
        idle()
        activity.actions.submitText("acheter du pain")
        idle()
        assertEquals(Stage.ASK_WHEN, activity.ui.stage)

        activity.actions.chip(Chips.forWhen().first { it.label == "Demain 9h" })
        idle()
        assertEquals(Stage.CONFIRM, activity.ui.stage)

        // Compte à rebours puis enregistrement tout seul.
        idle(Prefs.autoSaveSeconds * 1000L + 500)
        assertEquals(Stage.SAVED, activity.ui.stage)
        assertTrue(Repo.items.value.any { it.title == "Acheter du pain" && it.due?.toLocalTime() == LocalTime.of(9, 0) })
    }

    @Test fun questionALheureQuandSeuleLaDateEstConnue() {
        val activity = Robolectric.buildActivity(CaptureActivity::class.java, CaptureLauncher.intent(app, CaptureLauncher.SRC_VOLUME))
            .setup().get()
        idle()
        activity.actions.submitText("dentiste lundi")
        idle()
        assertEquals(Stage.ASK_TIME, activity.ui.stage)
        activity.actions.submitText("14h30")
        idle()
        assertEquals(Stage.CONFIRM, activity.ui.stage)
        assertEquals(LocalTime.of(14, 30), activity.ui.draft.time)
    }

    @Test fun ficheDeModificationDepuisUneNotification() {
        val r = ReminderManager.save(app, Reminder(id = Repo.newId(), title = "Garage", due = LocalDateTime.now().plusDays(2)))
        val intent = Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_HIGHLIGHT, r.id)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().get()
        idle(600)
        assertTrue(hasContent(activity))
    }

    @Test fun alarmeAfficheLaNotification() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val r = ReminderManager.save(app, Reminder(id = Repo.newId(), title = "Médicaments", due = LocalDateTime.now().plusSeconds(30)))
        ReminderManager.onAlarm(app, r.id)
        val nm = app.getSystemService(NotificationManager::class.java)
        val n = shadowOf(nm).getNotification(Notifications.notifId(r.id))
        assertNotNull(n)
        assertEquals("Médicaments", n.extras.getString(Notification.EXTRA_TITLE))
        // Boutons « Fait », « +10 min », « +1 h ».
        assertEquals(3, n.actions.size)
    }

    @Test fun widgetSAffiche() {
        val awm = AppWidgetManager.getInstance(app)
        val ids = shadowOf(awm).createWidgets(MicWidgetProvider::class.java, R.layout.widget_mic, 1)
        MicWidgetProvider.refresh(app)
        assertNotNull(shadowOf(awm).getViewFor(ids[0]))
    }

    @Test fun appuiLongSurVolumeOuvreLaDictee() {
        val svc = Robolectric.buildService(VolumeKeyService::class.java).create().get()
        VolumeKeyService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(svc)
        val onKey = VolumeKeyService::class.java.getDeclaredMethod("onKeyEvent", KeyEvent::class.java).apply { isAccessible = true }
        fun key(action: Int) = onKey.invoke(svc, KeyEvent(action, KeyEvent.KEYCODE_VOLUME_DOWN)) as Boolean

        // Appui court : pas de dictée (le volume est réglé normalement).
        assertTrue(key(KeyEvent.ACTION_DOWN))
        idle(100)
        assertTrue(key(KeyEvent.ACTION_UP))
        idle(600)
        assertNull(shadowOf(app).nextStartedActivity)

        // Appui long : la fenêtre de dictée s'ouvre.
        assertTrue(key(KeyEvent.ACTION_DOWN))
        idle(600)
        assertTrue(key(KeyEvent.ACTION_UP))
        val started = shadowOf(app).nextStartedActivity
        assertEquals(CaptureActivity::class.java.name, started?.component?.className)
        assertEquals(CaptureLauncher.SRC_VOLUME, started?.getStringExtra(CaptureLauncher.EXTRA_SOURCE))
    }
}
