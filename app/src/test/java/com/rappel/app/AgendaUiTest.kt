package com.rappel.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.test.core.app.ActivityScenario
import com.rappel.app.data.Prefs
import com.rappel.app.data.Reminder
import com.rappel.app.data.Repo
import com.rappel.app.ui.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** L'écran agenda, utilisé « pour de vrai » dans un Android simulé. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AgendaUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        Prefs.init(app)
        Repo.init(app)
        Prefs.lastUpdateCheck = System.currentTimeMillis()
        Prefs.onboardingDone = true
        Prefs.listenOnAppOpen = false
    }

    @Test fun joursRestantsEtOnglets() {
        val inFive = LocalDate.now().plusDays(5)
        Repo.upsert(Reminder(id = Repo.newId(), title = "Contrôle technique", due = inFive.atTime(12, 0)))
        Repo.upsert(Reminder(id = Repo.newId(), title = "Acheter des piles", due = null))
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag("agenda").performScrollToKey("next")
            compose.onNodeWithText("PROCHAIN").assertIsDisplayed()
            compose.onNodeWithTag("agenda").performScrollToKey("day-$inFive")
            compose.onAllNodesWithText("Contrôle technique").onFirst().assertExists()
            compose.onAllNodesWithText("Dans 5 jours").onFirst().assertExists()

            compose.onNodeWithText("À faire", substring = true).performClick()
            compose.onNodeWithText("Acheter des piles").assertIsDisplayed()
            compose.onNodeWithText("Terminés").performClick()
            compose.onNodeWithText("Rien de terminé", substring = true).assertExists()
        }
    }
}
