package io.nekohasekai.sfa.autotunnel

import kotlinx.coroutines.withContext
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.nekohasekai.sfa.Application
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.bg.BoxService
import io.nekohasekai.sfa.compose.MainActivity
import io.nekohasekai.sfa.constant.Status
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.database.Settings
import io.nekohasekai.sfa.ktx.hasPermission
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts, stops or switches the tunnel when the network changes.
 *
 * A decision is applied once per network, so turning the tunnel on or off by hand
 * stays in effect until the device moves to a different network.
 */
class AutoTunnelService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    private data class Key(val type: NetworkType, val ssid: String?, val bssid: String?, val captivePortal: Boolean)

    /** Network whose decision is in effect. */
    private var appliedKey: Key? = null

    /** Profile to bring back after "stop on no network"; null if nothing was running. */
    private var profileBeforeDrop: Long? = null
    private var stoppedForDrop = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISABLE) {
            AutoTunnel.setEnabled(this, false)
            return START_NOT_STICKY
        }
        showForeground(getString(R.string.auto_tunnel_waiting))
        if (job?.isActive != true) job = scope.launch { run() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        AutoTunnel.state.value = null
        super.onDestroy()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun run() {
        Settings.dataStore.initialize()
        AutoTunnel.load()
        AutoTunnel.config
            .flatMapLatest { config ->
                // New settings apply at once, even on the same network.
                appliedKey = null
                stoppedForDrop = false
                NetworkWatcher(this, config).snapshots().distinctUntilChanged().map { config to it }
            }
            .collectLatest { (config, network) ->
                // Let a new network settle. A newer snapshot cancels this block, including the delays.
                delay(SETTLE_DELAY)
                try {
                    evaluate(config, network)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "apply auto-tunnel decision", e)
                }
            }
    }

    private suspend fun evaluate(config: AutoTunnelConfig, network: NetworkSnapshot) {
        val profiles = withContext(Dispatchers.IO) { ProfileManager.list() }.map { it.id }
        val decision = AutoTunnelRules.decide(config, network, profiles)
        AutoTunnel.state.value = network to decision
        showForeground(describe(config, network, decision))
        if (decision.reason == Reason.OTHER_VPN) {
            // Apply the rules again once the other VPN has gone.
            appliedKey = null
            stoppedForDrop = false
            return
        }
        if (decision.action == TunnelAction.Keep) return

        if (network.type == NetworkType.NONE) {
            // Networks often drop for a few seconds while switching.
            delay(CONFIRM_DELAY - SETTLE_DELAY)
            if (!stoppedForDrop) {
                profileBeforeDrop = Settings.selectedProfile.takeIf { BoxService.currentStatus.value != Status.Stopped }
                stoppedForDrop = true
                stopTunnel()
            }
            return
        }

        val key = Key(
            type = network.type,
            ssid = network.ssid,
            // Roaming between access points only counts when a rule names one.
            bssid = network.bssid.takeIf { usesBssid(config) },
            captivePortal = network.captivePortal && config.stopOnCaptivePortal,
        )
        if (key == appliedKey) {
            if (stoppedForDrop) {
                stoppedForDrop = false
                profileBeforeDrop?.let { startTunnel(it) }
            }
            return
        }

        var wait = 0L
        // A captive portal can flap, so only believe it is gone after a while.
        val applied = appliedKey
        if (applied != null && applied.captivePortal && !key.captivePortal && applied.ssid == key.ssid) {
            wait = CONFIRM_DELAY
        }
        if (decision.reason == Reason.TRUSTED_WIFI) wait = maxOf(wait, config.wifiStopDelaySeconds * 1000L)
        if (config.delayOnAndroidAuto && NetworkWatcher.isAndroidAutoConnected(this)) {
            wait = maxOf(wait, ANDROID_AUTO_DELAY)
        }
        delay((wait - SETTLE_DELAY).coerceAtLeast(0))

        when (val action = decision.action) {
            is TunnelAction.Start -> startTunnel(action.profileId)
            TunnelAction.Stop -> stopTunnel()
            TunnelAction.Keep -> Unit
        }
        appliedKey = key
        stoppedForDrop = false
    }

    private fun usesBssid(config: AutoTunnelConfig): Boolean =
        config.mappings.any { it.bssids.isNotEmpty() } || config.trustedNetworks.any(WifiPattern::looksLikeBssid)

    private suspend fun startTunnel(profileId: Long) {
        if (awaitSettled() == Status.Started) {
            if (Settings.selectedProfile == profileId) return
            stopTunnel()
        }
        Settings.selectedProfile = profileId
        ProfileManager.notifySelectionChanged()
        BoxService.start().join()
        // Do not let the next decision overtake a start that is still being delivered.
        withTimeoutOrNull(STATUS_TIMEOUT) { BoxService.currentStatus.first { it != Status.Stopped } }
    }

    private suspend fun stopTunnel() {
        if (awaitSettled() == Status.Stopped) return
        BoxService.stop()
        withTimeoutOrNull(STATUS_TIMEOUT) { BoxService.currentStatus.first { it == Status.Stopped } }
    }

    private suspend fun awaitSettled(): Status = withTimeoutOrNull(STATUS_TIMEOUT) {
        BoxService.currentStatus.first { it == Status.Started || it == Status.Stopped }
    } ?: BoxService.currentStatus.value

    private fun describe(config: AutoTunnelConfig, network: NetworkSnapshot, decision: Decision): String {
        if (decision.reason == Reason.OTHER_VPN) return getString(R.string.auto_tunnel_reason_other_vpn)
        if (network.type == NetworkType.WIFI && network.ssid == null && config.hasWifiRules) {
            DetectionIssue.check(this, config.detection)?.let { return getString(it.message) }
        }
        val name = when (network.type) {
            NetworkType.NONE -> getString(R.string.auto_tunnel_no_network)
            NetworkType.ETHERNET -> getString(R.string.auto_tunnel_ethernet)
            NetworkType.MOBILE -> getString(R.string.auto_tunnel_mobile)
            NetworkType.WIFI -> network.ssid ?: getString(R.string.auto_tunnel_wifi_unknown)
        }
        val action = when (decision.action) {
            is TunnelAction.Start -> getString(R.string.auto_tunnel_action_on)
            TunnelAction.Stop -> getString(R.string.auto_tunnel_action_off)
            TunnelAction.Keep -> getString(R.string.auto_tunnel_action_keep)
        }
        return "$name: $action"
    }

    private fun showForeground(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Application.notification.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.auto_tunnel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_menu)
            .setContentTitle(getString(R.string.auto_tunnel))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(
                0,
                getString(R.string.auto_tunnel_notification_stop),
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, AutoTunnelService::class.java).setAction(ACTION_DISABLE),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        var type = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (e: SecurityException) {
            // Location type is refused when started in the background without "allow all the time".
            Log.w(TAG, "foreground without location", e)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
        }
    }

    companion object {
        private const val TAG = "AutoTunnelService"
        private const val CHANNEL = "auto-tunnel"
        private const val NOTIFICATION_ID = 7001
        private const val SETTLE_DELAY = 2_000L
        private const val ANDROID_AUTO_DELAY = 30_000L
        private const val STATUS_TIMEOUT = 15_000L
        private const val CONFIRM_DELAY = 8_000L
        private const val ACTION_DISABLE = "io.nekohasekai.sfa.autotunnel.DISABLE"
    }
}
