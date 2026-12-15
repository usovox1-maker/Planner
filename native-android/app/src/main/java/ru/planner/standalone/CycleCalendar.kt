package ru.planner.standalone

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal object CycleStats {
    fun runs(days: List<LocalDate>): List<List<LocalDate>> {
        val result = mutableListOf<MutableList<LocalDate>>()
        for (day in days.distinct().sorted()) {
            if (result.lastOrNull()?.lastOrNull()?.plusDays(1) == day) result.last().add(day)
            else result.add(mutableListOf(day))
        }
        return result
    }
    fun intervals(starts: List<LocalDate>): List<Long> = starts.distinct().sorted().zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }
}

@Composable
internal fun CycleCalendar(month: YearMonth, selected: LocalDate, entries: List<CycleEntry>, enabled: Boolean, changeMonth: (YearMonth) -> Unit, select: (LocalDate) -> Unit) {
    val records = entries.associateBy { it.date }
    val bleedingDays = entries.filter { it.bleeding != "Нет" }.map { LocalDate.parse(it.date) }
    val runs = CycleStats.runs(bleedingDays)
    // Only count a start when the preceding day was explicitly recorded as no bleeding.
    val starts = runs.map { it.first() }.filter { records[it.minusDays(1).toString()]?.bleeding == "Нет" }
    val intervals = CycleStats.intervals(starts).filter { interval -> interval > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { changeMonth(month.minusMonths(1)) }, enabled = enabled) { Text("‹") }
            Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru"))), modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { changeMonth(month.plusMonths(1)) }, enabled = enabled) { Text("›") }
        }
        Row { listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").forEach { Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
        val offset = month.atDay(1).dayOfWeek.value - 1
        repeat(6) { week ->
            Row {
                repeat(7) { column ->
                    val number = week * 7 + column - offset + 1
                    if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f).height(48.dp))
                    else {
                        val day = month.atDay(number)
                        val entry = records[day.toString()]
                        val bleeding = entry != null && entry.bleeding != "Нет"
                        val colors = if (bleeding) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
                            else ButtonDefaults.buttonColors(containerColor = if (day == selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface)
                        Button(onClick = { select(day) }, enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp), colors = colors) {
                            Text(number.toString() + if (day == selected) "•" else "")
                        }
                    }
                }
            }
        }
        Text("Выделены отмеченные дни менструации.")
        Text("Последняя серия отмеченных дней: " + (runs.lastOrNull()?.size?.toString() ?: "нет данных"))
        Text(if (intervals.isEmpty()) "Недостаточно подтверждённых начал цикла" else "Средний интервал между отмеченными началами: " + String.format(Locale.forLanguageTag("ru"), "%.1f", intervals.average()) + " дн.")
        Text("Пропуски записей могут влиять на расчёт.", style = MaterialTheme.typography.bodySmall)
    }
}
