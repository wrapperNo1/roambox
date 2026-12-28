package io.nekohasekai.sfa.autotunnel

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import androidx.core.content.ContextCompat
import io.nekohasekai.sfa.bg.BoxService
import io.nekohasekai.sfa.constant.Status
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.transformLatest
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.Build
import android.util.Log
import com.topjohnwu.superuser.Shell
import io.nekohasekai.sfa.Application
import io.nekohasekai.sfa.vendor.ShizukuPackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Watches the physical (non-VPN) networks and reports the one that counts. */
class NetworkWatcher(private val context: Context, private val config: AutoTunnelConfig) {
    private data class Raw(
        val type: NetworkType,
        val captivePortal: Boolean = false,
        val wifi: NetworkCapabilities? = null,
    )

    private val usesShell = config.detection == WifiDetection.SHIZUKU || config.detection == WifiDetection.ROOT

    @OptIn(ExperimentalCoroutinesApi::class)
    fun snapshots(): Flow<NetworkSnapshot> = combine(physical(), otherVpn()) { network, otherVpn ->
        network.copy(otherVpn = otherVpn)
    }

    // Switching Location on or off changes what can be read, so register again.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun physical(): Flow<NetworkSnapshot> = locationChanges().flatMapLatest { raw() }.conflate().map { raw ->
        if (raw.type != NetworkType.WIFI) {
            NetworkSnapshot(raw.type)
        } else {
            val (ssid, bssid) = wifiIdentity(raw.wifi)
            // Signal changes are frequent; do not start a shell for each one.
            if (usesShell) delay(SHELL_INTERVAL)
            NetworkSnapshot(raw.type, ssid, bssid, raw.captivePortal)
        }
    }

    private fun locationChanges(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                trySend(Unit)
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(LocationManager.MODE_CHANGED_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }

    /**
     * A VPN network while our tunnel is stopped belongs to another app. The wait covers our own
     * VPN network lingering for a moment after the tunnel stops.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun otherVpn(): Flow<Boolean> {
        if (!config.respectOtherVpn) return flowOf(false)
        return combine(vpnPresent(), BoxService.currentStatus) { present, status -> present && status == Status.Stopped }
            .distinctUntilChanged()
            .transformLatest { other ->
                if (other) delay(OTHER_VPN_CONFIRM)
                emit(other)
            }
            .distinctUntilChanged()
    }

    private fun vpnPresent(): Flow<Boolean> = callbackFlow {
        val connectivity = Application.connectivity
        val networks = HashSet<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(networks) {
                    networks.add(network)
                    trySend(true)
                }
            }

            override fun onLost(network: Network) {
                synchronized(networks) {
                    networks.remove(network)
                    trySend(networks.isNotEmpty())
                }
            }
        }
        trySend(false)
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.registerNetworkCallback(request, callback)
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }

    private fun raw(): Flow<Raw> = callbackFlow {
        val connectivity = Application.connectivity
        val networks = LinkedHashMap<Network, NetworkCapabilities>()

        fun publish() {
            trySend(pick(networks.values))
        }

        fun changed(network: Network, capabilities: NetworkCapabilities) {
            synchronized(networks) {
                networks[network] = capabilities
                publish()
            }
        }

        fun lost(network: Network) {
            synchronized(networks) {
                networks.remove(network)
                publish()
            }
        }

        val callback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.detection == WifiDetection.DEFAULT) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed(network, capabilities)

                override fun onLost(network: Network) = lost(network)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = changed(network, capabilities)

                override fun onLost(network: Network) = lost(network)
            }
        }
        // A request excludes VPN networks by default.
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        connectivity.registerNetworkCallback(request, callback)
        synchronized(networks) { publish() }
        awaitClose { connectivity.unregisterNetworkCallback(callback) }
    }

    /** Ethernet wins, then Wi-Fi, then mobile data. */
    private fun pick(networks: Collection<NetworkCapabilities>): Raw {
        fun find(transport: Int) = networks.filter { it.hasTransport(transport) }.let { found ->
            found.firstOrNull(::isValidated) ?: found.firstOrNull()
        }
        if (find(NetworkCapabilities.TRANSPORT_ETHERNET) != null) return Raw(NetworkType.ETHERNET)
        val wifi = find(NetworkCapabilities.TRANSPORT_WIFI)
        val cellular = find(NetworkCapabilities.TRANSPORT_CELLULAR)
        if (wifi != null) {
            val captive = wifi.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            val unusable = !isValidated(wifi) && cellular != null && isValidated(cellular)
            if (unusable && config.unusableWifiAsMobile && !(captive && config.stopOnCaptivePortal)) {
                return Raw(NetworkType.MOBILE)
            }
            return Raw(NetworkType.WIFI, captive, wifi)
        }
        return Raw(if (cellular != null) NetworkType.MOBILE else NetworkType.NONE)
    }

    private fun isValidated(capabilities: NetworkCapabilities): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

    private suspend fun wifiIdentity(capabilities: NetworkCapabilities?): Pair<String?, String?> {
        return try {
            when (config.detection) {
                WifiDetection.DEFAULT ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        clean(capabilities?.transportInfo as? WifiInfo)
                    } else {
                        legacy()
                    }

                WifiDetection.LEGACY -> legacy()
                WifiDetection.SHIZUKU -> parseStatus(ShizukuPackageManager.wifiStatus())
                WifiDetection.ROOT -> withContext(Dispatchers.IO) {
                    parseStatus(Shell.cmd("cmd wifi status").exec().out.joinToString("\n"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "read Wi-Fi name", e)
            null to null
        }
    }

    @Suppress("DEPRECATION")
    private fun legacy(): Pair<String?, String?> = clean(Application.wifiManager.connectionInfo)

    private fun clean(info: WifiInfo?): Pair<String?, String?> {
        if (info == null) return null to null
        val ssid = info.ssid?.takeIf { it != "<unknown ssid>" }?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() }
        val bssid = info.bssid?.takeIf { it != "02:00:00:00:00:00" }
        return ssid to bssid
    }

    companion object {
        private const val TAG = "NetworkWatcher"
        private const val SHELL_INTERVAL = 3_000L
        private const val OTHER_VPN_CONFIRM = 3_000L
        private val CONNECTED_TO = Regex("""Wifi is connected to "(.*)"""")
        private val BSSID = Regex("""BSSID: ([0-9a-fA-F:]{17})""")

        /** Reads the output of `cmd wifi status`. */
        fun parseStatus(output: String?): Pair<String?, String?> {
            if (output == null) return null to null
            val ssid = CONNECTED_TO.find(output)?.groupValues?.get(1)
            val bssid = if (ssid != null) BSSID.find(output)?.groupValues?.get(1) else null
            return ssid to bssid
        }

        fun isAndroidAutoConnected(context: Context): Boolean = runCatching {
            context.contentResolver.query(
                android.net.Uri.parse("content://androidx.car.app.connection"),
                arrayOf("CarConnectionState"),
                null,
                null,
                null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex("CarConnectionState")
                column >= 0 && cursor.moveToNext() && cursor.getInt(column) != 0
            } ?: false
        }.getOrDefault(false)
    }
}
