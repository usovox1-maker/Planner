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
    @Test fun fallbackAndObservedHistory() {
        val first=LocalDate.of(2025,1,1)
        fun marked(start:LocalDate, length:Int)=(0 until length).map { CycleEntry(start.plusDays(it.toLong()).toString(),"Средняя","","") }
        val initial=CycleStats.estimate(marked(first,5),CycleOptions(26,7),first.plusDays(2))
        assertEquals(26,initial.length)
        assertEquals(7,initial.duration)
        assertFalse(initial.basedOnHistory)
        val second=first.plusDays(28)
        val estimate=CycleStats.estimate(marked(first,5)+marked(second,6),CycleOptions(26,7),second.plusDays(2))
        assertEquals(28,estimate.length)
        assertEquals(5,estimate.duration)
        assertEquals(second.plusDays(28),estimate.next)
        assertTrue(estimate.expected(second.plusDays(28)))
        assertFalse(estimate.expected(second.plusDays(33)))
        assertTrue(estimate.expected(second.plusDays(56)))
        assertEquals(second.plusDays(56),estimate.nextOnOrAfter(second.plusDays(33)))
        assertTrue(estimate.basedOnHistory)
    }
    @Test fun noRecordsAndTrashDoNotPredict() {
        val date=LocalDate.of(2025,1,1)
        assertNull(CycleStats.estimate(emptyList(),CycleOptions(),date).next)
        assertNull(CycleStats.estimate(listOf(CycleEntry(date.toString(),"Средняя","","",123)),CycleOptions(),date).next)
    }
}
