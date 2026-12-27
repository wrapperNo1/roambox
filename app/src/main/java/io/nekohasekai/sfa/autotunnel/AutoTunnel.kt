package io.nekohasekai.sfa.autotunnel

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import io.nekohasekai.sfa.Application
import io.nekohasekai.sfa.database.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/** Stored configuration and the on/off switch of the auto-tunnel service. */
object AutoTunnel {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableConfig = MutableStateFlow(AutoTunnelConfig())
    private var loaded = false

    /** Valid after [load]. */
    val config: StateFlow<AutoTunnelConfig> get() = mutableConfig

    /** What the service last saw and did, for the settings screen. */
    val state = MutableStateFlow<Pair<NetworkSnapshot, Decision>?>(null)

    @Synchronized
    fun load(): AutoTunnelConfig {
        if (!loaded) {
            val stored = Settings.autoTunnelConfig
            if (stored.isNotEmpty()) {
                runCatching { mutableConfig.value = json.decodeFromString<AutoTunnelConfig>(stored) }
            }
            loaded = true
        }
        return mutableConfig.value
    }

    @Synchronized
    fun update(transform: (AutoTunnelConfig) -> AutoTunnelConfig) {
        val updated = transform(load())
        mutableConfig.value = updated
        Settings.autoTunnelConfig = json.encodeToString(AutoTunnelConfig.serializer(), updated)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        update { it.copy(enabled = enabled) }
        if (enabled) start(context) else context.stopService(Intent(context, AutoTunnelService::class.java))
    }

    /** Starts the service if the user left auto-tunneling on. */
    fun ensureRunning(context: Context = Application.application) {
        if (load().enabled) start(context)
    }

    private fun start(context: Context) {
        runCatching {
            ContextCompat.startForegroundService(context, Intent(context, AutoTunnelService::class.java))
        }
    }
}
