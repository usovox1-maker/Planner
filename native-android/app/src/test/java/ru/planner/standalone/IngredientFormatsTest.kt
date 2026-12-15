package ru.planner.standalone
import org.junit.Assert.*
import org.junit.Test
class IngredientFormatsTest {
    @Test fun fraction() = assertEquals("1.5", Ingredients.merge(Ingredient("Соль","1/2","ч.л"), Ingredient("Соль","1","ч.л"))?.quantity)
    @Test fun fullUnit() = assertEquals(Ingredient("Паприка","1/2","ч.л"), Ingredients.importedLine("Паприка. ½ чайной ложки." .replace("Паприка.","Паприка")))
    @Test fun range() = assertEquals(Ingredient("Грибы","400-500","г"), Ingredients.importedLine("Грибы 400-500 гр.;"))
    @Test fun rangeNotMerged() = assertNull(Ingredients.merge(Ingredient("Грибы","400-500","г"), Ingredient("Грибы","100","г")))
}
