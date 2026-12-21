package ru.planner.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TaskSchedulingTest {
    @Test fun quickMoveAddsFiveCalendarDaysAcrossMonthBoundary() {
        assertEquals(LocalDate.of(2027, 1, 4), TaskScheduling.quickMoveDate(LocalDate.of(2026, 12, 30)))
    }

    @Test fun completedTasksCannotBeMoved() {
        assertFalse(TaskScheduling.canMove(completed = true))
        assertTrue(TaskScheduling.canMove(completed = false))
    }
}
