package ru.planner.standalone

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun click(text: String) = compose.onNode(hasText(text) and hasClickAction()).performClick()
    private fun field(label: String, value: String) =
        compose.onNode(hasText(label) and hasSetTextAction()).performTextInput(value)
    @Test fun menuAndTrashNavigate() {
        click("Меню")
        click("Корзина")
        compose.onNodeWithText("Записи хранятся 30 дней").assertExists()
    }
    @Test fun taskEditorAndVoiceControl() {
        click("Добавить задачу")
        compose.onAllNodesWithTag("voice-input").onFirst().assertExists()
        val title = "Тестовая задача " + System.nanoTime()
        field("Название",title)
        click("Сохранить")
        compose.waitUntil(10000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(title).assertExists()
    }
    @Test fun shoppingQuickAddCreatesListAndProduct() {
        click("Покупки")
        click("Новый список")
        val name = "Список " + System.nanoTime()
        field("Название списка",name)
        click("Создать")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Добавить продукт").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("quick-add").performClick()
        field("Продукт","Тестовый продукт")
        click("Сохранить")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Тестовый продукт").fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun noteEditorAndRecipeImportDialog() {
        click("Заметки")
        click("Новая заметка")
        val title = "Заметка " + System.nanoTime()
        field("Заголовок",title)
        field("Текст","Текст проверки")
        click("Сохранить")
        compose.waitUntil(10000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        click("Рецепты")
        click("Импорт по ссылке")
        compose.onNodeWithText("Импорт рецепта по ссылке").assertExists()
        click("Отмена")
        click("Новый рецепт вручную")
        click("Отмена")
        compose.onNodeWithText("Импорт по ссылке").assertExists()
    }
    @Test fun movieAndBirthdayEditorsCancel() {
        click("Заметки")
        click("Фильмы")
        click("Добавить фильм")
        compose.onAllNodesWithTag("voice-input").onFirst().assertExists()
        click("Отмена")
        click("Меню")
        click("Дни рождения")
        click("Добавить день рождения")
        field("Имя", "Тест")
        click("Отмена")
        click("Назад")
        click("Резервная копия")
        compose.onNode(hasText("Создать копию") and hasClickAction()).assertIsNotEnabled()
        click("Назад")
        click("Настройки оформления")
        click("Тёмная")
        click("Системная")
        click("Назад")
        click("Цикл · защищённый раздел")
        compose.onNodeWithText("PIN-код").assertExists()
    }
}
