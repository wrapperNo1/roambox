package io.nekohasekai.sfa.autotunnel

import android.app.Activity
import android.os.Bundle
import io.nekohasekai.sfa.database.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Launcher shortcuts "Start auto-tunnel" and "Stop auto-tunnel". */
class AutoTunnelShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val enable = intent.action?.endsWith(".AUTO_TUNNEL_START") == true
        CoroutineScope(Dispatchers.Main.immediate).launch {
            Settings.dataStore.initialize()
            AutoTunnel.setEnabled(applicationContext, enable)
        }
        finish()
    }
}
