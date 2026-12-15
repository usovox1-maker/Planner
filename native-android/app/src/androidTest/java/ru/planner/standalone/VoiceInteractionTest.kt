package ru.planner.standalone

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // AndroidX ActivityResultRegistry test double. It tests the real Compose click,
    // launch contract, language extras, result callback, and field insertion. No fake microphone audio.
    private inner class SpeechRegistry(private val context: android.content.Context) : ActivityResultRegistry() {
        var spoken = ""
        var canceled = false
        var failLaunch = false
        var launches = 0
        override fun <I,O> onLaunch(requestCode:Int, contract:ActivityResultContract<I,O>, input:I, options:ActivityOptionsCompat?) {
            val intent = contract.createIntent(context,input)
            assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH,intent.action)
            assertEquals("ru-RU",intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
            launches++
            if(failLaunch) throw ActivityNotFoundException("Test: unavailable speech service")
            val code = if(canceled) Activity.RESULT_CANCELED else Activity.RESULT_OK
            val data = if(canceled) null else Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,arrayListOf(spoken))
            Handler(Looper.getMainLooper()).post { dispatchResult(requestCode,code,data) }
        }
    }
    private fun withSpeechRegistry(): SpeechRegistry {
        compose.waitUntil(10000) { compose.onAllNodesWithTag("nav-0").fetchSemanticsNodes().isNotEmpty() }
        val registry = SpeechRegistry(compose.activity)
        val owner = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        val activity = compose.activity
        val db = PlannerDb.get(activity)
        compose.runOnUiThread {
            activity.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    Planner(db.tasks(),db.shopping(),db.notes(),db.recipes(),db.movies(),db.birthdays(),"",{})
                }
            }
        }
        compose.waitForIdle()
        return registry
    }

    private fun dictate(registry:SpeechRegistry,spoken:String) {
        compose.runOnIdle { registry.spoken = spoken; registry.canceled = false; registry.failLaunch = false }
        val previous = registry.launches
        microphone().performClick()
        compose.onNodeWithTag("voice-start-system").assertIsDisplayed().performClick()
        compose.waitUntil(10000) {
            compose.onAllNodes(hasSetTextAction() and hasText(spoken,substring=true)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(previous+1,registry.launches)
    }
    @Test fun speechClickAndReturnTextAcrossSections() {
        val registry = withSpeechRegistry()
        section(0); dictate(registry,"планголос")
        section(1); click("Новый список"); dictate(registry,"покупкиголос"); click("Отмена")
        section(2); dictate(registry,"заметкиголос"); click("Фильмы"); dictate(registry,"фильмголос")
        section(3); dictate(registry,"рецептголос")
        section(4); click("Дни рождения"); click("Добавить день рождения"); dictate(registry,"деньголос"); click("Отмена")
        assertEquals(6,registry.launches)
    }

    @Test fun canceledAndMissingSpeechServiceKeepPlannerOpen() {
        val registry = withSpeechRegistry()
        compose.runOnIdle { registry.canceled = true }
        microphone().performClick()
        compose.onNodeWithTag("voice-start-system").performClick()
        compose.waitForIdle()
        assertEquals(1,registry.launches)
        compose.onNodeWithTag("day-progress").assertExists()
        compose.runOnIdle { registry.canceled = false; registry.failLaunch = true }
        microphone().performClick()
        compose.onNodeWithTag("voice-start-system").performClick()
        compose.onNodeWithText("Системное окно диктовки недоступно. Попробовать распознавание внутри приложения?").assertExists()
        click("Отмена")
        compose.onNodeWithTag("day-progress").assertExists()
        dictate(registry,"повторголос")
    }

    // Actual Android offline service path (not mocked): either listening or actionable failure.
    @Test fun offlineVoiceUnavailableOrListeningKeepsPlannerOpen() {
        instrumentation.uiAutomation.grantRuntimePermission(compose.activity.packageName,android.Manifest.permission.RECORD_AUDIO)
        section(0)
        microphone().performClick()
        compose.onNodeWithTag("voice-start-offline").performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("Слушаю…").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("Закрыть").fetchSemanticsNodes().isNotEmpty()
        }
        if (compose.onAllNodesWithText("Отмена").fetchSemanticsNodes().isNotEmpty()) click("Отмена")
        else if (compose.onAllNodesWithText("Закрыть").fetchSemanticsNodes().isNotEmpty()) click("Закрыть")
        compose.onNodeWithTag("day-progress").assertExists()
        assertFalse(compose.activity.isFinishing)
    }
}
