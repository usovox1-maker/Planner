package ru.planner.standalone

import org.junit.Assert.*
import org.junit.Test

class RecipePageParserTest {
    @Test fun nestedStructuredRecipe() {
        val recipe = RecipePageParser.parse("""<script type="application/ld+json">{"@graph":[{"@type":["Thing","Recipe"],"name":"Суп","recipeIngredient":["Вода","Соль","Соль"],"recipeInstructions":[{"@type":"HowToSection","itemListElement":[{"text":"Вскипятить"},{"text":"Посолить"}]}],"image":{"url":"/photo.jpg"},"totalTime":"PT1H15M"}]}</script>""", "https://example.org/recipe")
        assertEquals("Вода\nСоль", recipe.ingredients)
        assertEquals("Вскипятить\n\nПосолить", recipe.steps)
        assertEquals("https://example.org/photo.jpg", recipe.image)
        assertEquals("1 ч 15 мин", recipe.duration)
    }
    @Test fun legacyRussianFoodWithoutJsonLd() {
        val recipe = RecipePageParser.parse("""<meta property="og:image" content="/photo.jpg"><h1>Салат</h1><table class="ingr"><tr class="ingr_tr1"><td>Огурцы — 2 шт.</td></tr></table><div class="step_images_n"><div class="step_n"><p>Нарезать</p></div><div class="step_n"><p>Перемешать</p></div></div>""", "https://www.russianfood.com/recipes/recipe.php?rid=1")
        assertEquals("Салат",recipe.title)
        assertEquals("Огурцы — 2 шт.",recipe.ingredients)
        assertEquals("Нарезать\n\nПеремешать",recipe.steps)
    }
    @Test fun nonRecipeRejected() {
        assertTrue(runCatching { RecipePageParser.parse("<h1>Новости</h1>", "https://example.org/news") }.isFailure)
    }
}
