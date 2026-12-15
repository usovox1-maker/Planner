package ru.planner.standalone

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportTest {
    @Test fun recipeReadsStructuredMetadataAndRejectsEmptyRecord() {
        val good = """<script type="application/ld+json">{"@type":"Recipe","name":"Салат","recipeIngredient":["Огурец"],"recipeInstructions":[{"@type":"HowToStep","text":"Нарезать"}],"image":"https://example.com/photo.jpg"}</script>"""
        val recipe = RecipeImporter.parse(good, "https://example.com/recipe")
        assertEquals("Салат", recipe.title)
        assertEquals("Нарезать", recipe.steps)
        assertTrue(runCatching { RecipeImporter.parse("""<script type="application/ld+json">{"@type":"Recipe","name":"Пустой рецепт"}</script>""", "https://example.com/recipe") }.isFailure)
    }
    @Test fun movieReadsMetadataAndRejectsUnsupportedPage() {
        val good = """<script type="application/ld+json">{"@type":"Movie","name":"Фильм","datePublished":"2024-01-01","genre":["Драма"]}</script>"""
        assertEquals("2024", MovieImporter.parse(good, "https://example.com/movie").year)
        assertTrue(runCatching { MovieImporter.parse("<html>Not a film</html>", "https://example.com/movie") }.isFailure)
    }
}
