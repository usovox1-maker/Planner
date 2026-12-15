package ru.planner.standalone

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val today = LocalDate.now()
        val now = LocalTime.now()
        val db = PlannerDb.get(context)
        return try {
            db.tasks().catchUp(today.toString())
            if (context.getSharedPreferences("plan_settings", Context.MODE_PRIVATE).getBoolean("auto_move_overdue", false)) db.tasks().moveOverdue(today.toString())
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel("planner_reminders", "Напоминания", NotificationManager.IMPORTANCE_DEFAULT))
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
            if (!manager.areNotificationsEnabled()) return Result.success()
            val prefs = context.getSharedPreferences("reminder_delivery", Context.MODE_PRIVATE)
            val delivered = if (prefs.getString("day", "") == today.toString()) prefs.getStringSet("ids", emptySet()).orEmpty().toMutableSet() else mutableSetOf()
            fun send(id: String, title: String, body: String) {
                if (id in delivered) return
                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val notification = NotificationCompat.Builder(context, "planner_reminders").setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title).setContentText(body).setContentIntent(open).setAutoCancel(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
                manager.notify(id, 1, notification)
                delivered.add(id)
                prefs.edit().putString("day", today.toString()).putStringSet("ids", delivered.toSet()).commit()
            }
            for (task in db.tasks().pendingForDay(today.toString())) {
                val time = runCatching { LocalTime.parse(task.time) }.getOrNull() ?: continue
                if (!now.isBefore(time)) send("task:" + task.id, "Напоминание о задаче", task.title)
            }
            if (!now.isBefore(LocalTime.of(9, 0))) for (person in db.birthdays().all()) {
                if (BirthdayDates.occurrence(person, today.year) == today) send("birthday:" + person.id, "День рождения", person.name)
            }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { Result.retry() }
    }
    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("planner-reminders", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
