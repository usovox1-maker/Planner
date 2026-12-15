package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate
class BirthdayDatesTest {
    @Test fun leapDay() {
        val person = Birthday("1","A",2,29,null,"")
        assertEquals(LocalDate.of(2027,2,28), BirthdayDates.occurrence(person,2027))
    }
    @Test fun nextYear() {
        val person = Birthday("1","A",1,1,null,"")
        assertEquals(LocalDate.of(2027,1,1), BirthdayDates.next(person,LocalDate.of(2026,12,31)))
    }
}
