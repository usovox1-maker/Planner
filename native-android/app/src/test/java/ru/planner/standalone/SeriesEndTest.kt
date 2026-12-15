package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
class SeriesEndTest {
    @Test fun inclusiveEnd() {
        val s = TaskSeries("a","a","","",0,"2026-12-01","daily","2026-12-03")
        assertEquals(3, Recurrences.between(s,LocalDate.of(2026,12,1),LocalDate.of(2026,12,10)).size)
    }
    @Test fun afterEnd() {
        val s = TaskSeries("a","a","","",0,"2026-12-01","daily","2026-12-03")
        assertTrue(Recurrences.between(s,LocalDate.of(2026,12,4),LocalDate.of(2026,12,10)).isEmpty())
    }
}
