package com.khawar.studia.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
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
import com.khawar.studia.ui.components.Lbl
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.theme.S

@Composable
fun CustomTasksPanel(vm: AppViewModel, data: AppData) {
    var draft by remember { mutableStateOf("") }
    val tasks = data.customTasks.sortedWith(compareBy({ it.completed }, { -it.created }))
    var clockNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(tasks.any { it.timerStartedAt != null }) {
        while (tasks.any { it.timerStartedAt != null }) {
            delay(1000L)
            clockNow = System.currentTimeMillis()
        }
    }
    Panel(gap = 10.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T("Today", 18.sp, FontWeight.ExtraBold)
                Muted("${tasks.count { !it.completed }} open · one-off tasks", size = 12.sp)
            }
            T("+ Add", 13.sp, FontWeight.Bold, S.c.accent)
        }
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
        tasks.take(8).forEach { task ->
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
            }
        }
        if (tasks.isEmpty()) Muted("Add a one-off task, or use a chapter from your subjects.", size = 12.sp)
    }
}

private fun formatTaskTime(millis: Long): String {
    val totalMinutes = millis / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}
