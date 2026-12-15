package ru.planner.standalone
import org.junit.Assert.assertEquals
import org.junit.Test
class ProductCategoriesTest {
    @Test fun normalized() = assertEquals("свекла красная", ProductCategories.key("  СВЁКЛА   красная "))
    @Test fun dairy() = assertEquals("Молочные продукты", ProductCategories.suggest("Молоко 2,5%"))
    @Test fun vegetables() = assertEquals("Овощи и фрукты", ProductCategories.suggest("Свежие огурцы"))
    @Test fun unknown() = assertEquals("Прочее", ProductCategories.suggest("Пакеты"))
}
