package io.nekohasekai.sfa.compose.screen.autotunnel

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.autotunnel.AutoTunnel
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig.Companion.NO_PROFILE
import io.nekohasekai.sfa.autotunnel.Decision
import io.nekohasekai.sfa.autotunnel.DetectionIssue
import io.nekohasekai.sfa.autotunnel.NetworkSnapshot
import io.nekohasekai.sfa.autotunnel.NetworkType
import io.nekohasekai.sfa.autotunnel.Reason
import io.nekohasekai.sfa.autotunnel.TunnelAction
import io.nekohasekai.sfa.autotunnel.hasWifiRules
import io.nekohasekai.sfa.database.Profile

private data class ProfilePicker(val title: String, val selected: Long, val save: (Long) -> Unit)

@Composable
fun AutoTunnelScreen(navController: NavController) {
    Page(R.string.auto_tunnel, navController) {
        val profiles = rememberProfiles() ?: return@Page
        val context = LocalContext.current
        val config by AutoTunnel.config.collectAsState()
        val state by AutoTunnel.state.collectAsState()
        var picker by remember { mutableStateOf<ProfilePicker?>(null) }
        var recheck by remember { mutableStateOf(0) }
        val resumed = rememberResumeCount()
        val issue = remember(resumed, recheck, config.detection, state) { DetectionIssue.check(context, config.detection) }
        val batteryLimited = remember(resumed) { !ignoresBatteryOptimizations(context) }

        fun update(transform: (AutoTunnelConfig) -> AutoTunnelConfig) = AutoTunnel.update(transform)

        val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (VpnService.prepare(context) == null) AutoTunnel.setEnabled(context, true)
        }

        fun enable(enabled: Boolean) {
            val intent = if (enabled) VpnService.prepare(context) else null
            if (intent != null) vpnPermission.launch(intent) else AutoTunnel.setEnabled(context, enabled)
        }

        if (config.hasWifiRules) DetectionNotice(issue) { recheck++ }
        if (config.enabled && batteryLimited) {
            Notice(R.string.auto_tunnel_battery, R.string.auto_tunnel_fix) { requestUnlimitedBattery(context) }
        }

        StatusCard(config, state, profiles, onEnable = ::enable, onTrust = { name, trust ->
            update { it.copy(trustedNetworks = if (trust) it.trustedNetworks + name else it.trustedNetworks - name) }
        })

        fun profileName(id: Long): String? = profiles.firstOrNull { it.id == id }?.name
        val defaultName = profileName(config.defaultProfileId) ?: profiles.firstOrNull()?.name
        val noProfile = stringResource(R.string.auto_tunnel_no_profile)

        @Composable
        fun networkSummary(on: Boolean, profileId: Long): String {
            if (!on) return stringResource(R.string.auto_tunnel_stays_off)
            return stringResource(R.string.auto_tunnel_on_with, profileName(profileId) ?: defaultName ?: noProfile)
        }

        Group(R.string.auto_tunnel_networks) {
            val trusted = config.trustedNetworks.size
            val wifiSummary = networkSummary(config.onWifi, config.wifiProfileId) + "\n" +
                pluralStringResource(R.plurals.auto_tunnel_trusted_count, trusted, trusted)
            NetworkRow(
                title = stringResource(R.string.auto_tunnel_wifi),
                description = wifiSummary,
                icon = Icons.Outlined.Wifi,
                checked = config.onWifi,
                onToggle = { value -> update { it.copy(onWifi = value) } },
            ) { navController.navigate("settings/auto_tunnel/wifi") }

            val mobileTitle = stringResource(R.string.auto_tunnel_mobile_profile)
            NetworkRow(
                title = stringResource(R.string.auto_tunnel_mobile),
                description = networkSummary(config.onMobile, config.mobileProfileId),
                icon = Icons.Outlined.SignalCellularAlt,
                checked = config.onMobile,
                onToggle = { value -> update { it.copy(onMobile = value) } },
            ) { picker = ProfilePicker(mobileTitle, config.mobileProfileId) { id -> update { it.copy(mobileProfileId = id) } } }

            val ethernetTitle = stringResource(R.string.auto_tunnel_ethernet_profile)
            NetworkRow(
                title = stringResource(R.string.auto_tunnel_ethernet),
                description = networkSummary(config.onEthernet, config.ethernetProfileId),
                icon = Icons.Outlined.SettingsEthernet,
                checked = config.onEthernet,
                onToggle = { value -> update { it.copy(onEthernet = value) } },
            ) { picker = ProfilePicker(ethernetTitle, config.ethernetProfileId) { id -> update { it.copy(ethernetProfileId = id) } } }

            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            val defaultTitle = stringResource(R.string.auto_tunnel_default_profile)
            SettingRow(title = defaultTitle, description = defaultName ?: noProfile, onClick = {
                picker = ProfilePicker(defaultTitle, config.defaultProfileId) { id -> update { it.copy(defaultProfileId = id) } }
            })
        }

        Group(R.string.auto_tunnel_behaviour) {
            SwitchRow(
                R.string.auto_tunnel_stop_no_network,
                config.stopOnNoNetwork,
                R.string.auto_tunnel_stop_no_network_description,
                Icons.Outlined.PublicOff,
            ) { value -> update { it.copy(stopOnNoNetwork = value) } }
            SwitchRow(
                R.string.auto_tunnel_other_vpn,
                config.respectOtherVpn,
                R.string.auto_tunnel_other_vpn_description,
                Icons.Outlined.VpnLock,
            ) { value -> update { it.copy(respectOtherVpn = value) } }
            SwitchRow(
                R.string.auto_tunnel_android_auto,
                config.delayOnAndroidAuto,
                R.string.auto_tunnel_android_auto_description,
                Icons.Outlined.DirectionsCar,
            ) { value -> update { it.copy(delayOnAndroidAuto = value) } }
            SwitchRow(R.string.auto_tunnel_start_on_boot, config.startOnBoot, icon = Icons.Outlined.RestartAlt) { value ->
                update { it.copy(startOnBoot = value) }
            }
        }

        Text(
            stringResource(R.string.auto_tunnel_always_on_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
        )

        picker?.let { current ->
            ChoiceDialog(
                title = current.title,
                choices = listOf(Choice(NO_PROFILE, stringResource(R.string.auto_tunnel_use_default))) +
                    profiles.map { Choice(it.id, it.name) },
                selected = current.selected,
                onSelect = current.save,
                onDismiss = { picker = null },
            )
        }
    }
}

/** The main switch, the network in use and what auto-tunnel did about it. */
@Composable
private fun StatusCard(
    config: AutoTunnelConfig,
    state: Pair<NetworkSnapshot, Decision>?,
    profiles: List<Profile>,
    onEnable: (Boolean) -> Unit,
    onTrust: (String, Boolean) -> Unit,
) {
    Group {
        SwitchRow(
            R.string.auto_tunnel,
            config.enabled,
            if (config.enabled) R.string.auto_tunnel_running else R.string.auto_tunnel_description,
        ) { onEnable(it) }
        val (network, decision) = state ?: return@Group
        if (!config.enabled) return@Group
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))

        val wifi = network.type == NetworkType.WIFI
        val type = stringResource(
            when (network.type) {
                NetworkType.WIFI -> R.string.auto_tunnel_wifi
                NetworkType.MOBILE -> R.string.auto_tunnel_mobile
                NetworkType.ETHERNET -> R.string.auto_tunnel_ethernet
                NetworkType.NONE -> R.string.auto_tunnel_no_network
            },
        )
        val name = if (wifi) network.ssid ?: stringResource(R.string.auto_tunnel_wifi_unknown) else type
        val action = when (val action = decision.action) {
            is TunnelAction.Start -> stringResource(
                R.string.auto_tunnel_verdict_on,
                profiles.firstOrNull { it.id == action.profileId }?.name.orEmpty(),
            )
            TunnelAction.Stop -> stringResource(R.string.auto_tunnel_verdict_off)
            TunnelAction.Keep -> stringResource(R.string.auto_tunnel_verdict_keep)
        }
        SettingRow(
            title = name,
            description = listOfNotNull(type.takeIf { wifi }, network.bssid).joinToString(" · ").ifEmpty { null },
            icon = when (network.type) {
                NetworkType.WIFI -> Icons.Outlined.Wifi
                NetworkType.MOBILE -> Icons.Outlined.SignalCellularAlt
                NetworkType.ETHERNET -> Icons.Outlined.SettingsEthernet
                NetworkType.NONE -> Icons.Outlined.WifiOff
            },
        )
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Text(action, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(reasonName(decision.reason)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val ssid = network.ssid
            if (wifi && ssid != null) {
                // Only an entry added as it is can be taken out again from here.
                val listed = ssid in config.trustedNetworks
                if (listed || decision.reason != Reason.TRUSTED_WIFI) {
                    FilledTonalButton(onClick = { onTrust(ssid, !listed) }, modifier = Modifier.padding(top = 8.dp)) {
                        Text(stringResource(if (listed) R.string.auto_tunnel_untrust else R.string.auto_tunnel_trust))
                    }
                }
            }
        }
    }
}

private fun reasonName(reason: Reason): Int = when (reason) {
    Reason.OTHER_VPN -> R.string.auto_tunnel_reason_other_vpn
    Reason.NO_NETWORK -> R.string.auto_tunnel_no_network
    Reason.NETWORK_TYPE_OFF -> R.string.auto_tunnel_reason_type_off
    Reason.NETWORK_TYPE_PROFILE -> R.string.auto_tunnel_reason_type
    Reason.CAPTIVE_PORTAL -> R.string.auto_tunnel_reason_captive
    Reason.TRUSTED_WIFI -> R.string.auto_tunnel_reason_trusted
    Reason.BSSID_EXACT, Reason.BSSID_WILDCARD -> R.string.auto_tunnel_reason_bssid
    Reason.NAME_EXACT, Reason.NAME_WILDCARD -> R.string.auto_tunnel_reason_name
    Reason.NO_PROFILE_AVAILABLE -> R.string.auto_tunnel_no_profile
}

/** The row opens the details; the switch beside it turns the tunnel on or off for that network type. */
@Composable
private fun NetworkRow(
    title: String,
    description: String,
    icon: ImageVector,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    SettingRow(
        title = title,
        description = description,
        icon = icon,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VerticalDivider(Modifier.height(32.dp).padding(end = 12.dp))
                Switch(checked = checked, onCheckedChange = onToggle)
            }
        },
        onClick = onClick,
    )
}

private fun ignoresBatteryOptimizations(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
    (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife", "InlinedApi")
private fun requestUnlimitedBattery(context: Context) {
    context.startActivity(
        Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
    )
}
