package com.maino.evolve

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.EventRepository
import com.maino.evolve.observer.NetworkObserver
import com.maino.evolve.observer.SystemSignalObserver
import com.maino.evolve.ui.EvolveDashboard
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var networkObserver: NetworkObserver
    private lateinit var systemSignalObserver: SystemSignalObserver

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = EventRepository(EvolveDatabase.getInstance(applicationContext).eventDao())
        networkObserver = NetworkObserver(applicationContext, repository)
        systemSignalObserver = SystemSignalObserver(applicationContext, repository)
        setContent {
            val events by repository.observeRecentEvents().collectAsState(initial = emptyList())
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF39D5C8),
                secondary = Color(0xFF64B5F6),
                background = Color(0xFF080D12),
                surface = Color(0xFF101820)
            )) { EvolveDashboard(events) }
        }
    }

    override fun onStart() {
        super.onStart()
        networkObserver.start()
        systemSignalObserver.start()
    }

    override fun onStop() {
        systemSignalObserver.stop()
        networkObserver.stop()
        super.onStop()
    }
}
