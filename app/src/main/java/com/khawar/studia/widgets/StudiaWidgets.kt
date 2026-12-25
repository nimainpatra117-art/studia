package com.khawar.studia.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.os.SystemClock
import android.graphics.Color
import com.khawar.studia.data.ThemeMode
import android.widget.RemoteViews
import com.khawar.studia.MainActivity
import com.khawar.studia.SessionNotifier
import com.khawar.studia.R
import com.khawar.studia.data.AppData
import com.khawar.studia.data.DataFile
import com.khawar.studia.data.Calc
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class WidgetKind { DAILY, WEEKLY, FOCUS, SUBJECTS, TODAY }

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

object WidgetRenderer {
    fun refreshAll(context: Context) {
        val data = runCatching {
            val file = File(context.filesDir, "studia.json")
            if (!file.exists()) AppData() else when (val result = DataFile.read(file.readText())) {
                is DataFile.Result.Ok -> result.data
                is DataFile.Result.Bad -> AppData()
            }
        }.getOrDefault(AppData())
        refreshAll(context, data)
    }

    /** Render from the live Store snapshot so widget updates never race the disk-save debounce. */
    fun refreshAll(context: Context, data: AppData) {
        val manager = AppWidgetManager.getInstance(context)
        listOf(
            DailyWidgetProvider::class.java to WidgetKind.DAILY,
            WeeklyWidgetProvider::class.java to WidgetKind.WEEKLY,
            FocusWidgetProvider::class.java to WidgetKind.FOCUS,
            SubjectsWidgetProvider::class.java to WidgetKind.SUBJECTS,
            TodayWidgetProvider::class.java to WidgetKind.TODAY,
        ).forEach { (klass, kind) ->
            val ids = manager.getAppWidgetIds(ComponentName(context, klass))
            if (ids.isNotEmpty()) update(context, manager, ids, kind, data)
        }
        LiveSessionWidgetRenderer.refresh(context, data)
    }

    fun update(context: Context, manager: AppWidgetManager, ids: IntArray, kind: WidgetKind) {
        val data = runCatching {
            val file = File(context.filesDir, "studia.json")
            if (!file.exists()) AppData() else when (val result = DataFile.read(file.readText())) {
                is DataFile.Result.Ok -> result.data
                is DataFile.Result.Bad -> AppData()
            }
        }.getOrDefault(AppData())
        update(context, manager, ids, kind, data)
    }

    private fun update(context: Context, manager: AppWidgetManager, ids: IntArray, kind: WidgetKind, data: AppData) {
        ids.forEach { id -> manager.updateAppWidget(id, views(context, data, kind)) }
    }

    private fun views(context: Context, data: AppData, kind: WidgetKind): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_studia)
        val dark = when (data.settings.theme) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        views.setInt(R.id.widget_root, "setBackgroundResource", if (dark) R.drawable.widget_background_dark else R.drawable.widget_background_light)
        val text = if (dark) Color.rgb(240, 236, 231) else Color.rgb(54, 50, 47)
        val muted = if (dark) Color.rgb(150, 143, 137) else Color.rgb(97, 91, 86)
        val accent = if (dark) Color.rgb(240, 106, 62) else Color.rgb(228, 83, 42)
        listOf(R.id.widget_title, R.id.widget_primary).forEach { views.setTextColor(it, text) }
        listOf(R.id.widget_date, R.id.widget_secondary, R.id.widget_detail).forEach { views.setTextColor(it, muted) }
        views.setTextColor(R.id.widget_action, accent)
        views.setInt(R.id.widget_action, "setBackgroundResource", if (dark) R.drawable.widget_action_dark else R.drawable.widget_action_light)
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val byDay = Calc.byDay(data.sessions, zone)
        val todayMinutes = byDay[today] ?: 0
        val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())
        val weekMinutes = byDay.entries.filter { !it.key.isBefore(weekStart) && !it.key.isAfter(today) }.sumOf { it.value }
        val todaySessions = data.sessions.filter { Calc.day(it.start, zone) == today }
        val weekSessions = data.sessions.filter { !Calc.day(it.start, zone).isBefore(weekStart) && !Calc.day(it.start, zone).isAfter(today) }
        val openTasks = data.customTasks.filterNot { it.completed }.sortedByDescending { it.created }
        val openTopics = data.subjects.flatMap { subject ->
            subject.topics.filter { it.status != com.khawar.studia.data.Status.DONE }
                .map { "${subject.name} · ${it.title}" }
        }
        val todayItems = (openTasks.map { it.title } + openTopics).take(3)
        val storedRun = data.run
        // A completed countdown may remain persisted until Studia is opened again.
        // Do not keep presenting it as active after an alarm/periodic widget refresh.
        val run = storedRun?.takeIf {
            it.stopwatch || it.pausedAt != null || it.remainingMillis(System.currentTimeMillis()) > 0L
        }
        val currentSubject = data.subject(run?.subjectId ?: data.focusSubjectId)

        views.setTextViewText(R.id.widget_date, today.format(DateTimeFormatter.ofPattern("EEE, d MMM")))
        views.setTextViewText(R.id.widget_title, when (kind) {
            WidgetKind.DAILY -> "Daily study"
            WidgetKind.WEEKLY -> "This week"
            WidgetKind.FOCUS -> "Focus time"
            WidgetKind.SUBJECTS -> "Subjects"
            WidgetKind.TODAY -> "Today"
        })
        when (kind) {
            WidgetKind.DAILY -> {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setTextViewText(R.id.widget_primary, formatMinutes(todayMinutes))
                views.setTextViewText(R.id.widget_secondary, "${todaySessions.size} sessions · Goal ${formatMinutes(data.settings.goalMinutes)}")
                views.setTextViewText(R.id.widget_detail, "${formatMinutes(weekMinutes)} studied this week")
                views.setProgressBar(R.id.widget_progress, 100, (todayMinutes * 100 / data.settings.goalMinutes.coerceAtLeast(1)).coerceIn(0, 100), false)
                views.setTextViewText(R.id.widget_action, "OPEN TODAY")
            }
            WidgetKind.WEEKLY -> {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setTextViewText(R.id.widget_primary, formatMinutes(weekMinutes))
                val days = today.dayOfWeek.value.coerceAtLeast(1)
                views.setTextViewText(R.id.widget_secondary, "${formatMinutes(weekMinutes / days)} daily average")
                views.setTextViewText(R.id.widget_detail, "Mon–Sun · ${weekSessions.size} sessions")
                views.setProgressBar(R.id.widget_progress, 100, (weekMinutes * 100 / (data.settings.goalMinutes.coerceAtLeast(1) * 7)).coerceIn(0, 100), false)
                views.setTextViewText(R.id.widget_action, "OPEN ANALYTICS")
            }
            WidgetKind.FOCUS -> {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                if (run == null) {
                    views.setChronometer(R.id.widget_primary, SystemClock.elapsedRealtime(), "%s", false)
                    views.setTextViewText(R.id.widget_primary, "Ready to focus")
                } else if (run.stopwatch) {
                    val elapsed = run.elapsedMillis(System.currentTimeMillis())
                    views.setChronometer(R.id.widget_primary, SystemClock.elapsedRealtime() - elapsed, "%s", run.pausedAt == null)
                    views.setChronometerCountDown(R.id.widget_primary, false)
                } else {
                    val remaining = run.remainingMillis(System.currentTimeMillis())
                    views.setChronometer(R.id.widget_primary, SystemClock.elapsedRealtime() + remaining, "%s", run.pausedAt == null)
                    views.setChronometerCountDown(R.id.widget_primary, true)
                }
                views.setTextViewText(R.id.widget_secondary, if (run == null) "No active session" else listOfNotNull(currentSubject?.name, data.topic(run.topicId)?.second?.title).joinToString(" · "))
                views.setTextViewText(R.id.widget_detail, "Today · ${formatMinutes(todayMinutes)} studied")
                views.setProgressBar(R.id.widget_progress, 100, (todayMinutes * 100 / data.settings.goalMinutes.coerceAtLeast(1)).coerceIn(0, 100), false)
                views.setTextViewText(R.id.widget_action, if (run == null) "OPEN STUDIA" else "VIEW SESSION")
            }
            WidgetKind.SUBJECTS -> {
                views.setViewVisibility(R.id.widget_progress, View.GONE)
                val lines = data.subjects.take(3).joinToString("   ·   ") { subject ->
                    val mins = data.sessions.filter { it.subjectId == subject.id }.sumOf { it.minutes }
                    "${subject.name}: ${formatMinutes(mins)}"
                }
                views.setTextViewText(R.id.widget_primary, "${data.subjects.size} subjects")
                views.setTextViewText(R.id.widget_secondary, lines.ifBlank { "Add your first subject in Studia" })
                views.setTextViewText(R.id.widget_detail, "Tap to explore subject analytics")
                views.setProgressBar(R.id.widget_progress, 100, 0, false)
                views.setTextViewText(R.id.widget_action, "OPEN SUBJECTS")
            }
            WidgetKind.TODAY -> {
                views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
                views.setTextViewText(R.id.widget_primary, "${formatMinutes(todayMinutes)} studied")
                views.setTextViewText(R.id.widget_secondary, if (todayItems.isEmpty()) "No open tasks or chapters" else "${openTasks.size} custom tasks · ${openTopics.size} open chapters")
                views.setTextViewText(R.id.widget_detail, "Goal ${formatMinutes(data.settings.goalMinutes)} · Tap below to open Studia")
                views.setProgressBar(R.id.widget_progress, 100, (todayMinutes * 100 / data.settings.goalMinutes.coerceAtLeast(1)).coerceIn(0, 100), false)
                views.setTextViewText(R.id.widget_action, "OPEN TASKS")
            }
        }
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, kind.ordinal + 100, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        views.setOnClickPendingIntent(R.id.widget_root, pi)
        views.setOnClickPendingIntent(R.id.widget_action, pi)

        val taskRows = listOf(R.id.widget_task_1, R.id.widget_task_2, R.id.widget_task_3)
        taskRows.forEachIndexed { index, rowId ->
            val item = todayItems.getOrNull(index)
            views.setViewVisibility(rowId, if (kind == WidgetKind.TODAY && item != null) View.VISIBLE else View.GONE)
            if (item != null && kind == WidgetKind.TODAY) {
                views.setTextViewText(rowId, "○  ${item}")
                views.setOnClickPendingIntent(rowId, pi)
            }
        }
        return views
    }

    private fun formatMinutes(minutes: Int): String {
        val hours = minutes / 60
        val remainder = minutes % 60
        return if (hours > 0) "${hours}h ${remainder}m" else "${remainder}m"
    }

    private fun formatDuration(millis: Long): String {
        val seconds = millis / 1000L
        return String.format("%02d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
    }
}


class LiveSessionWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        LiveSessionWidgetRenderer.refresh(context)
    }
    override fun onEnabled(context: Context) {
        LiveSessionWidgetRenderer.refresh(context)
    }
}

object LiveSessionWidgetRenderer {
    fun refresh(context: Context) {
        val file = File(context.filesDir, "studia.json")
        val data = if (file.exists()) runCatching {
            (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data
        }.getOrNull() else null
        refresh(context, data ?: AppData())
    }

    fun refresh(context: Context, data: AppData) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, LiveSessionWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val views = RemoteViews(context.packageName, R.layout.widget_live_session)
        val run = data.run
        val subject = run?.let { data.subject(it.subjectId)?.name } ?: "Ready to focus"
        val topic = run?.let { data.topic(it.topicId)?.second?.title }
        views.setTextViewText(R.id.live_subject, subject)
        views.setTextViewText(R.id.live_topic, topic ?: if (run == null) "Start a study session" else "Any topic")
        if (run == null) {
            views.setTextViewText(R.id.live_clock, "—:—")
            views.setTextViewText(R.id.live_toggle, "START")
            views.setViewVisibility(R.id.live_end, View.GONE)
            val start = PendingIntent.getBroadcast(context, 701,
                Intent(context, com.khawar.studia.SessionActionReceiver::class.java)
                    .setAction(SessionNotifier.ACTION_START),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.live_toggle, start)
        } else {
            val now = System.currentTimeMillis()
            val elapsed = run.elapsedMillis(now)
            val total = (run.minutes + run.extra) * 60_000L
            val overtime = !run.stopwatch && elapsed >= total
            val base = when {
                run.pausedAt != null -> SystemClock.elapsedRealtime()
                run.stopwatch || overtime -> SystemClock.elapsedRealtime() - elapsed + if (overtime) total else 0L
                else -> SystemClock.elapsedRealtime() + run.remainingMillis(now)
            }
            views.setChronometer(R.id.live_clock, base, if (overtime) "+%s" else "%s", run.pausedAt == null)
            views.setChronometerCountDown(R.id.live_clock, !run.stopwatch && !overtime)
            views.setTextViewText(R.id.live_toggle, if (run.pausedAt == null) "PAUSE" else "RESUME")
            views.setViewVisibility(R.id.live_end, View.VISIBLE)
            val action = if (run.pausedAt == null) SessionNotifier.ACTION_PAUSE else SessionNotifier.ACTION_RESUME
            val toggle = PendingIntent.getBroadcast(context, 702,
                Intent(context, com.khawar.studia.SessionActionReceiver::class.java).setAction(action).putExtra("runStart", run.start),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val end = PendingIntent.getBroadcast(context, 703,
                Intent(context, com.khawar.studia.SessionActionReceiver::class.java).setAction(SessionNotifier.ACTION_END).putExtra("runStart", run.start),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.live_toggle, toggle)
            views.setOnClickPendingIntent(R.id.live_end, end)
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
