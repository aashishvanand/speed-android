package me.aashishvanand.speed

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On a real device or emulator, in demo mode so no network is used: the app
 * launches, shows a result, and opens History. The JVM tests cover the rest;
 * this catches what Robolectric can't (manifest, R8-free startup, real windows).
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun launch(scene: String): ActivityScenario<MainActivity> {
        val intent = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra("demo", scene)
        return ActivityScenario.launch(intent)
    }

    @Test fun showsTheDemoResultAndOpensHistory() {
        launch("result").use {
            compose.onNodeWithText("Speed Test Result").assertIsDisplayed()
            compose.onNodeWithText("Test Again").assertIsDisplayed()
            compose.onNodeWithContentDescription("History").performClick()
            compose.onNodeWithText("History").assertIsDisplayed()
        }
    }
}
