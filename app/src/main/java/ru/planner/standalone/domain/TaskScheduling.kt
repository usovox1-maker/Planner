package ru.planner.app.domain

import java.time.LocalDate

object TaskScheduling {
    const val QUICK_MOVE_DAYS = 5

    fun quickMoveDate(from: LocalDate): LocalDate = from.plusDays(QUICK_MOVE_DAYS.toLong())

    fun canMove(completed: Boolean): Boolean = !completed
}
