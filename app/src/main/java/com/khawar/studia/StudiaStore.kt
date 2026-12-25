package com.khawar.studia

import android.app.Application
import com.khawar.studia.data.Sample
import com.khawar.studia.data.Store
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * One process-wide Store shared by the activity, notification receivers,
 * widgets and the foreground service. A ViewModel-owned Store is not suitable
 * here because background components must never maintain a second data copy.
 */
object StudiaStore {
    @Volatile private var instance: Store? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun get(app: Application): Store = instance ?: synchronized(this) {
        instance ?: Store(
            File(app.filesDir, "studia.json"),
            scope,
        ) {
            Sample.create(System.currentTimeMillis(), ZoneId.systemDefault())
        }.also { instance = it }
    }
}
