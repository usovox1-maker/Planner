package ru.planner.standalone

import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private fun click(text: String) {
        val destination = listOf("План","Покупки","Заметки","Рецепты","Меню").indexOf(text)
        if(destination >= 0 && compose.onAllNodesWithTag("nav-$destination").fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithTag("nav-$destination").performClick()
        else compose.onNode(hasText(text) and hasClickAction()).performClick()
    }
    private fun field(label: String, value: String) =
        compose.onNode(hasText(label) and hasSetTextAction()).performTextInput(value)
    private fun capture(name: String) {
        compose.waitForIdle()
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val ui = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
        val bitmap = ui.takeScreenshot() ?: return
        try {
            val pipes = ui.executeShellCommandRw("mkdir -p /sdcard/Download/planner-tests; cat > /sdcard/Download/planner-tests/$name.png")
            pipes[0].close()
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).use {
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { bitmap.recycle() }
    }
    @Test fun actualEmulatorWindowMatchesRequestedResolution() {
        val expected = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("expectedResolution") ?: return
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val bounds = compose.activity.windowManager.currentWindowMetrics.bounds
            org.junit.Assert.assertEquals(expected, "${bounds.width()}x${bounds.height()}")
        }
    }
    @Test fun menuAndTrashNavigate() {
        click("Меню")
        click("Корзина")
        compose.onNodeWithText("Записи хранятся 30 дней").assertExists()
    }
    @Test fun taskEditorAndVoiceControl() {
        compose.onNodeWithTag("quick-add").performClick()
        compose.onAllNodesWithTag("voice-input").onFirst().assertExists()
        val title = "Тестовая задача " + System.nanoTime()
        field("Название",title)
        compose.activityRule.scenario.recreate()
        compose.onNode(hasText("Название") and hasSetTextAction()).assertTextContains(title)
        click("Сохранить")
        compose.waitUntil(15000){compose.onAllNodes(hasText("Название") and hasSetTextAction()).fetchSemanticsNodes().isEmpty()}
        compose.onNodeWithTag("plan-tasks").performScrollToNode(hasText(title))
        compose.onNodeWithText(title).assertExists()
        capture("task-created")
        click(title)
        compose.onNode(hasText("Название") and hasSetTextAction()).performTextReplacement(title + " изменена")
        click("Сохранить")
        compose.waitUntil(15000){compose.onAllNodes(hasText("Название") and hasSetTextAction()).fetchSemanticsNodes().isEmpty()}
        compose.waitUntil(10000) { compose.onAllNodesWithText(title + " изменена").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Поиск").performClick()
        field("Поиск по приложению", title)
        compose.waitUntil(10000) { compose.onAllNodesWithText(title + " изменена").fetchSemanticsNodes().isNotEmpty() }
        click(title + " изменена")
        click("Открыть раздел")
        compose.waitUntil(10000){compose.onAllNodesWithText("Редактирование").fetchSemanticsNodes().isNotEmpty()}
        compose.onNode(hasText("Название") and hasSetTextAction()).assertTextContains(title+" изменена")
        click("Отмена")
        compose.onNodeWithTag("plan-tasks").performScrollToIndex(0)
        compose.onNodeWithTag("day-progress").assertExists()
    }
    @Test fun shoppingQuickAddCreatesListAndProduct() {
        click("Покупки")
        click("Новый список")
        val name = "Список " + System.nanoTime()
        field("Название списка",name)
        click("Создать")
        compose.waitUntil(10000) { kotlinx.coroutines.runBlocking { PlannerDb.get(compose.activity).shopping().lists().first().any { it.title == name } } }
        val controls = if(compose.onAllNodesWithTag("shopping-controls").fetchSemanticsNodes().isNotEmpty()) "shopping-controls" else "shopping-products"
        compose.onNodeWithTag(controls).performScrollToNode(hasText("Добавить продукт"))
        compose.onNodeWithTag("quick-add").performClick()
        field("Продукт","Тестовый продукт")
        click("Сохранить")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Куплено: 0 из 1").fetchSemanticsNodes().isNotEmpty() }
        if(compose.onAllNodesWithText("Тестовый продукт").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("shopping-products").performScrollToNode(hasText("Тестовый продукт"))
        compose.onNodeWithText("Тестовый продукт").assertExists()
        capture("shopping-created")
    }
    @Test fun noteEditorAndRecipeImportDialog() {
        click("Заметки")
        click("Новая заметка")
        val title = "Заметка " + System.nanoTime()
        field("Заголовок",title)
        field("Текст","Текст проверки")
        click("Сохранить")
        compose.waitUntil(10000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        capture("note-created")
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
    @Test fun planViewsAndStoreScreen() {
        click("План")
        click("Неделя")
        compose.onNodeWithText("План на неделю").assertExists()
        click("Месяц")
        compose.onNodeWithText("План на месяц").assertExists()
        click("День")
        compose.onNodeWithTag("plan-tasks").performScrollToNode(hasText("По часам"))
        click("По часам")
        compose.onNodeWithTag("plan-tasks").performScrollToNode(hasText("09:00"))
        compose.onNodeWithText("09:00").assertExists()
        click("Покупки")
        compose.waitUntil(10000){compose.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0}
        click("План")
        compose.waitUntil(10000){compose.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON == 0}
    }
    @Test fun datedShoppingListOpensFromPlan() {
        val id=java.util.UUID.randomUUID().toString()
        val title="Список на дату "+id.take(5)
        val db=PlannerDb.get(compose.activity)
        kotlinx.coroutines.runBlocking { db.shopping().addList(ShoppingList(id,title,day=java.time.LocalDate.now().toString())) }
        click("План")
        compose.waitForIdle()
        compose.onNodeWithTag("plan-tasks").performScrollToNode(hasText(title,substring=true))
        compose.onNode(hasText(title,substring=true) and hasClickAction()).performClick()
        compose.waitUntil(10000){compose.onAllNodesWithTag("shopping-products").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("shopping-products").assertExists()
    }
    @Test fun movieQuickAddAndViewSwitch() {
        click("Заметки")
        click("Фильмы")
        click("Галерея")
        click("Список")
        compose.onNodeWithTag("quick-add").performClick()
        compose.onNodeWithText("Карточка фильма").assertExists()
        click("Отмена")
    }
    @Test fun movieImportActionIsVisibleAndValidatesLink() {
        click("Заметки")
        click("Фильмы")
        compose.onNodeWithTag("movie-import-link").assertIsDisplayed().performClick()
        compose.onNodeWithText("Импорт фильма по ссылке").assertExists()
        compose.onNode(hasText("Импортировать") and hasClickAction()).assertIsNotEnabled()
        field("Ссылка на фильм", "https://en.wikipedia.org/wiki/Inception")
        compose.onNode(hasText("Импортировать") and hasClickAction()).assertIsEnabled()
        capture("movie-import-dialog")
        click("Отмена")
    }

    @Test fun recipeTransfersSelectedIngredientsAndMergesQuantities() {
        val db = PlannerDb.get(compose.activity)
        val id = java.util.UUID.randomUUID().toString()
        val listId = java.util.UUID.randomUUID().toString()
        val title = "Тест переноса " + id.take(8)
        val listName = "Список для рецепта " + id.take(8)
        kotlinx.coroutines.runBlocking {
            db.recipes().save(Recipe(id, null, title, "Мука; 500; г\nСоль; 2; г", "Смешать", "", "", "", ""))
            db.shopping().addList(ShoppingList(listId, listName))
            db.shopping().addItem(ShoppingItem("existing-$id", listId, "Мука", "1", "кг", "Прочее"))
        }
        click("Рецепты")
        val listing = compose.onNodeWithTag("recipe-list")
        listing.performScrollToNode(hasTestTag("recipe-transfer-$id"))
        compose.onNodeWithTag("recipe-transfer-$id").performClick()
        val dialog = compose.onNodeWithTag("transfer-dialog-list")
        dialog.performScrollToNode(hasText(listName))
        click(listName)
        dialog.performScrollToNode(hasTestTag("transfer-ingredient-1"))
        compose.onNodeWithTag("transfer-ingredient-1").assertIsOn().performClick()
        compose.onNodeWithTag("transfer-ingredient-1").assertIsOff()
        capture("recipe-transfer")
        click("Добавить")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Список «$listName»: ингредиенты добавлены (1).").fetchSemanticsNodes().isNotEmpty() }
        click("Закрыть")
        val result = kotlinx.coroutines.runBlocking { db.shopping().snapshot(listId) }
        org.junit.Assert.assertEquals(1, result.size)
        org.junit.Assert.assertEquals("1.5", result.single().quantity)
        org.junit.Assert.assertEquals("кг", result.single().unit)
        listing.performScrollToNode(hasText(title))
        click(title)
        compose.onNodeWithTag("editor-transfer").assertIsDisplayed().performClick()
        dialog.performScrollToNode(hasText("Создать новый список"))
        click("Создать новый список")
        dialog.performScrollToNode(hasText("Название списка"))
        val newName = "Новый список " + id.take(8)
        compose.onNode(hasText("Название списка") and hasSetTextAction()).performTextReplacement(newName)
        click("Добавить")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Список «$newName»: ингредиенты добавлены (2).").fetchSemanticsNodes().isNotEmpty() }
        click("Закрыть")
        kotlinx.coroutines.runBlocking {
            val created = db.shopping().lists().first().single { it.title == newName }
            val items = db.shopping().snapshot(created.id)
            org.junit.Assert.assertEquals(setOf("Мука", "Соль"), items.map { it.title }.toSet())
            org.junit.Assert.assertEquals("500", items.single { it.title == "Мука" }.quantity)
        }
    }

    @Test fun lightThemeHasBlackTextAndGreenActionContrast() {
        val colors = plannerColors(false)
        val black = androidx.compose.ui.graphics.Color.Black
        listOf(colors.primary, colors.onBackground, colors.onSurface, colors.onSurfaceVariant,
            colors.onPrimaryContainer, colors.onSecondaryContainer, colors.onTertiaryContainer).forEach {
            org.junit.Assert.assertEquals(black, it)
        }
        org.junit.Assert.assertEquals(androidx.compose.ui.text.font.FontWeight.Medium, plannerTypography(false).bodyLarge.fontWeight)
        org.junit.Assert.assertTrue((colors.onPrimary.luminance() + .05f) / (plannerActionColor(colors).luminance() + .05f) >= 4.5f)
    }
    @Test fun savedRecipeShowsMainPhotoInListAndEditor() {
        val context = compose.activity
        val id = java.util.UUID.randomUUID().toString()
        val photoName = java.util.UUID.randomUUID().toString()
        val directory = java.io.File(context.filesDir, "recipe_photos").apply { mkdirs() }
        val file = java.io.File(directory, photoName)
        val bitmap = android.graphics.Bitmap.createBitmap(640, 480, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.rgb(120, 160, 85))
            file.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { bitmap.recycle() }
        val title = "Рецепт с главным фото " + System.nanoTime()
        kotlinx.coroutines.runBlocking {
            PlannerDb.get(context).recipes().save(Recipe(id, null, title, "Огурец", "Нарезать", "4", "10 мин", photoName, ""))
        }
        click("Рецепты")
        val list = compose.onNodeWithTag("recipe-list")
        list.performScrollToNode(hasText(title))
        val description = "Главное фото: " + title
        compose.waitUntil(10000) {
            compose.onAllNodesWithContentDescription(description, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(description, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("recipe-card-" + id).assertExists()
        capture("recipe-list-thumbnail")
        click(title)
        compose.waitUntil(10000) {
            compose.onAllNodesWithContentDescription("Фото рецепта").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Фото рецепта").assertIsDisplayed()
        click("Отмена")
        list.performScrollToNode(hasText(title))
        compose.waitUntil(10000) {
            compose.onAllNodesWithContentDescription(description, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(description, useUnmergedTree = true).assertIsDisplayed()
    }
    @Test fun liveRecipeImportFromLink() {
        click("Рецепты")
        click("Импорт по ссылке")
        field("Ссылка на рецепт", "https://www.russianfood.com/recipes/recipe.php?rid=177829")
        click("Импортировать")
        compose.waitUntil(90000) {
            compose.onAllNodesWithContentDescription("Фото рецепта").fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("Не удалось импортировать:", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Фото рецепта").assertExists()
        compose.onNode(hasText("Сохранить") and hasClickAction()).assertIsEnabled()
        capture("recipe-import-preview")
        click("Сохранить")
        compose.waitUntil(10000) { kotlinx.coroutines.runBlocking { PlannerDb.get(compose.activity).recipes().recipes().first().any { it.title == "Рагу из курицы и картофеля" } } }
        compose.onNodeWithTag("recipe-list").performScrollToNode(hasText("Рагу из курицы и картофеля"))
        compose.waitUntil(10000) { compose.onAllNodesWithContentDescription("Главное фото: Рагу из курицы и картофеля", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Главное фото: Рагу из курицы и картофеля", useUnmergedTree = true).assertIsDisplayed()
        capture("recipe-imported-thumbnail")
    }
}
