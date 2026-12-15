package ru.planner.standalone

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

abstract class PlannerWidget(private val kind: String) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { PlannerWidgets.render(context, manager, ids, kind) } finally { pending.finish() }
        }
    }
}
class TodayWidget : PlannerWidget("today")
class CalendarWidget : PlannerWidget("calendar")
class ShoppingWidget : PlannerWidget("shopping")
class QuickAddWidget : PlannerWidget("quick")

internal object PlannerWidgets {
    private val providers = listOf(TodayWidget::class.java to "today", CalendarWidget::class.java to "calendar",
        ShoppingWidget::class.java to "shopping", QuickAddWidget::class.java to "quick")
    suspend fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        for ((provider, kind) in providers) render(context, manager, manager.getAppWidgetIds(ComponentName(context, provider)), kind)
    }
    suspend fun render(context: Context, manager: AppWidgetManager, ids: IntArray, kind: String) {
        if (ids.isEmpty()) return
        val db = PlannerDb.get(context)
        val today = LocalDate.now()
        val title: String
        val body: String
        when (kind) {
            "today" -> {
                title = "Сегодня · " + today.format(DateTimeFormatter.ofPattern("dd.MM"))
                val tasks = db.tasks().observe(today.toString()).first()
                body = if (tasks.isEmpty()) "Нет задач" else tasks.take(8).joinToString("\n") { (if (it.completed) "✓ " else "○ ") + it.title }
            }
            "calendar" -> {
                val month = YearMonth.from(today)
                title = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru")))
                val taskDays = db.tasks().observeRange(month.atDay(1).toString(), month.atEndOfMonth().toString()).first().map { it.day }.toSet()
                body = buildString {
                    append("Пн Вт Ср Чт Пт Сб Вс\n")
                    val offset = month.atDay(1).dayOfWeek.value - 1
                    repeat(offset) { append("   ") }
                    for (day in 1..month.lengthOfMonth()) {
                        append(day.toString().padStart(2))
                        append(if (month.atDay(day).toString() in taskDays) "•" else " ")
                        if ((offset + day) % 7 == 0) append("\n")
                    }
                }
            }
            "shopping" -> {
                title = "Покупки"
                val items = db.shopping().allItems().first().filterNot { it.bought }
                body = if (items.isEmpty()) "Нет покупок" else items.take(8).joinToString("\n") { "○ " + listOf(it.title, it.quantity, it.unit).filter { part -> part.isNotBlank() }.joinToString(" ") }
            }
            else -> { title = "Быстрое добавление"; body = "Новая задача" }
        }
        for (id in ids) {
            val intent = Intent(context, MainActivity::class.java).putExtra("planner_widget", kind)
            val open = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(context.packageName, R.layout.planner_widget)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_body, body)
            views.setTextViewText(R.id.widget_action, if (kind == "quick") "+ Добавить" else "Открыть")
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(id, views)
        }
    }
}
