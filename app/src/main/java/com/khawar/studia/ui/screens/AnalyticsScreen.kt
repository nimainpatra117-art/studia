package com.khawar.studia.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khawar.studia.AppViewModel
import com.khawar.studia.Tab
import com.khawar.studia.data.AppData
import com.khawar.studia.data.Calc
import com.khawar.studia.data.Session
import com.khawar.studia.data.StudyInterval
import com.khawar.studia.ui.components.Lbl
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.PixelText
import com.khawar.studia.ui.components.press
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.theme.SubjectAppearance
import com.khawar.studia.ui.theme.S
import java.time.Instant
import kotlin.math.atan2
import kotlin.math.PI
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

private enum class AnalyticsPage(val label: String) {
    OVERVIEW("Overview"), SUBJECTS("Subjects"), CHAPTERS("Chapters"), TIME("Time"), INSIGHTS("Insights"), HISTORY("History")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(vm: AppViewModel, data: AppData) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var daySheetDate by remember { mutableStateOf<LocalDate?>(null) }
    var fullDayDateText by rememberSaveable { mutableStateOf<String?>(null) }
    val fullDayDate = fullDayDateText?.let(LocalDate::parse)
    val pages = AnalyticsPage.entries

    BackHandler(enabled = fullDayDate != null && vm.tab == Tab.STATS) { fullDayDateText = null }

    if (fullDayDate != null) {
        DayDetailsScreen(
            data = data,
            date = fullDayDate!!,
            zone = vm.zone,
            onBack = { fullDayDateText = null },
            onDateChange = { fullDayDateText = it.toString() },
        )
    } else {
        Column(Modifier.fillMaxSize().padding(top = 4.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                pages.forEachIndexed { index, item ->
                    Tile(on = page == index, padding = 11.dp, onClick = { page = index }) {
                        T(item.label, 12.5.sp, FontWeight.Bold)
                    }
                }
            }
            when (pages[page]) {
                AnalyticsPage.OVERVIEW -> StatsScreen(vm, data, onDaySelected = { daySheetDate = it }, onOpenFullDay = { fullDayDateText = it.toString() })
                AnalyticsPage.SUBJECTS -> SubjectsAnalytics(vm, data)
                AnalyticsPage.CHAPTERS -> ChaptersAnalytics(vm, data)
                AnalyticsPage.TIME -> TimeAnalytics(vm, data)
                AnalyticsPage.INSIGHTS -> InsightsAnalytics(vm, data)
                AnalyticsPage.HISTORY -> HistoryScreen(vm, data)
            }
        }
    }

    daySheetDate?.let { date ->
        ModalBottomSheet(
            onDismissRequest = { daySheetDate = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = S.c.card,
        ) {
            DaySummarySheetContent(
                data = data,
                date = date,
                zone = vm.zone,
                onClose = { daySheetDate = null },
                onFullDetails = { fullDayDateText = date.toString(); daySheetDate = null },
            )
        }
    }
}

@Composable
private fun RangePicker(vm: AppViewModel, info: Calc.RangeInfo) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Calc.Range.entries.forEach { range ->
            Tile(on = vm.range == range, padding = 10.dp, onClick = { vm.chooseRange(range) }) {
                T(range.name.lowercase().replaceFirstChar { it.uppercase() }, 12.sp, FontWeight.Bold)
            }
        }
        Tile(padding = 10.dp, onClick = { vm.moveRange(-1) }) { T("‹", 15.sp, FontWeight.Bold) }
        Tile(padding = 10.dp, onClick = { vm.moveRange(1) }) { T("›", 15.sp, FontWeight.Bold) }
    }
    Muted(info.title, size = 11.sp)
}

private fun range(vm: AppViewModel, data: AppData): Calc.RangeInfo {
    val today = LocalDate.now(vm.zone)
    return Calc.rangeInfo(vm.range, vm.anchor, Calc.byDay(data.sessions, vm.zone), today)
}

private fun totalFor(data: AppData, from: LocalDate, to: LocalDate, zone: ZoneId): Int =
    data.sessions.sumOf { Calc.minutesIn(it, from, to, zone) }

@Composable
private fun SubjectsAnalytics(vm: AppViewModel, data: AppData) {
    val info = range(vm, data)
    val c = S.c
    val values = data.subjects.map { subject ->
        subject to data.sessions.filter { it.subjectId == subject.id }.sumOf { Calc.minutesIn(it, info.from, info.to, vm.zone) }
    }.filter { it.second > 0 }.sortedByDescending { it.second }
    val total = values.sumOf { it.second }
    val chartValues = if (values.size > 5) values.take(4) + listOf(null to values.drop(4).sumOf { it.second }) else values
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RangePicker(vm, info)
        Panel(gap = 10.dp) {
            Lbl("Subject allocation")
            if (values.isEmpty()) Muted("No study time recorded in this period.")
            else {
                var selectedSlice by remember(info.from, info.to) { mutableIntStateOf(-1) }
                val chartColors = chartValues.mapIndexed { index, item ->
                    SubjectAppearance.color(item.first?.color, item.first?.id?.hashCode() ?: index)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Canvas(
                        Modifier.size(142.dp).pointerInput(chartValues, info.from, info.to) {
                            detectTapGestures { tap ->
                                val dx = tap.x - size.width / 2f
                                val dy = tap.y - size.height / 2f
                                val radius = minOf(size.width, size.height) / 2f
                                if (dx * dx + dy * dy <= radius * radius) {
                                    val angle = (atan2(dy, dx) * 180.0 / PI + 90.0 + 360.0) % 360.0
                                    var cursor = 0.0
                                    selectedSlice = chartValues.indexOfFirst { item ->
                                        val sweep = item.second.toDouble() / total * 360.0
                                        val hit = angle >= cursor && angle < cursor + sweep
                                        cursor += sweep
                                        hit
                                    }
                                }
                            }
                        }
                    ) {
                        var start = -90f
                        chartValues.forEachIndexed { i, item ->
                            val sweep = item.second.toFloat() / total * 360f
                            drawArc(chartColors[i % chartColors.size], start, sweep, true)
                            // Thin card-coloured strokes separate adjacent slices without
                            // changing the muted palette or reducing chart readability.
                            drawArc(
                                c.card,
                                start,
                                sweep,
                                true,
                                style = Stroke(width = if (i == selectedSlice) 3.dp.toPx() else 1.5.dp.toPx()),
                            )
                            start += sweep
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chartValues.forEachIndexed { i, item ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .then(if (i == selectedSlice) Modifier.background(c.tile) else Modifier)
                                    .press(haptic = false) { selectedSlice = if (selectedSlice == i) -1 else i }
                                    .padding(vertical = 3.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).background(chartColors[i % chartColors.size], CircleShape))
                                Column(Modifier.weight(1f).padding(start = 7.dp)) {
                                    val subject = item.first
                                    T(subject?.let { "${it.symbol ?: "●"}  ${it.name}" } ?: "Other subjects", 12.sp, FontWeight.Bold, maxLines = 1)
                                    Muted("${Calc.fmt(item.second)} · ${(item.second * 100f / total).roundToInt()}%", size = 10.5.sp)
                                }
                            }
                        }
                    }
                }
                if (selectedSlice in chartValues.indices) {
                    val selected = chartValues[selectedSlice]
                    val subject = selected.first
                    val subjectSessions = if (subject == null) emptyList() else data.sessions.filter {
                        it.subjectId == subject.id && Calc.minutesIn(it, info.from, info.to, vm.zone) > 0
                    }
                    val avgSession = if (subjectSessions.isNotEmpty()) selected.second / subjectSessions.size else 0
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.tile).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        T(if (subject == null) "Other subjects" else "${subject.symbol ?: "●"}  ${subject.name}", 14.sp, FontWeight.ExtraBold)
                        T(Calc.fmt(selected.second), 20.sp, FontWeight.ExtraBold)
                        Muted("${(selected.second * 100f / total).roundToInt()}% of study time in ${info.title}.", size = 10.5.sp)
                        if (subject != null) {
                            Muted("${subjectSessions.size} sessions · ${Calc.fmt(avgSession)} average session", size = 10.5.sp)
                            Tile(
                                onClick = { vm.selectTab(com.khawar.studia.Tab.SUBJECTS); vm.openSubject(subject.id) },
                                padding = 9.dp,
                            ) { T("View subject details →", 11.sp, FontWeight.Bold) }
                        }
                    }
                } else {
                    Muted("Tap a slice or subject to inspect its study time.", size = 10.5.sp)
                }
            }
        }
        Panel(gap = 12.dp) {
            Lbl("Subject ranking")
            if (values.isEmpty()) Muted("Your subject comparisons will appear after you log study sessions.")
            values.forEachIndexed { index, (subject, minutes) ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("${index + 1}. ${subject.name}", 13.sp, FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                        Muted(Calc.fmt(minutes), size = 12.sp)
                    }
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(c.tile2)) {
                        Box(Modifier.fillMaxWidth(minutes.toFloat() / (values.first().second.coerceAtLeast(1))).height(7.dp).clip(CircleShape).background(if (index == 0) c.accent else c.ink))
                    }
                }
            }
        }
        Panel {
            Lbl("Total study time")
            PixelText(Calc.hrs(total), 42.dp)
            Muted("Hours across ${values.size} active ${if (values.size == 1) "subject" else "subjects"} in ${info.title}.")
        }
    }
}

@Composable
private fun ChaptersAnalytics(vm: AppViewModel, data: AppData) {
    val info = range(vm, data)
    val minutesByTopic = remember(data.sessions, info.from, info.to, vm.zone) {
        data.sessions.groupBy { it.topicId }.mapValues { (_, sessions) ->
            sessions.sumOf { Calc.minutesIn(it, info.from, info.to, vm.zone) }
        }
    }
    val rows = data.subjects.flatMap { subject ->
        subject.topics.map { topic ->
            Triple(subject.name, topic, minutesByTopic[topic.id] ?: 0)
        }
    }.sortedByDescending { it.third }
    val active = rows.filter { it.third > 0 }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RangePicker(vm, info)
        Panel {
            Lbl("Chapter time ranking")
            if (active.isEmpty()) Muted("No chapter-level study time recorded in this period.")
            active.forEachIndexed { index, row ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T("${index + 1}. ${row.second.title}", 13.sp, FontWeight.Bold, maxLines = 1)
                        Muted("${row.first} · ${row.second.status.name.lowercase()}", size = 10.5.sp)
                    }
                    T(Calc.fmt(row.third), 12.5.sp, FontWeight.ExtraBold)
                }
            }
        }
        Panel {
            Lbl("Topic completion")
            val all = rows.size
            val done = rows.count { it.second.status.name == "DONE" }
            val doing = rows.count { it.second.status.name == "DOING" }
            val todo = all - done - doing
            if (all == 0) Muted("Add chapters to your subjects to see completion analysis.")
            else {
                T("$done / $all completed", 22.sp, FontWeight.ExtraBold)
                Muted("$doing in progress · $todo not started")
                Row(Modifier.fillMaxWidth().height(9.dp).clip(CircleShape).background(S.c.tile2)) {
                    Box(Modifier.weight(done.coerceAtLeast(0).toFloat().coerceAtLeast(.001f)).fillMaxSize().background(S.c.accent))
                    if (doing > 0) Box(Modifier.weight(doing.toFloat()).fillMaxSize().background(S.c.ink2))
                    if (todo > 0) Box(Modifier.weight(todo.toFloat()).fillMaxSize().background(S.c.tile2))
                }
            }
        }
    }
}

private fun hourAndWeekday(data: AppData, from: LocalDate, to: LocalDate, zone: ZoneId): Pair<IntArray, IntArray> {
    val hourMillis = LongArray(24)
    val weekdayMillis = LongArray(7)
    data.sessions.forEach { session ->
        val segments = session.intervals.ifEmpty { listOf(StudyInterval(session.start, session.start + session.minutes * 60_000L)) }
        segments.forEach { segment ->
            var cursor = segment.start
            while (cursor < segment.end) {
                val z = Instant.ofEpochMilli(cursor).atZone(zone)
                val day = z.toLocalDate()
                val nextHour = z.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli()
                val end = minOf(segment.end, nextHour)
                if (!day.isBefore(from) && day.isBefore(to)) {
                    val elapsed = end - cursor
                    hourMillis[z.hour] += elapsed
                    weekdayMillis[z.dayOfWeek.value - 1] += elapsed
                }
                cursor = end
            }
        }
    }
    // Convert only after aggregation. Distribute the final rounded-minute remainder
    // so the sum of buckets equals the rounded total instead of losing fractional minutes.
    fun minuteBuckets(values: LongArray): IntArray {
        val minutes = values.map { (it / 60_000L).toInt() }.toIntArray()
        val target = (values.sum() / 60_000.0).roundToInt()
        val remainder = (target - minutes.sum()).coerceAtLeast(0)
        values.indices.sortedByDescending { values[it] % 60_000L }
            .take(remainder)
            .forEach { minutes[it] += 1 }
        return minutes
    }
    return minuteBuckets(hourMillis) to minuteBuckets(weekdayMillis)
}

@Composable
private fun TimeAnalytics(vm: AppViewModel, data: AppData) {
    val info = range(vm, data)
    val (hours, weekdays) = remember(data.sessions, info.from, info.to, vm.zone) { hourAndWeekday(data, info.from, info.to, vm.zone) }
    val c = S.c
    val peakHour = hours.indices.maxByOrNull { hours[it] } ?: 0
    val peakDay = weekdays.indices.maxByOrNull { weekdays[it] } ?: 0
    val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RangePicker(vm, info)
        Panel {
            Lbl("Study by hour")
            if (hours.sum() == 0) Muted("Hourly activity appears once you record sessions.")
            Row(Modifier.fillMaxWidth().height(126.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                hours.forEachIndexed { hour, minutes ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        Box(Modifier.fillMaxWidth().weight(1f, fill = true), contentAlignment = Alignment.BottomCenter) {
                            val fraction = minutes.toFloat() / (hours.maxOrNull()?.coerceAtLeast(1) ?: 1)
                            Box(Modifier.fillMaxWidth().height((fraction * 100f).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)).background(if (hour == peakHour && minutes > 0) c.accent else c.ink))
                        }
                        if (hour % 3 == 0) T(hour.toString(), 9.sp, FontWeight.Bold, c.ink2)
                    }
                }
            }
            Muted(if (hours.sum() > 0) "Peak hour: ${peakHour.toString().padStart(2, '0')}:00 · ${Calc.fmt(hours[peakHour])}" else " ")
        }
        Panel {
            Lbl("Study by weekday")
            weekdays.forEachIndexed { index, minutes ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(labels[index], 11.5.sp, FontWeight.Bold, modifier = Modifier.width(34.dp))
                    Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(c.tile2)) {
                        if (minutes > 0) Box(Modifier.fillMaxWidth(minutes.toFloat() / (weekdays.maxOrNull()?.coerceAtLeast(1) ?: 1)).height(8.dp).clip(CircleShape).background(if (index == peakDay) c.accent else c.ink))
                    }
                    Muted(Calc.fmt(minutes), Modifier.width(52.dp), size = 10.5.sp, align = TextAlign.End)
                }
            }
            Muted(if (weekdays.sum() > 0) "Most active: ${labels[peakDay]}" else "No activity in this period.")
        }
        val durations = data.sessions.filter { Calc.minutesIn(it, info.from, info.to, vm.zone) > 0 }
        Panel {
            Lbl("Session duration")
            if (durations.isEmpty()) Muted("No sessions in this period.")
            else {
                val avg = durations.map { it.minutes }.average().roundToInt()
                T(Calc.fmt(avg), 28.sp, FontWeight.ExtraBold)
                Muted("Average logged session · ${durations.size} sessions")
            }
        }
    }
}

@Composable
private fun InsightsAnalytics(vm: AppViewModel, data: AppData) {
    val info = range(vm, data)
    val byDay = Calc.byDay(data.sessions, vm.zone).filterKeys { !it.isBefore(info.from) && it.isBefore(info.to) }
    val total = byDay.values.sum()
    val activeDays = byDay.count { it.value > 0 }
    val values = data.subjects.map { subject ->
        subject to data.sessions.filter { it.subjectId == subject.id }.sumOf { Calc.minutesIn(it, info.from, info.to, vm.zone) }
    }.filter { it.second > 0 }.sortedByDescending { it.second }
    val longest = data.sessions.filter { Calc.minutesIn(it, info.from, info.to, vm.zone) > 0 }.maxOfOrNull { it.minutes } ?: 0
    val insights = buildList {
        if (total == 0) add("No study data in this period" to "Start logging sessions and Studia will identify your patterns.")
        else {
            add("You studied ${Calc.fmt(total)}" to "Across $activeDays active days in ${info.title}.")
            add("Your daily average was ${Calc.fmt(total / maxOf(1, info.elapsedDays))}" to "Calculated across elapsed calendar days, including days without a session.")
            values.firstOrNull()?.let { add("${it.first.name} received the most time" to "${Calc.fmt(it.second)} of recorded study time in this period.") }
            if (values.size > 1 && total > 0) {
                val share = values.first().second * 100 / total
                if (share >= 65) add("Study time is concentrated" to "$share% went to ${values.first().first.name}; check whether that matches your priorities.")
                else add("Study time is distributed" to "Your most-studied subject accounts for $share% of the recorded total.")
            }
            if (activeDays < info.elapsedDays / 2) add("Study was irregular" to "You logged activity on $activeDays of ${info.elapsedDays} elapsed days.")
            else add("You maintained a study rhythm" to "You recorded study on $activeDays days in this period.")
            if (longest >= 120) add("A long session stands out" to "Your longest saved session was ${Calc.fmt(longest)}. Longer is not automatically more effective.")
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RangePicker(vm, info)
        Panel {
            Lbl("Generated insights")
            Muted("Observations are calculated from recorded time and topic status. They do not measure comprehension.")
        }
        insights.forEachIndexed { index, item ->
            Panel(gap = 6.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("${(index + 1).toString().padStart(2, '0')}", 11.sp, FontWeight.ExtraBold, S.c.accent)
                    T(item.first, 14.sp, FontWeight.ExtraBold, modifier = Modifier.padding(start = 8.dp))
                }
                Muted(item.second, size = 12.sp)
            }
        }
    }
}
