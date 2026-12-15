package ru.planner.standalone
import org.junit.Assert.*
import org.junit.Test
class IngredientsTest {
    @Test fun mass() = assertEquals("750", Ingredients.merge(Ingredient("Мука","500","г"), Ingredient("мука","0,25","кг"))?.quantity)
    @Test fun volume() = assertEquals("1.5", Ingredients.merge(Ingredient("Молоко","1","л"), Ingredient("молоко","500","мл"))?.quantity)
    @Test fun incompatible() = assertNull(Ingredients.merge(Ingredient("Мука","1","кг"), Ingredient("Мука","1","л")))
    @Test fun unknown() = assertNull(Ingredients.merge(Ingredient("Соль","по вкусу",""), Ingredient("Соль","1","г")))
    @Test fun parse() = assertEquals(Ingredient("Мука","500","г"), Ingredients.parse("Мука; 500; г").single())
}
