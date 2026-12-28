package io.nekohasekai.sfa.compose.screen.autotunnel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.autotunnel.AutoTunnel
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig.Companion.NO_PROFILE
import io.nekohasekai.sfa.autotunnel.DetectionIssue
import io.nekohasekai.sfa.autotunnel.ProfileNetworks
import io.nekohasekai.sfa.autotunnel.WifiDetection
import io.nekohasekai.sfa.autotunnel.WifiPattern
import io.nekohasekai.sfa.vendor.PackageQueryManager

private val STOP_DELAYS = listOf(0, 5, 10, 30, 60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoTunnelWifiScreen(navController: NavController) {
    Page(R.string.auto_tunnel_wifi_rules, navController) {
        val profiles = rememberProfiles() ?: return@Page
        val context = LocalContext.current
        val config by AutoTunnel.config.collectAsState()
        val state by AutoTunnel.state.collectAsState()
        val network = state?.first
        var recheck by remember { mutableStateOf(0) }
        val resumed = rememberResumeCount()
        val issue = remember(resumed, recheck, config.detection, state) { DetectionIssue.check(context, config.detection) }
        var profilePicker by remember { mutableStateOf(false) }
        var detectionPicker by remember { mutableStateOf(false) }

        fun update(transform: (AutoTunnelConfig) -> AutoTunnelConfig) = AutoTunnel.update(transform)

        DetectionNotice(issue) { recheck++ }

        val (bssids, names) = config.trustedNetworks.partition(WifiPattern::looksLikeBssid)
        Group(R.string.auto_tunnel_trusted) {
            Hint(R.string.auto_tunnel_trusted_description)
            key("names") {
                RuleInput(R.string.auto_tunnel_name, names, network?.ssid) { values -> update { it.copy(trustedNetworks = values + bssids) } }
            }
            key("bssids") {
                RuleInput(R.string.auto_tunnel_bssid, bssids, network?.bssid) { values -> update { it.copy(trustedNetworks = names + values) } }
            }
        }

        Group(R.string.auto_tunnel_profiles) {
            val wifiName = profiles.firstOrNull { it.id == config.wifiProfileId }?.name
            SettingRow(
                title = stringResource(R.string.auto_tunnel_wifi_profile),
                description = wifiName ?: stringResource(R.string.auto_tunnel_use_default),
                onClick = { profilePicker = true },
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            Hint(R.string.auto_tunnel_mapping_description)
            profiles.forEach { profile ->
                key(profile.id) {
                    val mapping = config.mappings.firstOrNull { it.profileId == profile.id } ?: ProfileNetworks(profile.id)
                    var expanded by rememberSaveable { mutableStateOf(false) }

                    fun save(changed: ProfileNetworks) = update { current ->
                        current.copy(mappings = current.mappings.filterNot { it.profileId == profile.id } + changed)
                    }
                    val count = mapping.names.size + mapping.bssids.size
                    SettingRow(
                        title = profile.name,
                        description = pluralStringResource(R.plurals.auto_tunnel_rule_count, count, count),
                        trailing = { Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null) },
                        onClick = { expanded = !expanded },
                    )
                    if (expanded) {
                        key("names") {
                            RuleInput(R.string.auto_tunnel_name, mapping.names, network?.ssid) { save(mapping.copy(names = it)) }
                        }
                        key("bssids") {
                            RuleInput(R.string.auto_tunnel_bssid, mapping.bssids, network?.bssid) { save(mapping.copy(bssids = it)) }
                        }
                    }
                }
            }
        }

        Group(R.string.auto_tunnel_more) {
            SwitchRow(R.string.auto_tunnel_wildcards, config.useWildcards, R.string.auto_tunnel_wildcards_description) { value ->
                update { it.copy(useWildcards = value) }
            }
            SwitchRow(R.string.auto_tunnel_stop_captive, config.stopOnCaptivePortal, R.string.auto_tunnel_stop_captive_description) { value ->
                update { it.copy(stopOnCaptivePortal = value) }
            }
            SwitchRow(R.string.auto_tunnel_unusable_wifi, config.unusableWifiAsMobile, R.string.auto_tunnel_unusable_wifi_description) { value ->
                update { it.copy(unusableWifiAsMobile = value) }
            }
            SettingRow(
                title = stringResource(R.string.auto_tunnel_stop_delay),
                description = stringResource(R.string.auto_tunnel_stop_delay_description),
            )
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (STOP_DELAYS + config.wifiStopDelaySeconds).distinct().sorted().forEach { seconds ->
                    FilterChip(
                        selected = seconds == config.wifiStopDelaySeconds,
                        onClick = { update { it.copy(wifiStopDelaySeconds = seconds) } },
                        label = {
                            Text(
                                if (seconds == 0) {
                                    stringResource(R.string.auto_tunnel_delay_none)
                                } else {
                                    stringResource(R.string.auto_tunnel_seconds, seconds)
                                },
                            )
                        },
                    )
                }
            }
            SettingRow(
                title = stringResource(R.string.auto_tunnel_detection),
                description = stringResource(detectionName(config.detection)),
                onClick = { detectionPicker = true },
            )
        }

        if (profilePicker) {
            ChoiceDialog(
                title = stringResource(R.string.auto_tunnel_wifi_profile),
                choices = listOf(Choice(NO_PROFILE, stringResource(R.string.auto_tunnel_use_default))) +
                    profiles.map { Choice(it.id, it.name) },
                selected = config.wifiProfileId,
                onSelect = { id -> update { it.copy(wifiProfileId = id) } },
                onDismiss = { profilePicker = false },
            )
        }
        if (detectionPicker) {
            ChoiceDialog(
                title = stringResource(R.string.auto_tunnel_detection),
                choices = WifiDetection.entries.map {
                    Choice(it, stringResource(detectionName(it)), stringResource(detectionDescription(it)))
                },
                selected = config.detection,
                onSelect = { method ->
                    if (method == WifiDetection.SHIZUKU) PackageQueryManager.requestShizukuPermission()
                    update { it.copy(detection = method) }
                },
                onDismiss = { detectionPicker = false },
            )
        }
    }
}

@Composable
private fun Hint(text: Int) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun detectionName(method: WifiDetection): Int = when (method) {
    WifiDetection.DEFAULT -> R.string.auto_tunnel_detection_default
    WifiDetection.LEGACY -> R.string.auto_tunnel_detection_legacy
    WifiDetection.SHIZUKU -> R.string.auto_tunnel_detection_shizuku
    WifiDetection.ROOT -> R.string.auto_tunnel_detection_root
}

private fun detectionDescription(method: WifiDetection): Int = when (method) {
    WifiDetection.DEFAULT -> R.string.auto_tunnel_detection_default_description
    WifiDetection.LEGACY -> R.string.auto_tunnel_detection_legacy_description
    WifiDetection.SHIZUKU -> R.string.auto_tunnel_detection_shizuku_description
    WifiDetection.ROOT -> R.string.auto_tunnel_detection_root_description
}
