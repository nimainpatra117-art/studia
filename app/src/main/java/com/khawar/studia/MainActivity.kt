package com.khawar.studia

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.FlowPreview
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import com.khawar.studia.ui.StudiaApp
import com.khawar.studia.widgets.WidgetRenderer

@OptIn(FlowPreview::class)
class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            vm.store.state.debounce(250).collect { data ->
                WidgetRenderer.refreshAll(this@MainActivity, data)
            }
        }
        setContent {
            StudiaApp(vm) { dark ->
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        SessionNotifier.appVisible = true
        vm.onAppVisible()
    }

    override fun onStop() {
        super.onStop()
        SessionNotifier.appVisible = false
        vm.store.flush()
        WidgetRenderer.refreshAll(this)
    }
}
