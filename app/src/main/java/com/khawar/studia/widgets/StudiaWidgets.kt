package com.khawar.studia.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.khawar.studia.MainActivity
import com.khawar.studia.R
import com.khawar.studia.data.AppData
import com.khawar.studia.data.CustomTask
import com.khawar.studia.data.DataFile
import com.khawar.studia.data.StudyInterval
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class WidgetKind { DAILY, WEEKLY, FOCUS, SUBJECTS, TODAY }

abstract class StudiaWidgetProvider(private val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetRenderer.update(context, manager, ids, kind)
    }

    override fun onEnabled(context: Context) = WidgetRenderer.refreshAll(context)
}

class DailyWidgetProvider : StudiaWidgetProvider(WidgetKind.DAILY)
class WeeklyWidgetProvider : StudiaWidgetProvider(WidgetKind.WEEKLY)
class FocusWidgetProvider : StudiaWidgetProvider(WidgetKind.FOCUS)
class SubjectsWidgetProvider : StudiaWidgetProvider(WidgetKind.SUBJECTS)
class TodayWidgetProvider : StudiaWidgetProvider(WidgetKind.TODAY)

class WidgetTaskActionReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("task_id") ?: return
        val action = intent.getStringExtra("task_action") ?: return
        val file = File(context.filesDir, "studia.json")
        val parsed = runCatching { DataFile.read(file.readText()) }.getOrNull() as? DataFile.Result.Ok ?: return
        val now = System.currentTimeMillis()
        val updated = parsed.data.copy(
            customTasks = parsed.data.customTasks.map { task ->
                if (task.id != id) task else when (action) {
                    "complete" -> {
                        val elapsed = task.trackedMillis + (task.timerStartedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
                        task.copy(completed = !task.completed, completedAt = if (!task.completed) now else null,
                            trackedMillis = elapsed, timerStartedAt = null)
                    }
                    "timer" -> if (task.timerStartedAt == null && !task.completed) task.copy(timerStartedAt = now)
                        else task.copy(trackedMillis = task.trackedMillis + (task.timerStartedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L), timerStartedAt = null)
                    else -> task
                }
            },
            savedAt = now,
        )
        val tmp = File(file.path + ".widget.tmp")
        runCatching {
            tmp.writeText(DataFile.json.encodeToString(AppData.serializer(), updated))
            if (!tmp.renameTo(file)) tmp.copyTo(file, overwrite = true)
        }.onSuccess { WidgetRenderer.refreshAll(context) }
    }
}

private object WidgetRenderer {
    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        listOf(
            DailyWidgetProvider::class.java to WidgetKind.DAILY,
            WeeklyWidgetProvider::class.java to WidgetKind.WEEKLY,
            FocusWidgetProvider::class.java to WidgetKind.FOCUS,
            SubjectsWidgetProvider::class.java to WidgetKind.SUBJECTS,
            TodayWidgetProvider::class.java to WidgetKind.TODAY,
        ).forEach { (klass, kind) ->
            val ids = manager.getAppWidgetIds(ComponentName(context, klass))
            if (ids.isNotEmpty()) update(context, manager, ids, kind)
        }
    }

    fun update(context: Context, manager: AppWidgetManager, ids: IntArray, kind: WidgetKind) {
        val data = runCatching {
            val file = File(context.filesDir, "studia.json")
            if (!file.exists()) AppData() else when (val result = DataFile.read(file.readText())) {
                is DataFile.Result.Ok -> result.data
                is DataFile.Result.Bad -> AppData()
            }
        }.getOrDefault(AppData())
        ids.forEach { id -> manager.updateAppWidget(id, views(context, data, kind)) }
    }

    private fun views(context: Context, data: AppData, kind: WidgetKind): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_studia)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todaySessions = data.sessions.filter { LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it.start), zone) == today }
        val todayMinutes = todaySessions.sumOf { it.minutes }
        val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val weekSessions = data.sessions.filter {
            val date = LocalDate.ofInstant(java.time.Instant.ofEpochMilli(it.start), zone)
            !date.isBefore(weekStart) && !date.isAfter(today)
        }
        val weekMinutes = weekSessions.sumOf { it.minutes }
        val openTasks = data.customTasks.filterNot { it.completed }.sortedByDescending { it.created }
        val activeRun = data.run
        val currentSubject = data.subject(activeRun?.subjectId ?: data.focusSubjectId)
        val formatter = DateTimeFormatter.ofPattern("EEE, d MMM")
        views.setTextViewText(R.id.widget_date, today.format(formatter))
        views.setTextViewText(R.id.widget_title, when(kind) {
            WidgetKind.DAILY -> "Daily study"
            WidgetKind.WEEKLY -> "This week"
            WidgetKind.FOCUS -> "Focus time"
            WidgetKind.SUBJECTS -> "Subjects"
            WidgetKind.TODAY -> "Today"
        })
        when(kind) {
            WidgetKind.DAILY -> {
                views.setTextViewText(R.id.widget_primary, formatMinutes(todayMinutes))
                views.setTextViewText(R.id.widget_secondary, "${todaySessions.size} sessions · Goal ${formatMinutes(data.settings.goalMinutes)}")
                views.setTextViewText(R.id.widget_detail, "${formatMinutes(weekMinutes)} studied this week")
                views.setTextViewText(R.id.widget_action, "OPEN TODAY")
            }
            WidgetKind.WEEKLY -> {
                views.setTextViewText(R.id.widget_primary, formatMinutes(weekMinutes))
                views.setTextViewText(R.id.widget_secondary, "${formatMinutes(if (today.dayOfWeek.value == 0) 0 else weekMinutes / today.dayOfWeek.value)} daily average")
                views.setTextViewText(R.id.widget_detail, "Mon–Sun · ${weekSessions.size} sessions")
                views.setTextViewText(R.id.widget_action, "OPEN ANALYTICS")
            }
            WidgetKind.FOCUS -> {
                val run = activeRun
                views.setTextViewText(R.id.widget_primary, if (run == null) "Ready to focus" else formatDuration(run.elapsedMillis(System.currentTimeMillis())))
                views.setTextViewText(R.id.widget_secondary, if (run == null) "No active session" else listOfNotNull(currentSubject?.name, data.topic(run.topicId)?.second?.title).joinToString(" · "))
                views.setTextViewText(R.id.widget_detail, "Today · ${formatMinutes(todayMinutes)} studied")
                views.setTextViewText(R.id.widget_action, if (run == null) "OPEN STOPWATCH" else if (run.pausedAt == null) "VIEW SESSION" else "RESUME SESSION")
            }
            WidgetKind.SUBJECTS -> {
                val lines = data.subjects.take(3).joinToString("   ·   ") { subject ->
                    val mins = data.sessions.filter { it.subjectId == subject.id }.sumOf { it.minutes }
                    "${subject.name}: ${formatMinutes(mins)}"
                }
                views.setTextViewText(R.id.widget_primary, "${data.subjects.size} subjects")
                views.setTextViewText(R.id.widget_secondary, lines.ifBlank { "Add your first subject in Studia" })
                views.setTextViewText(R.id.widget_detail, "Tap to explore subject analytics")
                views.setTextViewText(R.id.widget_action, "OPEN SUBJECTS")
            }
            WidgetKind.TODAY -> {
                views.setTextViewText(R.id.widget_primary, "${formatMinutes(todayMinutes)} studied")
                views.setTextViewText(R.id.widget_secondary, if (openTasks.isEmpty()) "No open tasks · Add one in Studia" else openTasks.take(3).joinToString("\n") { "○  ${it.title}" })
                views.setTextViewText(R.id.widget_detail, "${openTasks.size} tasks remaining · Goal ${formatMinutes(data.settings.goalMinutes)}")
                views.setTextViewText(R.id.widget_action, "OPEN TASKS")
            }
        }
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, kind.ordinal + 100, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_root, pi)
        views.setOnClickPendingIntent(R.id.widget_action, pi)
        if (kind == WidgetKind.TODAY) {
            openTasks.take(3).forEachIndexed { index, task ->
                val rowId = listOf(R.id.widget_task_1, R.id.widget_task_2, R.id.widget_task_3)[index]
                val intent = Intent(context, WidgetTaskActionReceiver::class.java)
                    .putExtra("task_id", task.id).putExtra("task_action", "complete")
                val action = PendingIntent.getBroadcast(context, 500 + index, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(rowId, action)
            }
        }
        return views
    }

    private fun formatMinutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    private fun formatDuration(millis: Long): String {
        val seconds = millis / 1000L
        return String.format("%02d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
    }
}
