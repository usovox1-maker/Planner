package ru.planner.standalone.domain

import java.time.LocalDate

object TaskDateRules {
    val reminderChoicesMinutes: Set<Int> = setOf(5, 10, 15)

    fun canMove(completed: Boolean): Boolean = !completed

    fun moveDate(date: LocalDate, daysForward: Long = 5): LocalDate {
        require(daysForward > 0) { "Перенос возможен только на будущую дату" }
        return date.plusDays(daysForward)
    }

    fun isValidReminder(minutes: Int?): Boolean =
        minutes == null || minutes in reminderChoicesMinutes
}
