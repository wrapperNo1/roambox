package io.nekohasekai.sfa.bg

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.nekohasekai.sfa.autotunnel.AutoTunnel
import io.nekohasekai.sfa.database.Settings
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BootReceiver : BroadcastReceiver() {
    @OptIn(DelicateCoroutinesApi::class)
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
            }

            else -> return
        }
        val action = intent.action
        val pendingResult = goAsync()
        GlobalScope.launch(Dispatchers.IO) {
            try {
                Settings.dataStore.initialize()
                val autoTunnel = AutoTunnel.load()
                if (autoTunnel.enabled) {
                    if (action == Intent.ACTION_BOOT_COMPLETED && !autoTunnel.startOnBoot) {
                        AutoTunnel.update { it.copy(enabled = false) }
                    } else {
                        // Auto-tunnel decides which tunnel runs, so nothing else is restored.
                        AutoTunnel.ensureRunning(context)
                        return@launch
                    }
                }
                if (Settings.startedByUser) {
                    CrashReportManager.refresh()
                    if (CrashReportManager.unreadCount.value > 0) {
                        Settings.startedByUser = false
                        return@launch
                    }
                    withContext(Dispatchers.Main) {
                        BoxService.start().join()
                    }
                }
            } finally {
                Settings.dataStore.flush()
                pendingResult.finish()
            }
        }
    }
}
