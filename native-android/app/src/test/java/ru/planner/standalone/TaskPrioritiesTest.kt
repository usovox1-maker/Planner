package ru.planner.standalone
import org.junit.Test
import org.junit.Assert.*
class TaskPrioritiesTest {
    @Test fun validTimes() { assertTrue(TaskPriorities.validTime("")); assertTrue(TaskPriorities.validTime("23:59")); assertFalse(TaskPriorities.validTime("24:01")); assertFalse(TaskPriorities.validTime("9:00")) }
    @Test fun priorities() { assertEquals("Высокий", TaskPriorities.label(3)); assertEquals("Без приоритета", TaskPriorities.label(0)) }
}
