package io.nekohasekai.sfa.compose.screen.autotunnel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.autotunnel.AutoTunnel
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig
import io.nekohasekai.sfa.autotunnel.AutoTunnelConfig.Companion.NO_PROFILE
import io.nekohasekai.sfa.autotunnel.NetworkType
import io.nekohasekai.sfa.autotunnel.ProfileNetworks
import io.nekohasekai.sfa.autotunnel.WifiDetection
import io.nekohasekai.sfa.compose.topbar.LocalScaffoldPadding
import io.nekohasekai.sfa.compose.topbar.OverrideTopBar
import io.nekohasekai.sfa.database.Profile
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.ktx.hasPermission
import io.nekohasekai.sfa.vendor.PackageQueryManager

/** Which values of the current network a list accepts. */
private enum class Suggest { NONE, NAME, BSSID, BOTH }

/** A text list being edited: trusted names, or the names or BSSIDs of one profile. */
private data class ListEditor(
    val title: String,
    val values: List<String>,
    val suggest: Suggest,
    val save: (List<String>) -> Unit,
)

private data class ProfilePicker(val title: String, val selected: Long, val save: (Long) -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoTunnelScreen(navController: NavController) {
    OverrideTopBar {
        TopAppBar(
            title = { Text(stringResource(R.string.auto_tunnel)) },
            navigationIcon = {
                IconButton(onClick = { navController.navigateUp() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.content_description_back))
                }
            },
        )
    }

    val context = LocalContext.current
    var profiles by remember { mutableStateOf(emptyList<Profile>()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        profiles = withContext(Dispatchers.IO) { ProfileManager.list() }
        AutoTunnel.load()
        loaded = true
    }
    if (!loaded) return

    val config by AutoTunnel.config.collectAsState()
    val state by AutoTunnel.state.collectAsState()
    var editor by remember { mutableStateOf<ListEditor?>(null) }
    var picker by remember { mutableStateOf<ProfilePicker?>(null) }
    var detectionPicker by remember { mutableStateOf(false) }
    // Bumped to re-read the permissions after returning to the screen.
    var permissionCheck by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { permissionCheck++ }

    fun update(transform: (AutoTunnelConfig) -> AutoTunnelConfig) = AutoTunnel.update(transform)

    val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (VpnService.prepare(context) == null) AutoTunnel.setEnabled(context, true)
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permissionCheck++ }

    val needsLocation = config.detection == WifiDetection.DEFAULT || config.detection == WifiDetection.LEGACY
    val hasFine = remember(permissionCheck) { context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) }
    val hasBackground = remember(permissionCheck) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || context.hasPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    }

    fun profileName(id: Long, fallback: String): String = profiles.firstOrNull { it.id == id }?.name ?: fallback
    val notSet = stringResource(R.string.auto_tunnel_default_profile)
    val firstProfile = stringResource(R.string.auto_tunnel_first_profile)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                top = LocalScaffoldPadding.current.calculateTopPadding(),
                bottom = LocalScaffoldPadding.current.calculateBottomPadding() + 16.dp,
            ),
    ) {
        SwitchItem(R.string.auto_tunnel, config.enabled, R.string.auto_tunnel_description) { enabled ->
            val intent = if (enabled) VpnService.prepare(context) else null
            if (intent != null) vpnPermission.launch(intent) else AutoTunnel.setEnabled(context, enabled)
        }
        state?.let { (network, decision) ->
            val name = if (network.type == NetworkType.WIFI) network.ssid ?: stringResource(R.string.auto_tunnel_wifi_unknown) else network.type.name
            ListItem(
                headlineContent = { Text(stringResource(R.string.auto_tunnel_current)) },
                supportingContent = { Text("$name · ${decision.reason.name.lowercase().replace('_', ' ')}") },
            )
        }
        if (needsLocation && !hasFine) {
            ActionItem(R.string.auto_tunnel_location, R.string.auto_tunnel_location_description) {
                locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        } else if (needsLocation && !hasBackground) {
            ActionItem(R.string.auto_tunnel_background_location, R.string.auto_tunnel_location_description) {
                context.startActivity(
                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                )
            }
        }

        Header(R.string.auto_tunnel_networks)
        SwitchItem(R.string.auto_tunnel_on_wifi, config.onWifi) { value -> update { it.copy(onWifi = value) } }
        val wifiTitle = stringResource(R.string.auto_tunnel_wifi_profile)
        ValueItem(wifiTitle, profileName(config.wifiProfileId, notSet)) {
            picker = ProfilePicker(wifiTitle, config.wifiProfileId) { id -> update { it.copy(wifiProfileId = id) } }
        }
        SwitchItem(R.string.auto_tunnel_on_mobile, config.onMobile) { value -> update { it.copy(onMobile = value) } }
        val mobileTitle = stringResource(R.string.auto_tunnel_mobile_profile)
        ValueItem(mobileTitle, profileName(config.mobileProfileId, notSet)) {
            picker = ProfilePicker(mobileTitle, config.mobileProfileId) { id -> update { it.copy(mobileProfileId = id) } }
        }
        SwitchItem(R.string.auto_tunnel_on_ethernet, config.onEthernet) { value -> update { it.copy(onEthernet = value) } }
        val ethernetTitle = stringResource(R.string.auto_tunnel_ethernet_profile)
        ValueItem(ethernetTitle, profileName(config.ethernetProfileId, notSet)) {
            picker = ProfilePicker(ethernetTitle, config.ethernetProfileId) { id -> update { it.copy(ethernetProfileId = id) } }
        }
        val defaultTitle = stringResource(R.string.auto_tunnel_default_profile)
        ValueItem(defaultTitle, profileName(config.defaultProfileId, firstProfile)) {
            picker = ProfilePicker(defaultTitle, config.defaultProfileId) { id -> update { it.copy(defaultProfileId = id) } }
        }

        Header(R.string.auto_tunnel_wifi_rules)
        val trustedTitle = stringResource(R.string.auto_tunnel_trusted)
        ValueItem(trustedTitle, summary(config.trustedNetworks)) {
            editor = ListEditor(trustedTitle, config.trustedNetworks, Suggest.BOTH) { values -> update { it.copy(trustedNetworks = values) } }
        }
        SwitchItem(R.string.auto_tunnel_wildcards, config.useWildcards, R.string.auto_tunnel_wildcards_description) { value ->
            update { it.copy(useWildcards = value) }
        }
        profiles.forEach { profile ->
            val mapping = config.mappings.firstOrNull { it.profileId == profile.id } ?: ProfileNetworks(profile.id)

            fun save(changed: ProfileNetworks) = update { current ->
                current.copy(mappings = current.mappings.filterNot { it.profileId == profile.id } + changed)
            }
            val namesTitle = stringResource(R.string.auto_tunnel_mapped_names, profile.name)
            ValueItem(namesTitle, summary(mapping.names)) {
                editor = ListEditor(namesTitle, mapping.names, Suggest.NAME) { save(mapping.copy(names = it)) }
            }
            val bssidTitle = stringResource(R.string.auto_tunnel_mapped_bssids, profile.name)
            ValueItem(bssidTitle, summary(mapping.bssids)) {
                editor = ListEditor(bssidTitle, mapping.bssids, Suggest.BSSID) { save(mapping.copy(bssids = it)) }
            }
        }

        Header(R.string.auto_tunnel_more)
        SwitchItem(R.string.auto_tunnel_stop_no_network, config.stopOnNoNetwork) { value -> update { it.copy(stopOnNoNetwork = value) } }
        SwitchItem(R.string.auto_tunnel_stop_captive, config.stopOnCaptivePortal) { value -> update { it.copy(stopOnCaptivePortal = value) } }
        SwitchItem(R.string.auto_tunnel_unusable_wifi, config.unusableWifiAsMobile, R.string.auto_tunnel_unusable_wifi_description) { value ->
            update { it.copy(unusableWifiAsMobile = value) }
        }
        val delayTitle = stringResource(R.string.auto_tunnel_stop_delay)
        ValueItem(delayTitle, stringResource(R.string.auto_tunnel_seconds, config.wifiStopDelaySeconds)) {
            editor = ListEditor(delayTitle, listOf(config.wifiStopDelaySeconds.toString()), Suggest.NONE) { values ->
                val seconds = values.firstOrNull()?.toIntOrNull()?.coerceIn(0, 600) ?: return@ListEditor
                update { it.copy(wifiStopDelaySeconds = seconds) }
            }
        }
        SwitchItem(R.string.auto_tunnel_android_auto, config.delayOnAndroidAuto) { value -> update { it.copy(delayOnAndroidAuto = value) } }
        SwitchItem(R.string.auto_tunnel_start_on_boot, config.startOnBoot) { value -> update { it.copy(startOnBoot = value) } }
        ValueItem(stringResource(R.string.auto_tunnel_detection), stringResource(detectionName(config.detection))) { detectionPicker = true }
        ListItem(supportingContent = { Text(stringResource(R.string.auto_tunnel_always_on_note)) }, headlineContent = {})
    }

    editor?.let { current ->
        ListEditorDialog(current, onDismiss = { editor = null })
    }
    picker?.let { current ->
        ChoiceDialog(
            title = current.title,
            choices = listOf(NO_PROFILE to "-") + profiles.map { it.id to it.name },
            selected = current.selected,
            onSelect = {
                current.save(it)
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
    if (detectionPicker) {
        ChoiceDialog(
            title = stringResource(R.string.auto_tunnel_detection),
            choices = WifiDetection.entries.map { it to stringResource(detectionName(it)) },
            selected = config.detection,
            onSelect = { method ->
                if (method == WifiDetection.SHIZUKU) PackageQueryManager.requestShizukuPermission()
                update { it.copy(detection = method) }
                detectionPicker = false
            },
            onDismiss = { detectionPicker = false },
        )
    }
}

private fun detectionName(method: WifiDetection): Int = when (method) {
    WifiDetection.DEFAULT -> R.string.auto_tunnel_detection_default
    WifiDetection.LEGACY -> R.string.auto_tunnel_detection_legacy
    WifiDetection.SHIZUKU -> R.string.auto_tunnel_detection_shizuku
    WifiDetection.ROOT -> R.string.auto_tunnel_detection_root
}

private fun summary(values: List<String>): String = values.joinToString(", ").ifEmpty { "-" }

@Composable
private fun Header(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchItem(title: Int, checked: Boolean, description: Int? = null, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = description?.let { { Text(stringResource(it)) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun ValueItem(title: String, value: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(value) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun ActionItem(title: Int, description: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title), color = MaterialTheme.colorScheme.error) },
        supportingContent = { Text(stringResource(description)) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** One entry per line. */
@Composable
private fun ListEditorDialog(editor: ListEditor, onDismiss: () -> Unit) {
    var text by remember(editor) { mutableStateOf(editor.values.joinToString("\n")) }
    val current = AutoTunnel.state.collectAsState().value?.first
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(editor.title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    supportingText = { Text(stringResource(R.string.auto_tunnel_one_per_line)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                listOfNotNull(
                    current?.ssid.takeIf { editor.suggest == Suggest.NAME || editor.suggest == Suggest.BOTH },
                    current?.bssid.takeIf { editor.suggest == Suggest.BSSID || editor.suggest == Suggest.BOTH },
                ).forEach { value ->
                    TextButton(onClick = { text = (text.lines() + value).filter { it.isNotBlank() }.joinToString("\n") }) {
                        Text(stringResource(R.string.auto_tunnel_add_current, value))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                editor.save(text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct())
                onDismiss()
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    choices: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { (value, label) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) },
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
