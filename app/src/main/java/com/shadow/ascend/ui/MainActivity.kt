package com.shadow.ascend.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.shadow.ascend.alarm.BackupClockAlarm
import com.shadow.ascend.alarm.SelfHealWorker
import com.shadow.ascend.container
import com.shadow.ascend.ui.theme.AscendTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AscendTheme {
                AscendNavHost(startOnboarding = !container.settings.current.onboarded)
            }
        }
    }

    /** Every app open repairs and re-arms the alarm, flushes history into Room and syncs the backup alarm. */
    override fun onResume() {
        super.onResume()
        val c = container
        c.wakeFlow.reconcile("app open")
        SelfHealWorker.enqueue(this)
        BackupClockAlarm.sync(this, c)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { c.history.flushPending() } }
        }
    }
}
