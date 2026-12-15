package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
class RecurrencesTest {
    private fun series(rule: String) = TaskSeries("x","x","","",0,"2026-01-31",rule)
    @Test fun weekdaysAndSelectedDaysRespectEnd() {
        val start=LocalDate.of(2026,2,2)
        val base=series("weekdays").copy(start=start.toString(),end=start.plusDays(6).toString())
        assertEquals((0L..4L).map{start.plusDays(it)},Recurrences.between(base,start,start.plusDays(14)))
        assertEquals(listOf(start,start.plusDays(2)),Recurrences.between(base.copy(rule="days",weekdays=5),start,start.plusDays(14)))
    }
    @Test fun monthEnd() { assertEquals(listOf(LocalDate.of(2026,2,28),LocalDate.of(2026,3,31)), Recurrences.between(series("monthly"),LocalDate.of(2026,2,1),LocalDate.of(2026,3,31))) }
    @Test fun weekly() { assertEquals(listOf(LocalDate.of(2026,2,7)), Recurrences.between(series("weekly"),LocalDate.of(2026,2,1),LocalDate.of(2026,2,8))) }
}
