package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
class VoiceProductsTest {
    @Test fun spokenNumbers() {
        assertEquals(listOf(Ingredient("молоко","2","л"),Ingredient("яйца","10","шт")),VoiceProducts.parse("молоко два литра, яйца десять штук"))
    }
    @Test fun compound() { assertEquals(Ingredient("мука","250","г"),VoiceProducts.parse("двести пятьдесят граммов мука").single()) }
    @Test fun fraction() { assertEquals(Ingredient("вода","1,5","л"),VoiceProducts.parse("вода полтора литра").single()) }
    @Test fun preserveName() { assertEquals(Ingredient("три сыра"),VoiceProducts.parse("три сыра").single()) }
    @Test fun noPunctuation() {
        assertEquals(listOf(Ingredient("хлеб"),Ingredient("молоко","2","л"),Ingredient("яйца","10","шт"),Ingredient("огурцы")),VoiceProducts.parse("хлеб молоко два литра яйца десять штук огурцы"))
        assertEquals(listOf(Ingredient("молоко"),Ingredient("яблоки"),Ingredient("хлеб")),VoiceProducts.parse("молоко яблоки хлеб"))
    }
    @Test fun actualDictationRegression() {
        val products=VoiceProducts.parse("свинина колбаса молоко 1 л говядины")
        assertEquals(listOf("свинина","колбаса","молоко","говядина"),products.map{it.title})
        assertEquals(listOf("Мясо и птица","Колбасные изделия","Молочные продукты","Мясо и птица"),products.map{ProductCategories.suggest(it.title)})
    }
    @Test fun decimal() { assertEquals(Ingredient("молоко","1,5","л"),VoiceProducts.parse("молоко 1,5 литра").single()) }
}
