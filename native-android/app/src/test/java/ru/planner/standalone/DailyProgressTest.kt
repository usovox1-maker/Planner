package ru.planner.standalone
import org.junit.Assert.assertEquals
import org.junit.Test
class DailyProgressTest {
    @Test fun empty() { assertEquals(0, dailyPercent(0,0)) }
    @Test fun partial() { assertEquals(70, dailyPercent(7,10)); assertEquals(67,dailyPercent(2,3)) }
    @Test fun completeOnlyWhenAllDone() { assertEquals(99,dailyPercent(199,200)); assertEquals(100,dailyPercent(200,200)) }
    @Test fun capsInvalidCounts() { assertEquals(0,dailyPercent(-2,3)); assertEquals(100,dailyPercent(9,3)) }
}
