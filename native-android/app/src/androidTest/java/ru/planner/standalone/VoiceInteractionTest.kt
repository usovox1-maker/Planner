package ru.planner.standalone

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.speech.RecognizerIntent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun section(index: Int) = compose.onNodeWithTag("nav-$index").performClick()
    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()
    private fun microphone() = compose.onAllNodesWithTag("voice-input").onFirst()

    // Intercept only the documented speech activity and supply a synthetic RESULT_OK.
    // This exercises the real click, ActivityResult launcher and text insertion, not acoustic recognition.
    private fun dictate(spoken: String) {
        val result = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,arrayListOf(spoken))
        val monitor = instrumentation.addMonitor(IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            Instrumentation.ActivityResult(Activity.RESULT_OK,result),true)
        try {
            microphone().performClick()
            compose.onNodeWithTag("voice-start-system").assertIsDisplayed().performClick()
            compose.waitUntil(10000) {
                compose.onAllNodes(hasSetTextAction() and hasText(spoken,substring=true)).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("System recognition intent was launched",monitor.hits > 0)
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun speechClickAndReturnTextAcrossSections() {
        // Plan: voice search
        section(0); dictate("планголос")
        // Shopping: list editor
        section(1); click("Новый список"); dictate("покупкиголос"); click("Отмена")
        // Notes and movies: search fields
        section(2); dictate("заметкиголос"); click("Фильмы"); dictate("фильмголос")
        // Recipes: search
        section(3); dictate("рецептголос")
        // Birthdays: creation form
        section(4); click("Дни рождения"); click("Добавить день рождения"); dictate("деньголос"); click("Отмена")
        compose.onNodeWithTag("nav-4").assertExists()
    }

    @Test fun canceledSystemRecognitionDoesNotClosePlanner() {
        val monitor = instrumentation.addMonitor(IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true)
        try {
            section(0)
            microphone().performClick()
            compose.onNodeWithTag("voice-start-system").performClick()
            compose.waitForIdle()
            assertTrue("System recognition intent was launched", monitor.hits > 0)
            compose.onNodeWithTag("day-progress").assertExists()
        } finally { instrumentation.removeMonitor(monitor) }
        // Second attempt still works after a canceled first attempt.
        dictate("повторголос")
    }

    @Test fun offlineVoiceUnavailableOrListeningKeepsPlannerOpen() {
        val monitor = instrumentation.addMonitor(IntentFilter(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null),true)
        try {
            instrumentation.uiAutomation.grantRuntimePermission(compose.activity.packageName,android.Manifest.permission.RECORD_AUDIO)
            section(0)
            microphone().performClick()
            compose.onNodeWithTag("voice-start-offline").performClick()
            compose.waitUntil(10000) {
                compose.onAllNodesWithText("Слушаю…").fetchSemanticsNodes().isNotEmpty() ||
                    compose.onAllNodesWithText("Закрыть").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("Offline mode must not launch external recognition", monitor.hits == 0)
            if (compose.onAllNodesWithText("Отмена").fetchSemanticsNodes().isNotEmpty()) click("Отмена")
            else if (compose.onAllNodesWithText("Закрыть").fetchSemanticsNodes().isNotEmpty()) click("Закрыть")
            compose.onNodeWithTag("day-progress").assertExists()
        } finally { instrumentation.removeMonitor(monitor) }
    }
}
