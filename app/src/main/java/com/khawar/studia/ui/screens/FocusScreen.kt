package com.khawar.studia.ui.screens

import androidx.compose.foundation.background
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.khawar.studia.SessionNotifier
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.khawar.studia.AppViewModel
import com.khawar.studia.PRESETS
import com.khawar.studia.Sheet
import com.khawar.studia.data.AppData
import com.khawar.studia.data.Calc
import com.khawar.studia.ui.components.Dial
import com.khawar.studia.ui.components.Ico
import com.khawar.studia.ui.components.Lbl
import com.khawar.studia.ui.components.Muted
import com.khawar.studia.ui.components.Panel
import com.khawar.studia.ui.components.Pill
import com.khawar.studia.ui.components.PixelText
import com.khawar.studia.ui.components.SectionRow
import com.khawar.studia.ui.components.SlideToConfirm
import com.khawar.studia.ui.components.T
import com.khawar.studia.ui.components.Tile
import com.khawar.studia.ui.components.press
import com.khawar.studia.ui.theme.S

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(vm: AppViewModel, data: AppData) {
    val problem by vm.store.problem.collectAsStateWithLifecycle()
    var stopwatchPending by remember { mutableStateOf(false) }
    var showQuickStart by remember { mutableStateOf(false) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (stopwatchPending) vm.startStopwatch() else vm.startRun()
    }
    val startWithNotification = { stopwatch: Boolean ->
        if (Build.VERSION.SDK_INT >= 33 && !vm.askedNotifications &&
            !SessionNotifier.canPost(vm.getApplication())
        ) {
            vm.askedNotifications = true
            stopwatchPending = stopwatch
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (stopwatch) vm.startStopwatch() else vm.startRun()
    }
    val start = { startWithNotification(false) }
    val startStopwatch = { startWithNotification(true) }
    val c = S.c
    val (subject, topic) = vm.focusTarget(data)
    val len = data.focusLength
    val customOn = vm.customSelected || len !in PRESETS

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        problem?.let { p ->
            Panel(gap = 8.dp, onClick = { vm.selectTab(com.khawar.studia.Tab.SETTINGS) }) {
                T("Your saved data needs a look", 15.sp, FontWeight.ExtraBold, S.c.accent)
                Muted(p.message + " Open Settings for details.")
            }
        }
        Panel(horizontalAlignment = Alignment.CenterHorizontally, gap = 14.dp) {
            Lbl("Session length")
            PixelText(Calc.hhmm(len), 96.dp)
            Muted("hours : minutes", size = 12.sp)
        }

        Tile(Modifier.fillMaxWidth(), onClick = { vm.sheet = Sheet.Pick(subject?.id) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Lbl("Studying")
                    T(subject?.name ?: "Add a subject first", 16.sp, FontWeight.ExtraBold, maxLines = 1)
                    Muted(topic?.title ?: "Any topic", size = 13.sp)
                }
                Pill { T("Change", 12.sp, FontWeight.Bold) }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionRow("Length") { Muted("Choose a preset or scroll the dial", size = 12.sp) }
            Box(Modifier.weight(1f))
            Tile(onClick = { showQuickStart = true }, padding = 9.dp) {
                T("+", 23.sp, FontWeight.Bold, c.accent)
            }
        }

        Row(Modifier.fillMaxWidth().height(224.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Preset("25", "min", !customOn && len == 25, Modifier.weight(1f)) { vm.choosePreset(25) }
                    Preset("50", "min", !customOn && len == 50, Modifier.weight(1f)) { vm.choosePreset(50) }
                    Preset("90", "min", !customOn && len == 90, Modifier.weight(1f)) { vm.choosePreset(90) }
                }
                Tile(Modifier.fillMaxWidth().weight(1f), on = customOn, onClick = {
                    vm.customSelected = true
                    vm.sheet = Sheet.Duration(com.khawar.studia.DurationKind.CUSTOM)
                }, contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        T("Custom timer", 15.sp, FontWeight.Bold)
                        Muted(Calc.hhmm(len), size = 12.sp)
                    }
                }
            }
            // Keep the original vertical scrolling dial and its interaction unchanged.
            Dial(len, { vm.setLength(it); if (it !in PRESETS) vm.customSelected = true }, Modifier.width(86.dp).fillMaxHeight())
        }

        SlideToConfirm(
            text = "Slide to start",
            icon = Ico.PLAY,
            track = c.slider, knob = c.sel, knobContent = c.onSel, hint = c.ink2,
            modifier = Modifier.padding(top = 4.dp),
        ) { start() }

        Tile(Modifier.fillMaxWidth(), onClick = { startStopwatch() }) {
            Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("Stopwatch", 16.sp, FontWeight.ExtraBold)
                    Muted("Start an open-ended study session", size = 12.sp)
                }
                T("START  →", 12.sp, FontWeight.ExtraBold, c.accent)
            }
        }

        CustomTasksPanel(vm, data)
    }

    if (showQuickStart) {
        ModalBottomSheet(
            onDismissRequest = { showQuickStart = false },
            containerColor = c.bg,
            contentColor = c.ink,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                T("Quick start", 20.sp, FontWeight.ExtraBold)
                Muted("Choose how you want to study.")
                Tile(Modifier.fillMaxWidth(), onClick = { showQuickStart = false; start() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T("Start selected timer", 15.sp, FontWeight.Bold)
                        Muted("${Calc.hhmm(len)} · ${subject?.name ?: "Choose a subject"}", size = 12.sp)
                    }
                }
                Tile(Modifier.fillMaxWidth(), onClick = {
                    showQuickStart = false
                    vm.customSelected = true
                    vm.sheet = Sheet.Duration(com.khawar.studia.DurationKind.CUSTOM)
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T("Set a custom timer", 15.sp, FontWeight.Bold)
                        Muted("Choose a duration up to four hours", size = 12.sp)
                    }
                }
                Tile(Modifier.fillMaxWidth(), onClick = { showQuickStart = false; startStopwatch() }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        T("Start stopwatch", 15.sp, FontWeight.Bold)
                        Muted("Open-ended study session", size = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Preset(value: String, unit: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Tile(modifier.fillMaxHeight(), on = on, onClick = onClick, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(value, 25.sp, FontWeight.SemiBold, maxLines = 1)
            Muted(unit, size = 12.sp)
        }
    }
}
