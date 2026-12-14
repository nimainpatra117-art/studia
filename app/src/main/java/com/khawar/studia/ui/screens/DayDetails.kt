package com.khawar.studia.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khawar.studia.data.AppData
import com.khawar.studia.data.Calc
import com.khawar.studia.data.Session
import com.khawar.studia.data.StudyInterval
import com.khawar.studia.ui.components.Btn
import com.khawar.studia.ui.components.Ico
import com.khawar.studia.ui.components.Icon
import com.khawar.studia.ui.components.Lbl
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.components.press
import com.khawar.studia.ui.theme.SubjectAppearance
import com.khawar.studia.ui.theme.S
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import kotlin.math.roundToInt

private data class DayBlock(val session: Session, val start: Long, val end: Long) {
    val minutes: Int get() = ((end - start) / 60_000.0).roundToInt()
}

private enum class AveragePeriod(val label: String) {
    WEEK("Weekly"), MONTH("Monthly"), YEAR("Yearly"), ALL("All time")
}

private val chapterPalette = listOf(
    Color(0xFF91A99B), Color(0xFFA6A0BC), Color(0xFFC5AD91),
    Color(0xFF8FA8B4), Color(0xFFC39D9D), Color(0xFFA4AE88),
    Color(0xFFB39B9F), Color(0xFF91A6A0), Color(0xFFB5A98E),
    Color(0xFF9A9EB1), Color(0xFFB49D83), Color(0xFF9EADA5),
)

private fun chapterColor(topicId: String?, data: AppData): Color {
    if (topicId == null) return Color(0xFFB8B8B0)
    val subject = data.topic(topicId)?.first
    return SubjectAppearance.color(subject?.color, subject?.id?.hashCode() ?: topicId.hashCode())
}

private fun dayBlocks(data: AppData, date: LocalDate, zone: ZoneId): List<DayBlock> {
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    return data.sessions.flatMap { session ->
        val intervals = session.intervals.ifEmpty {
            listOf(StudyInterval(session.start, session.start + session.minutes * 60_000L))
        }
        intervals.mapNotNull { interval ->
            val start = maxOf(interval.start, dayStart)
            val end = minOf(interval.end, dayEnd)
            if (end > start) DayBlock(session, start, end) else null
        }
    }.sortedBy { it.start }
}

private fun clockTime(epoch: Long, zone: ZoneId): String =
    Instant.ofEpochMilli(epoch).atZone(zone).format(DateTimeFormatter.ofPattern("h:mm a"))

private fun dayTotal(blocks: List<DayBlock>): Int =
    (blocks.sumOf { it.end - it.start } / 60_000.0).roundToInt()

private fun hourlySubjectMinutes(data: AppData, date: LocalDate, zone: ZoneId): List<Pair<String, IntArray>> {
    val startOfDay = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val endOfDay = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val totals = linkedMapOf<String, LongArray>()
    data.sessions.forEach { session ->
        val buckets = totals.getOrPut(session.subjectId) { LongArray(24) }
        val intervals = session.intervals.ifEmpty { listOf(StudyInterval(session.start, session.start + session.minutes * 60_000L)) }
        intervals.forEach { interval ->
            var cursor = maxOf(interval.start, startOfDay)
            val finish = minOf(interval.end, endOfDay)
            while (cursor < finish) {
                val local = Instant.ofEpochMilli(cursor).atZone(zone)
                val nextHour = local.withMinute(0).withSecond(0).withNano(0).plusHours(1).toInstant().toEpochMilli()
                val end = minOf(finish, nextHour)
                buckets[local.hour] += end - cursor
                cursor = end
            }
        }
    }
    return totals.map { (id, millis) -> id to IntArray(24) { (millis[it] / 60_000.0).roundToInt() } }
        .filter { (_, minutes) -> minutes.any { it > 0 } }
        .sortedBy { it.first }
}

private fun subjectChartColor(id: String, data: AppData): Color =
    SubjectAppearance.color(data.subject(id)?.color, id.hashCode())

@Composable
private fun HourlyFrequencyPolygon(data: AppData, date: LocalDate, zone: ZoneId) {
    val series = remember(data.sessions, date, zone) { hourlySubjectMinutes(data, date, zone) }
    val totals = IntArray(24) { hour -> series.sumOf { it.second[hour] } }
    var selectedHour by remember(date) { mutableIntStateOf(-1) }
    val colors = S.c
    Panel(gap = 9.dp) {
        Lbl("Study by hour")
        Muted("Minutes studied in each hour · tap a point for details", size = 10.5.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.height(166.dp).padding(end = 7.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf("60", "45", "30", "15", "0").forEach { T(it, 9.sp, FontWeight.Medium, S.c.ink2) }
            }
            Canvas(
                Modifier.weight(1f).height(166.dp).pointerInput(totals) {
                    detectTapGestures { point ->
                        val fraction = (point.x / size.width).coerceIn(0f, 1f)
                        selectedHour = (fraction * 23).roundToInt().coerceIn(0, 23)
                    }
                }
            ) {
                val left = 5.dp.toPx()
                val right = size.width - 5.dp.toPx()
                val top = 5.dp.toPx()
                val bottom = size.height - 6.dp.toPx()
                fun x(hour: Int) = left + (right - left) * (hour / 23f)
                fun y(minutes: Int): Float = bottom - (minutes.coerceIn(0, 60) / 60f) * (bottom - top)
                for (tick in listOf(0, 15, 30, 45, 60)) {
                    val yy = y(tick)
                    drawLine(colors.line.copy(alpha = .75f), Offset(left, yy), Offset(right, yy), 1.dp.toPx())
                }
                val cumulative = IntArray(24)
                series.forEach { (subjectId, values) ->
                    val lower = cumulative.copyOf()
                    for (hour in 0..23) cumulative[hour] += values[hour]
                    val area = Path().apply {
                        moveTo(x(0), y(lower[0]))
                        for (hour in 1..23) lineTo(x(hour), y(lower[hour]))
                        for (hour in 23 downTo 0) lineTo(x(hour), y(cumulative[hour]))
                        close()
                    }
                    drawPath(area, subjectChartColor(subjectId, data).copy(alpha = .48f))
                }
                val line = Path().apply {
                    moveTo(x(0), y(totals[0]))
                    for (hour in 1..23) lineTo(x(hour), y(totals[hour]))
                }
                drawPath(line, colors.ink, style = Stroke(width = 2.dp.toPx()))
                for (hour in 0..23) {
                    val picked = hour == selectedHour
                    drawCircle(if (totals[hour] > 0) colors.ink else colors.ink3, (if (picked) 4.5f else 2.2f).dp.toPx(), Offset(x(hour), y(totals[hour])))
                    if (picked) drawCircle(colors.card, 2.dp.toPx(), Offset(x(hour), y(totals[hour])))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 28.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "03", "06", "09", "12", "15", "18", "21", "24").forEach { T(it, 9.sp, FontWeight.Bold, S.c.ink2) }
        }
        if (selectedHour >= 0) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(S.c.tile).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                T("${String.format(java.util.Locale.US, "%02d:00", selectedHour)}–${String.format(java.util.Locale.US, "%02d:00", (selectedHour + 1) % 24)} · ${Calc.fmt(totals[selectedHour])}", 13.sp, FontWeight.ExtraBold)
                val contributors = series.mapNotNull { (id, values) -> values[selectedHour].takeIf { it > 0 }?.let { id to it } }
                if (contributors.isEmpty()) Muted("No study recorded in this hour.", size = 10.5.sp)
                contributors.forEach { (id, minutes) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(subjectChartColor(id, data)))
                        T(data.subject(id)?.name ?: "Deleted subject", 11.sp, FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 7.dp), maxLines = 1)
                        Muted(Calc.fmt(minutes), size = 10.5.sp)
                    }
                }
            }
        }
        if (series.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                series.take(4).forEach { (id, _) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(subjectChartColor(id, data)))
                        T(data.subject(id)?.name ?: "Other", 9.sp, FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun DaySummarySheetContent(
    data: AppData,
    date: LocalDate,
    zone: ZoneId,
    onFullDetails: () -> Unit,
    onClose: () -> Unit,
) {
    val blocks = remember(data.sessions, date, zone) { dayBlocks(data, date, zone) }
    val total = dayTotal(blocks)
    val sessions = blocks.groupBy { it.session.id }
    val subjects = sessions.values.mapNotNull { group -> data.subject(group.first().session.subjectId) }.distinctBy { it.id }
    val longest = sessions.values.maxOfOrNull { dayTotal(it) } ?: 0
    val subjectTotals = sessions.values.groupBy { it.first().session.subjectId }.mapValues { (_, group) ->
        group.sumOf { dayTotal(it) }
    }.toList().sortedByDescending { it.second }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Lbl("Daily summary")
                T("${Calc.dow(date)}, ${Calc.short(date)}", 19.sp, FontWeight.ExtraBold)
            }
            Tile(onClick = onClose, padding = 10.dp) { T("✕", 15.sp, FontWeight.Bold) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SummaryMetric("Study time", Calc.fmt(total), Modifier.weight(1f))
            SummaryMetric("Sessions", sessions.size.toString(), Modifier.weight(1f))
            SummaryMetric("Subjects", subjects.size.toString(), Modifier.weight(1f))
        }
        Panel(gap = 9.dp) {
            Lbl("Subject breakdown")
            if (subjectTotals.isEmpty()) Muted("No study sessions were recorded on this day.")
            subjectTotals.forEach { (id, minutes) ->
                val name = data.subject(id)?.name ?: "Deleted subject"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(name, 13.sp, FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
                    Muted(Calc.fmt(minutes), size = 12.sp)
                }
            }
            if (longest > 0) Muted("Longest subject session: ${Calc.fmt(longest)}", size = 11.sp)
        }
        Btn("View full day details", Modifier.fillMaxWidth()) { onFullDetails() }
    }
}

@Composable
private fun SummaryMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(S.c.tile).padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Muted(label, size = 10.sp)
        T(value, 16.sp, FontWeight.ExtraBold)
    }
}

@Composable
fun DayDetailsScreen(
    data: AppData,
    date: LocalDate,
    zone: ZoneId,
    onBack: () -> Unit,
    onDateChange: (LocalDate) -> Unit,
) {
    val blocks = remember(data.sessions, date, zone) { dayBlocks(data, date, zone) }
    val grouped = blocks.groupBy { it.session.id }
    val total = dayTotal(blocks)
    val subjects = grouped.values.mapNotNull { group -> data.subject(group.first().session.subjectId) }.distinctBy { it.id }
    val subjectTotals = grouped.values.groupBy { it.first().session.subjectId }.mapValues { (_, group) -> group.sumOf { dayTotal(it) } }.toList().sortedByDescending { it.second }
    val chapterTotals = grouped.values.groupBy { it.first().session.topicId }.mapValues { (_, group) -> group.sumOf { dayTotal(it) } }.toList().sortedByDescending { it.second }
    val longest = grouped.values.maxOfOrNull { dayTotal(it) } ?: 0
    var expandedRow by rememberSaveable(date.toString()) { mutableIntStateOf(-1) }
    var selectedSession by remember { mutableStateOf<Session?>(null) }
    var averagePeriod by rememberSaveable { mutableIntStateOf(0) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tile(onClick = onBack, padding = 10.dp) { Icon(Ico.BACK, 18.dp) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Lbl("Day details")
                T("${Calc.dow(date)}, ${Calc.short(date)}", 17.sp, FontWeight.ExtraBold)
            }
            Tile(onClick = { onDateChange(date.minusDays(1)); expandedRow = -1; selectedSession = null }, padding = 10.dp) { Icon(Ico.CHEVRON_LEFT, 17.dp) }
            Spacer(Modifier.width(5.dp))
            Tile(onClick = { onDateChange(date.plusDays(1)); expandedRow = -1; selectedSession = null }, padding = 10.dp) { Icon(Ico.CHEVRON_RIGHT, 17.dp) }
        }

        Panel(gap = 10.dp) {
            Lbl("Daily summary")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SummaryMetric("Study time", Calc.fmt(total), Modifier.weight(1f))
                SummaryMetric("Sessions", grouped.size.toString(), Modifier.weight(1f))
                SummaryMetric("Subjects", subjects.size.toString(), Modifier.weight(1f))
            }
            Muted(if (grouped.isEmpty()) "No study sessions were recorded on this day." else "Longest session: ${Calc.fmt(longest)}")
        }

        HourlyFrequencyPolygon(data, date, zone)

        Panel(gap = 11.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Lbl("24-hour activity")
                Spacer(Modifier.weight(1f))
                Muted("Tap a row to expand", size = 10.sp)
            }
            (0..3).forEach { row ->
                val startMinute = row * 360
                val endMinute = startMinute + 360
                val rowBlocks = blocks.filter { block ->
                    val localStart = Instant.ofEpochMilli(block.start).atZone(zone)
                    val localEnd = Instant.ofEpochMilli(block.end).atZone(zone)
                    val a = localStart.hour * 60 + localStart.minute
                    val b = if (localEnd.toLocalDate().isAfter(date)) 1440 else localEnd.hour * 60 + localEnd.minute
                    b > startMinute && a < endMinute
                }
                val rowMinutes = rowBlocks.sumOf { block ->
                    val a = Instant.ofEpochMilli(block.start).atZone(zone).let { it.hour * 60 + it.minute }
                    val endLocal = Instant.ofEpochMilli(block.end).atZone(zone)
                    val b = if (endLocal.toLocalDate().isAfter(date)) 1440 else endLocal.hour * 60 + endLocal.minute
                    (minOf(b, endMinute) - maxOf(a, startMinute)).coerceAtLeast(0)
                }
                Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(
                        Modifier.fillMaxWidth().press(haptic = false) {
                            expandedRow = if (expandedRow == row) -1 else row
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T("${hourLabel(startMinute)} – ${hourLabel(endMinute)}", 11.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
                        Muted(if (rowMinutes > 0) Calc.fmt(rowMinutes) else "—", size = 10.5.sp)
                    }
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().height(if (expandedRow == row) 54.dp else 18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(S.c.tile)
                            .then(if (expandedRow == row) Modifier else Modifier.press(haptic = false) { expandedRow = row }),
                    ) {
                        val width = maxWidth
                        for (hour in 0..6) {
                            val x = width * (hour / 6f)
                            Box(Modifier.offset(x = x).width(1.dp).fillMaxHeight().background(S.c.line.copy(alpha = .55f)))
                        }
                        rowBlocks.forEach { block ->
                            val localStart = Instant.ofEpochMilli(block.start).atZone(zone)
                            val localEnd = Instant.ofEpochMilli(block.end).atZone(zone)
                            val rawStart = localStart.hour * 60 + localStart.minute + localStart.second / 60f
                            val rawEnd = if (localEnd.toLocalDate().isAfter(date)) 1440f else localEnd.hour * 60 + localEnd.minute + localEnd.second / 60f
                            val a = maxOf(rawStart, startMinute.toFloat())
                            val b = minOf(rawEnd, endMinute.toFloat())
                            if (b > a) {
                                val left = width * ((a - startMinute) / 360f)
                                val blockWidth = (width * ((b - a) / 360f)).coerceAtLeast(2.dp)
                                Box(
                                    Modifier.offset(x = left).width(blockWidth).fillMaxHeight().padding(vertical = if (expandedRow == row) 5.dp else 2.dp)
                                        .clip(RoundedCornerShape(3.dp)).background(chapterColor(block.session.topicId, data))
                                        .then(if (expandedRow == row) Modifier.press(haptic = false) { selectedSession = block.session } else Modifier),
                                )
                            }
                        }
                    }
                    if (expandedRow == row) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            for (hour in 0..6) T(hourLabel(startMinute + hour * 60), 9.sp, FontWeight.Medium, S.c.ink2)
                        }
                        rowBlocks.distinctBy { it.session.id }.forEach { block ->
                            val sessionBlocks = rowBlocks.filter { it.session.id == block.session.id }
                            val minutes = dayTotal(sessionBlocks)
                            val subject = data.subject(block.session.subjectId)?.name ?: "Deleted subject"
                            val topic = data.topic(block.session.topicId)?.second?.title ?: "Unassigned chapter"
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(S.c.tile.copy(alpha = .55f))
                                    .press(haptic = false) { selectedSession = block.session }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(chapterColor(block.session.topicId, data)))
                                Column(Modifier.weight(1f).padding(start = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    T(topic, 11.5.sp, FontWeight.Bold, maxLines = 1)
                                    Muted(subject, size = 9.5.sp)
                                }
                                Muted(Calc.fmt(minutes), size = 10.5.sp)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(S.c.tile2))
                Muted("No study", size = 10.sp)
                chapterTotals.take(4).forEach { (topicId, _) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(chapterColor(topicId, data)))
                        T(data.topic(topicId)?.second?.title ?: "Other", 9.5.sp, FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }

        Panel(gap = 10.dp) {
            Lbl("Subject breakdown")
            if (subjectTotals.isEmpty()) Muted("No study time recorded.")
            subjectTotals.forEach { (id, minutes) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(data.subject(id)?.let { "${it.symbol ?: "●"}  ${it.name}" } ?: "Deleted subject", 12.5.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
                    Muted(Calc.fmt(minutes), size = 11.5.sp)
                }
            }
        }

        Panel(gap = 10.dp) {
            Lbl("Chapter breakdown")
            if (chapterTotals.isEmpty()) Muted("No chapter-level study time recorded.")
            chapterTotals.forEach { (id, minutes) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(data.topic(id)?.second?.title ?: "Unassigned chapter", 12.5.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
                    Muted(Calc.fmt(minutes), size = 11.5.sp)
                }
            }
        }

        Panel(gap = 10.dp) {
            Lbl("Session history")
            if (grouped.isEmpty()) Muted("Your recorded sessions will appear here.")
            grouped.values.sortedBy { it.minOf(DayBlock::start) }.forEach { sessionBlocks ->
                val session = sessionBlocks.first().session
                val subject = data.subject(session.subjectId)?.name ?: "Deleted subject"
                val topic = data.topic(session.topicId)?.second?.title ?: "Unassigned chapter"
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(subject, 12.sp, FontWeight.Bold, modifier = Modifier.weight(1f))
                        Muted(Calc.fmt(dayTotal(sessionBlocks)), size = 11.sp)
                    }
                    Muted(topic, size = 10.5.sp)
                    sessionBlocks.sortedBy { it.start }.forEach { block ->
                        Muted("${clockTime(block.start, zone)} – ${clockTime(block.end, zone)}", size = 10.sp)
                    }
                }
            }
        }

        Panel(gap = 10.dp) {
            Lbl("Daily average comparison")
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                AveragePeriod.entries.forEachIndexed { index, period ->
                    Tile(on = averagePeriod == index, padding = 8.dp, onClick = { averagePeriod = index }) {
                        T(period.label, 10.sp, FontWeight.Bold)
                    }
                }
            }
            val byDay = remember(data.sessions, zone) { Calc.byDay(data.sessions, zone) }
            val today = LocalDate.now(zone)
            val firstRecorded = byDay.keys.minOrNull()
            val bounds = averageBounds(date, AveragePeriod.entries[averagePeriod], today, firstRecorded)
            val days = ChronoUnit.DAYS.between(bounds.first, bounds.second).toInt().coerceAtLeast(1)
            val periodTotal = byDay.filterKeys { !it.isBefore(bounds.first) && it.isBefore(bounds.second) }.values.sum()
            val activeDays = byDay.count { (day, minutes) -> minutes > 0 && !day.isBefore(bounds.first) && day.isBefore(bounds.second) }
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Muted("${AveragePeriod.entries[averagePeriod].label} daily average", size = 10.sp)
                    T(Calc.fmt(periodTotal.toDouble() / days), 22.sp, FontWeight.ExtraBold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Muted("Active-day average", size = 10.sp)
                    T(if (activeDays > 0) Calc.fmt(periodTotal.toDouble() / activeDays) else "—", 16.sp, FontWeight.Bold)
                }
            }
            val diff = total - (periodTotal.toDouble() / days).roundToInt()
            Muted(if (periodTotal == 0) "Not enough recorded study history for this comparison." else "${if (diff >= 0) "↑" else "↓"} ${Calc.fmt(kotlin.math.abs(diff))} versus the ${AveragePeriod.entries[averagePeriod].label.lowercase()} daily average.")
            val previousSameWeekdays = (1..8).map { date.minusWeeks(it.toLong()) }.filter { it >= (firstRecorded ?: date) }
            if (previousSameWeekdays.size >= 3) {
                val sameWeekdayAverage = previousSameWeekdays.sumOf { byDay[it] ?: 0 }.toDouble() / previousSameWeekdays.size
                Muted("Same weekday average across ${previousSameWeekdays.size} previous weeks: ${Calc.fmt(sameWeekdayAverage)}.", size = 10.5.sp)
            } else {
                Muted("More weekday history is needed for a reliable same-weekday comparison.", size = 10.5.sp)
            }
        }
    }

    selectedSession?.let { session ->
        val sessionBlocks = grouped[session.id].orEmpty()
        AlertDialog(
            onDismissRequest = { selectedSession = null },
            title = { T(data.topic(session.topicId)?.second?.title ?: "Study session", 17.sp, FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    T(data.subject(session.subjectId)?.name ?: "Deleted subject", 13.sp, FontWeight.Bold)
                    Muted("Active intervals")
                    sessionBlocks.sortedBy { it.start }.forEach { block ->
                        Muted("${clockTime(block.start, zone)} – ${clockTime(block.end, zone)}")
                    }
                    T("Total on this day: ${Calc.fmt(dayTotal(sessionBlocks))}", 12.sp, FontWeight.Bold)
                }
            },
            confirmButton = { TextButton(onClick = { selectedSession = null }) { T("Close", 12.sp, FontWeight.Bold) } },
        )
    }
}

private fun averageBounds(
    date: LocalDate,
    period: AveragePeriod,
    today: LocalDate,
    firstRecorded: LocalDate?,
): Pair<LocalDate, LocalDate> {
    val start: LocalDate
    val end: LocalDate
    when (period) {
        AveragePeriod.WEEK -> {
            start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            end = start.plusWeeks(1)
        }
        AveragePeriod.MONTH -> {
            start = date.withDayOfMonth(1)
            end = start.plusMonths(1)
        }
        AveragePeriod.YEAR -> {
            start = date.withDayOfYear(1)
            end = start.plusYears(1)
        }
        AveragePeriod.ALL -> {
            start = firstRecorded ?: date
            end = today.plusDays(1)
        }
    }
    val effectiveEnd = if (end.isAfter(today.plusDays(1))) today.plusDays(1) else end
    return start to maxOf(start.plusDays(1), effectiveEnd)
}

private fun hourLabel(minute: Int): String {
    val hour = (minute / 60) % 24
    return when (hour) {
        0 -> "12 AM"
        12 -> "12 PM"
        in 1..11 -> "${hour} AM"
        else -> "${hour - 12} PM"
    }
}
