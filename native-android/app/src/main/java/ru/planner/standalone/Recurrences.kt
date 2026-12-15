package ru.planner.standalone
import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.temporal.ChronoUnit
@Entity(tableName = "task_series")
data class TaskSeries(@PrimaryKey val id: String, val title: String, val description: String, val time: String, val priority: Int, val start: String, val rule: String, @ColumnInfo(defaultValue = "''") val end: String = "")
object Recurrences {
    val rules = listOf("none" to "Не повторять", "daily" to "Каждый день", "weekly" to "Каждую неделю", "monthly" to "Каждый месяц", "yearly" to "Каждый год")
    fun between(series: TaskSeries, from: LocalDate, to: LocalDate): List<LocalDate> {
        val anchor = LocalDate.parse(series.start)
        var date = maxOf(anchor, from)
        val result = mutableListOf<LocalDate>()
        val limit = if (series.end.isBlank()) to else minOf(to, LocalDate.parse(series.end))
        while (!date.isAfter(limit)) {
            val matches = when(series.rule) {
                "daily" -> true
                "weekly" -> ChronoUnit.DAYS.between(anchor, date) % 7 == 0L
                "monthly" -> date.dayOfMonth == minOf(anchor.dayOfMonth, date.lengthOfMonth())
                "yearly" -> date.month == anchor.month && date.dayOfMonth == minOf(anchor.dayOfMonth, date.lengthOfMonth())
                else -> date == anchor
            }
            if (matches) result.add(date)
            date = date.plusDays(1)
        }
        return result
    }
}
