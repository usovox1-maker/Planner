package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
class SearchTextTest {
    @Test fun partialRussian() { assertTrue(SearchText.matches("МОЛО","Молоко","")); assertTrue(SearchText.matches("елка","Ёлка","")) }
    @Test fun multipleWords() { assertTrue(SearchText.matches("суп кур","Суп","Курица")); assertFalse(SearchText.matches("суп рыба","Суп","Курица")) }
}
