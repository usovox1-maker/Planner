package ru.planner.standalone
import org.junit.Assert.*
import org.junit.Test
class SharedRecipeLinkTest {
    @Test fun sharedText() = assertEquals("https://example.org/recipe", SharedRecipeLink.extract("Рецепт https://example.org/recipe"))
    @Test fun noUrl() = assertNull(SharedRecipeLink.extract("Просто текст"))
    @Test fun suffix() = assertEquals(Ingredient("Мука","500","г"), Ingredients.importedLine("Мука — 500 г"))
    @Test fun prefix() = assertEquals(Ingredient("молоко","0,5","л"), Ingredients.importedLine("0,5 л молоко"))
    @Test fun unknown() = assertEquals(Ingredient("Соль по вкусу"), Ingredients.importedLine("Соль по вкусу"))
}
