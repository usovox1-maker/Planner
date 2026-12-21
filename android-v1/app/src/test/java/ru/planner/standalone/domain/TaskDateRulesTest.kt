package ru.planner.standalone.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskDateRulesTest {
    @Test
    fun defaultMoveIsFiveDaysAndCrossesMonthBoundary() {
        assertEquals(
            LocalDate.of(2027, 1, 5),
            TaskDateRules.moveDate(LocalDate.of(2026, 12, 31))
        )
    }

    @Test
    fun completedTasksCannotBeMoved() {
        assertFalse(TaskDateRules.canMove(completed = true))
        assertTrue(TaskDateRules.canMove(completed = false))
    }

    @Test
    fun onlyApprovedReminderIntervalsAreAccepted() {
        assertTrue(TaskDateRules.isValidReminder(null))
        assertTrue(TaskDateRules.isValidReminder(5))
        assertTrue(TaskDateRules.isValidReminder(10))
        assertTrue(TaskDateRules.isValidReminder(15))
        assertFalse(TaskDateRules.isValidReminder(1))
        assertFalse(TaskDateRules.isValidReminder(30))
    }
}
