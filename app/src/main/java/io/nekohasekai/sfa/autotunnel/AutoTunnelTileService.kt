package io.nekohasekai.sfa.autotunnel

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import io.nekohasekai.sfa.database.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile that turns auto-tunneling on or off. */
@RequiresApi(24)
class AutoTunnelTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        scope = CoroutineScope(Job() + Dispatchers.Main.immediate).also { scope ->
            scope.launch {
                Settings.dataStore.initialize()
                AutoTunnel.load()
                AutoTunnel.config.collect { show(it.enabled) }
            }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        val toggle = {
            scope?.launch {
                Settings.dataStore.initialize()
                AutoTunnel.setEnabled(applicationContext, !AutoTunnel.load().enabled)
            }
            Unit
        }
        if (isLocked) unlockAndRun { toggle() } else toggle()
    }

    private fun show(enabled: Boolean) {
        qsTile?.apply {
            state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
