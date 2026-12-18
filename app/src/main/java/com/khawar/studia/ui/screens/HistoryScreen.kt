package com.khawar.studia.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khawar.studia.AppViewModel
import com.khawar.studia.data.AppData
import com.khawar.studia.data.Calc
import com.khawar.studia.data.Session
import com.khawar.studia.ui.components.Lbl
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.theme.S
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter

private enum class PeriodLevel { DAY, WEEK, MONTH, YEAR }
private data class HistoryPeriod(
    val level: PeriodLevel,
    val from: LocalDate,
    val to: LocalDate,
    val title: String,
    val total: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(vm: AppViewModel, data: AppData) {
    val today = LocalDate.now(vm.zone)
    var expandedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Session?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    var calendarDate by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<Session?>(null) }

    val sessions = data.sessions.sortedByDescending { it.start }
    val recentFrom = today.minusDays(6)
    val dailyFrom = today.minusDays(29)
    val weeklyFrom = today.minusDays(119)
    val monthlyFrom = today.minusDays(729)

    val recent = sessions.filter { Calc.overlaps(it, recentFrom, today.plusDays(1), vm.zone) }
        .groupBy { maxOf(Calc.day(it.start, vm.zone), recentFrom) }
        .toSortedMap(compareByDescending { it })
    // Allocate sessions to each calendar period by their recorded active intervals,
    // not by the session's start date. This keeps midnight/week/month/year totals accurate.
    val daily = buildMap<LocalDate, List<Session>> {
        var day = dailyFrom
        while (day.isBefore(recentFrom)) {
            val end = day.plusDays(1)
            val matching = sessions.filter { Calc.overlaps(it, day, end, vm.zone) }
            if (matching.isNotEmpty()) put(day, matching)
            day = end
        }
    }.toSortedMap(compareByDescending { it })
    val weekly = buildMap<LocalDate, List<Session>> {
        var week = weeklyFrom.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        while (week.isBefore(dailyFrom)) {
            val end = week.plusWeeks(1)
            val clippedFrom = maxOf(week, weeklyFrom)
            val clippedTo = minOf(end, dailyFrom)
            val matching = sessions.filter { Calc.overlaps(it, clippedFrom, clippedTo, vm.zone) }
            if (matching.isNotEmpty()) put(week, matching)
            week = end
        }
    }.toSortedMap(compareByDescending { it })
    val monthly = buildMap<LocalDate, List<Session>> {
        var month = monthlyFrom.withDayOfMonth(1)
        while (month.isBefore(weeklyFrom)) {
            val end = month.plusMonths(1)
            val clippedFrom = maxOf(month, monthlyFrom)
            val clippedTo = minOf(end, weeklyFrom)
            val matching = sessions.filter { Calc.overlaps(it, clippedFrom, clippedTo, vm.zone) }
            if (matching.isNotEmpty()) put(month, matching)
            month = end
        }
    }.toSortedMap(compareByDescending { it })
    val yearly = buildMap<LocalDate, List<Session>> {
        var year = sessions.minOfOrNull { Calc.day(it.start, vm.zone) }?.withDayOfYear(1)
            ?: monthlyFrom.withDayOfYear(1)
        while (year.isBefore(monthlyFrom)) {
            val end = minOf(year.plusYears(1), monthlyFrom)
            val matching = sessions.filter { Calc.overlaps(it, year, end, vm.zone) }
            if (matching.isNotEmpty()) put(year, matching)
            year = year.plusYears(1)
        }
    }.toSortedMap(compareByDescending { it })

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T("History", 22.sp, FontWeight.ExtraBold)
                Muted("Recent sessions first; older activity is progressively condensed.", size = 11.sp)
            }
            Tile(onClick = { editing = null; showEditor = true }) {
                T("+", 22.sp, FontWeight.Bold, S.c.accent)
            }
            Tile(onClick = { showCalendar = true }) {
                T("▦", 19.sp, FontWeight.Bold, S.c.accent)
            }
        }

        val picked = calendarDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (picked != null) {
            val pickedItems = sessions.filter { Calc.overlaps(it, picked, picked.plusDays(1), vm.zone) }
            Panel(gap = 6.dp) {
                Lbl("Selected date")
                T(dateLabel(picked), 15.sp, FontWeight.Bold)
                Muted("${Calc.fmt(periodTotal(pickedItems, picked, picked.plusDays(1), vm.zone))} · ${pickedItems.size} sessions")
                Muted("The date total includes only time studied on this date. Entries show each session's full duration.", size = 10.5.sp)
                if (pickedItems.isNotEmpty()) SessionRows(pickedItems, data, vm,
                    onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                else Muted("No sessions recorded on this date.")
            }
        }

        if (sessions.isEmpty()) {
            Panel { Muted("Your study sessions will appear here. You can also add a past session with +.") }
        }

        if (recent.isNotEmpty()) {
            Lbl("Recent · individual sessions")
            recent.forEach { (date, items) ->
                val key = "recent:$date"
                PeriodCard(
                    title = dateLabel(date), subtitle = "${items.size} sessions · ${Calc.fmt(items.sumOf { it.minutes })}",
                    expanded = expandedKey == key, onClick = { expandedKey = if (expandedKey == key) null else key },
                ) {
                    SessionRows(items, data, vm, onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                }
            }
        }

        if (daily.isNotEmpty()) {
            Lbl("Daily summaries")
            daily.forEach { (date, items) ->
                val key = "day:$date"
                PeriodCard(
                    title = dateLabel(date), subtitle = "${Calc.fmt(periodTotal(items, date, date.plusDays(1), vm.zone))} · ${items.size} sessions",
                    expanded = expandedKey == key, onClick = { expandedKey = if (expandedKey == key) null else key },
                ) {
                    SessionRows(items, data, vm, onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                }
            }
        }

        if (weekly.isNotEmpty()) {
            Lbl("Weekly averages · all 7 days")
            weekly.forEach { (from, items) ->
                val to = from.plusWeeks(1)
                val total = periodTotal(items, maxOf(from, weeklyFrom), minOf(to, dailyFrom), vm.zone)
                PeriodCard(
                    title = "${Calc.short(from)} – ${Calc.short(to.minusDays(1))}",
                    subtitle = "${Calc.fmt(total / 7.0)} daily average · ${Calc.fmt(total)} total",
                    expanded = isOpen(expandedKey, "week:$from"),
                    onClick = { expandedKey = if (isOpen(expandedKey, "week:$from")) null else "week:$from" },
                ) {
                    DayBreakdown(maxOf(from, weeklyFrom), minOf(to, dailyFrom), items, data, vm, "week:$from", expandedKey, { expandedKey = it },
                        onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                }
            }
        }

        if (monthly.isNotEmpty()) {
            Lbl("Monthly averages · all calendar days")
            monthly.forEach { (from, items) ->
                val to = from.plusMonths(1)
                val total = periodTotal(items, maxOf(from, monthlyFrom), minOf(to, weeklyFrom), vm.zone)
                val days = from.lengthOfMonth()
                PeriodCard(
                    title = "${from.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${from.year}",
                    subtitle = "${Calc.fmt(total.toDouble() / days)} daily average · ${Calc.fmt(total)} total",
                    expanded = isOpen(expandedKey, "month:$from"),
                    onClick = { expandedKey = if (isOpen(expandedKey, "month:$from")) null else "month:$from" },
                ) {
                    WeekBreakdown(maxOf(from, monthlyFrom), minOf(to, weeklyFrom), items, data, vm, "month:$from", expandedKey, { expandedKey = it },
                        onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                }
            }
        }

        if (yearly.isNotEmpty()) {
            Lbl("Yearly averages · all calendar days")
            yearly.forEach { (from, items) ->
                val to = from.plusYears(1)
                val total = periodTotal(items, from, minOf(to, monthlyFrom), vm.zone)
                val days = if (from.isLeapYear) 366 else 365
                PeriodCard(
                    title = from.year.toString(),
                    subtitle = "${Calc.fmt(total.toDouble() / days)} daily average · ${Calc.fmt(total)} total",
                    expanded = isOpen(expandedKey, "year:$from"),
                    onClick = { expandedKey = if (isOpen(expandedKey, "year:$from")) null else "year:$from" },
                ) {
                    MonthBreakdown(from, minOf(to, monthlyFrom), items, data, vm, "year:$from", expandedKey, { expandedKey = it },
                        onEdit = { editing = it; showEditor = true }, onDelete = { deleteTarget = it })
                }
            }
        }


    }

    if (showCalendar) {
        val initial = calendarDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
        val picker = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(vm.zone).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { showCalendar = false },
            confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let { calendarDate = Instant.ofEpochMilli(it).atZone(vm.zone).toLocalDate().toString() }
                    showCalendar = false
                }) { T("Go to date") }
            },
            dismissButton = { TextButton(onClick = { showCalendar = false }) { T("Cancel") } },
        ) { DatePicker(state = picker) }
    }

    if (showEditor) {
        SessionEditorDialog(
            data = data, zone = vm.zone, initial = editing,
            onDismiss = { showEditor = false },
            onSave = { subject, topic, start, end ->
                val saved = vm.saveManualSession(editing?.id, subject, topic, start, end)
                if (saved) showEditor = false
                saved
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { T("Delete this session?", 18.sp, FontWeight.Bold) },
            text = { Muted("This removes the recorded time from your analytics. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteHistorySession(target.id); deleteTarget = null }) {
                    T("Delete", 14.sp, FontWeight.Bold, S.c.accent)
                }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { T("Cancel") } },
        )
    }
}

@Composable
private fun PeriodCard(title: String, subtitle: String, expanded: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Panel(gap = 8.dp) {
        Tile(Modifier.fillMaxWidth(), onClick = onClick) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    T(title, 14.sp, FontWeight.Bold)
                    Muted(subtitle, size = 11.sp)
                }
                T(if (expanded) "−" else "+", 18.sp, FontWeight.Bold, S.c.accent)
            }
        }
        if (expanded) content()
    }
}

@Composable
private fun SessionRows(
    items: List<Session>, data: AppData, vm: AppViewModel,
    onEdit: (Session) -> Unit, onDelete: (Session) -> Unit,
) {
    items.sortedByDescending { it.start }.forEach { session ->
        val subject = data.subject(session.subjectId)?.name ?: "Deleted subject"
        val chapter = data.topic(session.topicId)?.second?.title
        val start = Instant.ofEpochMilli(session.start).atZone(vm.zone).toLocalTime()
        val endMillis = session.intervals.lastOrNull()?.end ?: session.start + session.minutes * 60_000L
        val end = Instant.ofEpochMilli(endMillis).atZone(vm.zone).toLocalTime()
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(subject, 13.sp, FontWeight.Bold, maxLines = 1)
                Muted(listOfNotNull(chapter, "${start.format(timeFmt)}–${end.format(timeFmt)}").joinToString(" · "), size = 10.5.sp)
                Muted("Full session · ${Calc.fmt(session.minutes)}", size = 11.sp)
            }
            Tile(onClick = { onEdit(session) }, padding = 8.dp) { T("Edit", 11.sp, FontWeight.Bold) }
            Tile(onClick = { onDelete(session) }, padding = 8.dp) { T("×", 16.sp, FontWeight.Bold, S.c.ink2) }
        }
    }
}

@Composable
private fun DayBreakdown(
    from: LocalDate, to: LocalDate, items: List<Session>, data: AppData, vm: AppViewModel,
    parentKey: String, expanded: String?, setExpanded: (String) -> Unit, onEdit: (Session) -> Unit, onDelete: (Session) -> Unit,
) {
    var d = from
    while (d.isBefore(to)) {
        val dayItems = items.filter { Calc.overlaps(it, d, d.plusDays(1), vm.zone) }
        val key = "$parentKey/day:$d"
        if (dayItems.isNotEmpty()) PeriodCard(dateLabel(d), "${Calc.fmt(periodTotal(dayItems, d, d.plusDays(1), vm.zone))} · ${dayItems.size} sessions",
            isOpen(expanded, key), { setExpanded(if (isOpen(expanded, key)) parentKey else key) }) {
            Muted("Date totals split sessions across days; entries show the full session duration.", size = 10.sp)
            SessionRows(dayItems, data, vm, onEdit, onDelete)
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Muted("${dateLabel(d)} · 0m", size = 11.sp)
            }
        }
        d = d.plusDays(1)
    }
}

@Composable
private fun WeekBreakdown(
    from: LocalDate, to: LocalDate, items: List<Session>, data: AppData, vm: AppViewModel,
    parentKey: String, expanded: String?, setExpanded: (String) -> Unit, onEdit: (Session) -> Unit, onDelete: (Session) -> Unit,
) {
    var week = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    while (week.isBefore(to)) {
        val end = minOf(week.plusWeeks(1), to)
        val clippedFrom = maxOf(week, from)
        val weekItems = items.filter { Calc.overlaps(it, clippedFrom, end, vm.zone) }
        val total = periodTotal(weekItems, clippedFrom, end, vm.zone)
        val days = ChronoUnit.DAYS.between(clippedFrom, end).coerceAtLeast(1)
        val key = "$parentKey/week:$week"
        PeriodCard("${Calc.short(week)} – ${Calc.short(end.minusDays(1))}",
            "${Calc.fmt(total.toDouble() / days)} daily average · ${Calc.fmt(total)}",
            isOpen(expanded, key), { setExpanded(if (isOpen(expanded, key)) parentKey else key) }) {
            DayBreakdown(clippedFrom, end, weekItems, data, vm, key, expanded, setExpanded, onEdit, onDelete)
        }
        week = end
    }
}

@Composable
private fun MonthBreakdown(
    from: LocalDate, to: LocalDate, items: List<Session>, data: AppData, vm: AppViewModel,
    parentKey: String, expanded: String?, setExpanded: (String) -> Unit, onEdit: (Session) -> Unit, onDelete: (Session) -> Unit,
) {
    var month = from.withDayOfMonth(1)
    while (month.isBefore(to)) {
        val end = minOf(month.plusMonths(1), to)
        val clippedFrom = maxOf(month, from)
        val monthItems = items.filter { Calc.overlaps(it, clippedFrom, end, vm.zone) }
        val total = periodTotal(monthItems, clippedFrom, end, vm.zone)
        val days = ChronoUnit.DAYS.between(clippedFrom, end).coerceAtLeast(1)
        val key = "$parentKey/month:$month"
        PeriodCard("${month.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${month.year}",
            "${Calc.fmt(total.toDouble() / days)} daily average · ${Calc.fmt(total)}",
            isOpen(expanded, key), { setExpanded(if (isOpen(expanded, key)) parentKey else key) }) {
            WeekBreakdown(clippedFrom, end, monthItems, data, vm, key, expanded, setExpanded, onEdit, onDelete)
        }
        month = end
    }
}

@Composable
private fun SessionEditorDialog(
    data: AppData, zone: ZoneId, initial: Session?, onDismiss: () -> Unit,
    onSave: (String, String?, Long, Long) -> Boolean,
) {
    val now = LocalDateTime.now(zone)
    val startDt = initial?.let { Instant.ofEpochMilli(it.start).atZone(zone).toLocalDateTime() } ?: now.minusHours(1)
    val endDt = initial?.let {
        Instant.ofEpochMilli(it.intervals.lastOrNull()?.end ?: it.start + it.minutes * 60_000L).atZone(zone).toLocalDateTime()
    } ?: now
    var subjectId by remember(initial?.id) { mutableStateOf(initial?.subjectId ?: data.subjects.firstOrNull()?.id.orEmpty()) }
    var topicId by remember(initial?.id) { mutableStateOf(initial?.topicId) }
    var date by remember(initial?.id) { mutableStateOf(startDt.toLocalDate().toString()) }
    var startTime by remember(initial?.id) { mutableStateOf(startDt.toLocalTime().format(timeFmt)) }
    var endTime by remember(initial?.id) { mutableStateOf(endDt.toLocalTime().format(timeFmt)) }
    var subjectMenu by remember { mutableStateOf(false) }
    var topicMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val subject = data.subject(subjectId)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { T(if (initial == null) "Add study session" else "Edit session", 18.sp, FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    Tile(Modifier.fillMaxWidth(), onClick = { subjectMenu = true }) {
                        T(subject?.name ?: "Choose subject", 13.sp, FontWeight.Bold)
                    }
                    DropdownMenu(expanded = subjectMenu, onDismissRequest = { subjectMenu = false }) {
                        data.subjects.forEach { s ->
                            DropdownMenuItem(text = { T(s.name) }, onClick = {
                                subjectId = s.id; topicId = null; subjectMenu = false
                            })
                        }
                    }
                }
                Column {
                    Tile(Modifier.fillMaxWidth(), onClick = { topicMenu = true }) {
                        T(subject?.topics?.find { it.id == topicId }?.title ?: "No chapter (optional)", 13.sp)
                    }
                    DropdownMenu(expanded = topicMenu, onDismissRequest = { topicMenu = false }) {
                        DropdownMenuItem(text = { T("No chapter") }, onClick = { topicId = null; topicMenu = false })
                        subject?.topics?.forEach { topic ->
                            DropdownMenuItem(text = { T(topic.title) }, onClick = { topicId = topic.id; topicMenu = false })
                        }
                    }
                }
                OutlinedTextField(date, { date = it }, label = { T("Date · YYYY-MM-DD") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(startTime, { startTime = it }, modifier = Modifier.weight(1f), label = { T("Start · HH:mm") }, singleLine = true)
                    OutlinedTextField(endTime, { endTime = it }, modifier = Modifier.weight(1f), label = { T("End · HH:mm") }, singleLine = true)
                }
                Muted(if ((initial?.intervals?.size ?: 0) > 1) "Existing pause gaps are preserved; changing the end adjusts the final active segment." else "If the end time is earlier than the start, it is treated as the next day.", size = 10.5.sp)
                error?.let { T(it, 11.sp, FontWeight.SemiBold, S.c.accent) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = runCatching {
                    val day = LocalDate.parse(date)
                    val start = LocalTime.parse(startTime)
                    var end = LocalTime.parse(endTime)
                    var endDate = day
                    if (!end.isAfter(start)) endDate = day.plusDays(1)
                    val a = day.atTime(start).atZone(zone).toInstant().toEpochMilli()
                    val b = endDate.atTime(end).atZone(zone).toInstant().toEpochMilli()
                    a to b
                }.getOrNull()
                if (subjectId.isBlank() || parsed == null || parsed.second - parsed.first < 60_000L ||
                    parsed.second - parsed.first > 24 * 60 * 60_000L
                ) error = "Check the subject, date and times. Duration must be 1 minute to 24 hours."
                else if (parsed.second > System.currentTimeMillis()) error = "End time cannot be in the future."
                else if (!onSave(subjectId, topicId, parsed.first, parsed.second))
                    error = "This session overlaps another session or has invalid times. Adjust the time range."
            }) { T("Save", 14.sp, FontWeight.Bold, S.c.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { T("Cancel") } },
    )
}

private fun isOpen(current: String?, key: String): Boolean = current == key || current?.startsWith("$key/") == true

private fun periodTotal(items: List<Session>, from: LocalDate, to: LocalDate, zone: ZoneId): Int =
    Calc.minutesIn(items, from, to, zone)

private fun dateLabel(date: LocalDate): String =
    "${date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}, ${date.dayOfMonth} ${date.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${date.year}"

private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
