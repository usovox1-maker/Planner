package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
class CycleStatsTest {
    @Test fun consecutive() {
        val d = LocalDate.of(2026,1,1)
        assertEquals(listOf(2,1), CycleStats.runs(listOf(d,d.plusDays(1),d.plusDays(4))).map { it.size })
    }
    @Test fun intervals() {
        val d = LocalDate.of(2026,1,1)
        assertEquals(listOf(28L,30L), CycleStats.intervals(listOf(d,d.plusDays(28),d.plusDays(58))))
    }
}
