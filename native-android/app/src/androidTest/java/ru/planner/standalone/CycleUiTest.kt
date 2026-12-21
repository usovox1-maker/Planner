package ru.planner.standalone

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class CycleUiTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private fun click(value:String)=compose.onNode(hasText(value) and hasClickAction()).performClick()
    @Test fun secureSummarySettingsAndCalendarDay() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val security=CycleSecurity(context)
        val vault=CycleVault(context)
        val pin="745198"
        check(!security.configured)
        security.setup(pin)
        try {
            val today=LocalDate.now()
            vault.save(CycleEntry(today.minusDays(1).toString(),"Средняя","",""))
            compose.onNodeWithTag("nav-4").performClick()
            click("Цикл · защищённый раздел")
            compose.onNode(hasSetTextAction() and hasText("PIN-код")).performTextInput(pin)
            click("Войти")
            compose.waitUntil(15000){compose.onAllNodesWithText("Сводка").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithText("Сводка").assertExists()
            click("Настройки")
            compose.onNodeWithText("Обычная длина цикла").assertExists()
            compose.onNodeWithText("Напоминание о месячных").assertDoesNotExist()
            compose.onNodeWithText("Уведомления цикла отключены.").assertExists()
            click("Сохранить")
            compose.waitUntil(10000){compose.onAllNodesWithText("Настройки «Цикл»").fetchSemanticsNodes().isEmpty()}
            assertEquals(CycleOptions(),vault.options())
            compose.onNodeWithContentDescription(cycleDate(today)).performScrollTo().performClick()
            compose.onNodeWithText("Запись за день").assertExists()
            compose.onNodeWithText("Средняя").assertDoesNotExist()
            compose.onNode(hasText("Первый день месячных",substring=true) and hasClickAction()).performScrollTo().performClick()
            compose.waitUntil(10000){vault.read().count{it.date>=today.toString()&&it.bleeding!="Нет"}==6}
            compose.onNode(hasText("Закрыть раздел") and hasClickAction()).performScrollTo().performClick()
            compose.onNodeWithText("Цикл · защищённый раздел").assertExists()
        } finally { security.resetPinAndData(pin){vault.clearAll()} }
    }
}
