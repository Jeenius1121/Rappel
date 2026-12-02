package com.rappel.app

import android.Manifest
import android.content.Intent
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import com.rappel.app.data.Prefs
import com.rappel.app.data.Repo
import com.rappel.app.ui.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Réglages cliqués « pour de vrai » dans un Android simulé. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        Prefs.init(app)
        Repo.init(app)
        Prefs.lastUpdateCheck = System.currentTimeMillis()
        Prefs.onboardingDone = true
        Prefs.calendarSync = false
    }

    private fun openSettings() = ActivityScenario.launch<MainActivity>(
        Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true),
    )

    @Test fun synchroAgendaSeCoche() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        openSettings().use {
            compose.onNodeWithText("Synchroniser").performScrollTo()
            compose.onNodeWithText("Synchroniser").performClick()
            compose.waitForIdle()
            assertTrue(Prefs.calendarSync)
            compose.onNodeWithText("Synchroniser").assertIsOn()
            // Visible seulement quand l'interrupteur est activé à l'écran.
            compose.onNodeWithText("Aucun agenda modifiable trouvé.").performScrollTo()
        }
    }

    @Test fun reglageVeilleParDefaut() {
        Prefs.defaultDayBefore = true
        openSettings().use {
            compose.onNodeWithText("Me prévenir aussi la veille").performScrollTo().performClick()
            compose.waitForIdle()
            assertTrue(!Prefs.defaultDayBefore)
        }
    }
}
