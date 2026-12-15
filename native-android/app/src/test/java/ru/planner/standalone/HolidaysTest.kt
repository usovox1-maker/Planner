package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
class HolidaysTest {
    @Test fun federal() = assertEquals(listOf("День Победы"), Holidays.names(LocalDate.of(2027,5,9)))
    @Test fun regional() = assertEquals(listOf("День Республики Татарстан"), Holidays.names(LocalDate.of(2027,8,30)))
    @Test fun ordinary() = assertTrue(Holidays.names(LocalDate.of(2027,8,31)).isEmpty())
}
