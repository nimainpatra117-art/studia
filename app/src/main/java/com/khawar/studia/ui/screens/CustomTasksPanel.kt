package com.khawar.studia.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khawar.studia.AppViewModel
import com.khawar.studia.data.AppData
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.theme.S

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomTasksPanel(vm: AppViewModel, data: AppData) {
    var expanded by remember { mutableStateOf(false) }
    val tasks = data.customTasks.sortedWith(compareBy({ it.completed }, { -it.created }))
    val openCount = tasks.count { !it.completed }
    val running = tasks.firstOrNull { it.timerStartedAt != null }
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running?.id) {
        while (running != null) {
            delay(1000L)
            clockNow = System.currentTimeMillis()
        }
    }

    // A compact half-width card: it does not compete with or reduce the main focus timer.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Tile(
            Modifier.fillMaxWidth(0.49f),
            onClick = { expanded = true },
        ) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T("One-off tasks", 13.sp, FontWeight.ExtraBold, modifier = Modifier.weight(1f), maxLines = 1)
                    T("+", 20.sp, FontWeight.Bold, S.c.accent)
                }
                T(openCount.toString(), 29.sp, FontWeight.ExtraBold)
                Muted(if (running != null) "Timer running" else "$openCount open", size = 11.sp)
                if (running != null) Muted(formatTaskTime(running.elapsedMillis(clockNow)), size = 11.sp)
            }
        }
    }

    if (expanded) {
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            containerColor = S.c.bg,
            contentColor = S.c.ink,
        ) {
            TaskManagerContent(vm, data)
        }
    }
}

@Composable
private fun TaskManagerContent(vm: AppViewModel, data: AppData) {
    var draft by remember { mutableStateOf("") }
    var deleteConfirmId by remember { mutableStateOf<String?>(null) }
    val tasks = data.customTasks.sortedWith(compareBy({ it.completed }, { -it.created }))
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tasks.any { it.timerStartedAt != null }) {
        while (tasks.any { it.timerStartedAt != null }) {
            delay(1000L)
            clockNow = System.currentTimeMillis()
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        T("One-off tasks", 20.sp, FontWeight.ExtraBold)
        Muted("Small personal tasks, kept separate from subject and chapter study time.", size = 12.sp)
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { T("Add a task…", 14.sp) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )
        Tile(Modifier.fillMaxWidth(), onClick = {
            vm.addCustomTask(draft)
            draft = ""
        }) {
            T("Add task", 13.sp, FontWeight.Bold, S.c.accent)
        }
        tasks.take(20).forEach { task ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = task.completed,
                    onCheckedChange = { vm.completeCustomTask(task.id, it) },
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T(task.title, 14.sp, FontWeight.SemiBold, maxLines = 2)
                    val elapsed = task.elapsedMillis(clockNow)
                    Muted(if (elapsed > 0L) "Tracked ${formatTaskTime(elapsed)}" else "No time tracked", size = 11.sp)
                }
                if (!task.completed) {
                    Tile(onClick = {
                        if (task.timerStartedAt == null) vm.startCustomTaskTimer(task.id)
                        else vm.pauseCustomTaskTimer(task.id)
                    }) {
                        T(if (task.timerStartedAt == null) "▶" else "Ⅱ", 14.sp, FontWeight.Bold, S.c.accent)
                    }
                }
                Tile(onClick = {
                    if (deleteConfirmId == task.id) {
                        vm.deleteCustomTask(task.id)
                        deleteConfirmId = null
                    } else deleteConfirmId = task.id
                }) {
                    T(if (deleteConfirmId == task.id) "Again" else "×", 12.sp, FontWeight.Bold,
                        if (deleteConfirmId == task.id) S.c.accent else S.c.ink2)
                }
            }
            if (deleteConfirmId == task.id) {
                Muted("Tap Again to delete this task and its tracked time.", size = 10.5.sp)
            }
        }
        if (tasks.isEmpty()) {
            Panel { Muted("Add a one-off task, or use a chapter from your subjects.") }
        }
    }
}

private fun formatTaskTime(millis: Long): String {
    val totalMinutes = millis / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
