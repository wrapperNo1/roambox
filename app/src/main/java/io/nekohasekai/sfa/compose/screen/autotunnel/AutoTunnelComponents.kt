package io.nekohasekai.sfa.compose.screen.autotunnel

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavController
import io.nekohasekai.sfa.R
import io.nekohasekai.sfa.autotunnel.AutoTunnel
import io.nekohasekai.sfa.autotunnel.DetectionIssue
import io.nekohasekai.sfa.compose.topbar.LocalScaffoldPadding
import io.nekohasekai.sfa.compose.topbar.OverrideTopBar
import io.nekohasekai.sfa.database.Profile
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.vendor.PackageQueryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The profiles, or null until they and the stored settings are loaded. */
@Composable
internal fun rememberProfiles(): List<Profile>? {
    var profiles by remember { mutableStateOf<List<Profile>?>(null) }
    LaunchedEffect(Unit) {
        profiles = withContext(Dispatchers.IO) {
            AutoTunnel.load()
            ProfileManager.list()
        }
    }
    return profiles
}

/** Changes every time the screen comes back, to re-read what the system settings may have changed. */
@Composable
internal fun rememberResumeCount(): Int {
    var count by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { count++ }
    return count
}

/** A scrolling page with a title bar and a back button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Page(title: Int, navController: NavController, content: @Composable ColumnScope.() -> Unit) {
    OverrideTopBar {
        TopAppBar(
            title = { Text(stringResource(title)) },
            navigationIcon = {
                IconButton(onClick = { navController.navigateUp() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.content_description_back))
                }
            },
        )
    }
    val padding = LocalScaffoldPadding.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        content = content,
    )
}

/** A titled card, matching the groups on the Settings screen. */
@Composable
internal fun Group(title: Int? = null, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 32.dp, top = 12.dp),
        )
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        content = content,
    )
}

@Composable
internal fun SettingRow(
    title: String,
    description: String? = null,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = description?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, null, tint = MaterialTheme.colorScheme.primary) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
internal fun SwitchRow(
    title: Int,
    checked: Boolean,
    description: Int? = null,
    icon: ImageVector? = null,
    onChange: (Boolean) -> Unit,
) {
    SettingRow(
        title = stringResource(title),
        description = description?.let { stringResource(it) },
        icon = icon,
        trailing = { Switch(checked = checked, onCheckedChange = onChange) },
        onClick = { onChange(!checked) },
    )
}

@Composable
internal fun Notice(message: Int, action: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.Warning, null)
                Text(stringResource(message), style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = onClick, modifier = Modifier.align(Alignment.End)) { Text(stringResource(action)) }
        }
    }
}

/** A warning with a button that leads to the fix. */
@Composable
internal fun DetectionNotice(issue: DetectionIssue?, onFixed: () -> Unit) {
    if (issue == null) return
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onFixed() }
    Notice(issue.message, R.string.auto_tunnel_fix) {
        when (issue) {
            DetectionIssue.LOCATION_PERMISSION -> permission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            // Android only grants this one from the app's settings page.
            DetectionIssue.BACKGROUND_LOCATION -> context.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            )
            DetectionIssue.LOCATION_OFF -> context.startActivity(Intent(AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS))
            DetectionIssue.SHIZUKU_UNAVAILABLE -> PackageQueryManager.requestShizukuPermission()
            DetectionIssue.ROOT_DENIED -> onFixed()
        }
    }
}

/** Entries as removable chips, with a field to add one and a shortcut for the current network. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RuleInput(label: Int, values: List<String>, current: String?, onChange: (List<String>) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    fun add(value: String) {
        val entry = value.trim()
        if (entry.isNotEmpty()) onChange((values + entry).distinct())
        text = ""
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (values.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEach { value ->
                    InputChip(
                        selected = false,
                        onClick = { onChange(values - value) },
                        label = { Text(value) },
                        trailingIcon = {
                            Icon(
                                Icons.Outlined.Close,
                                stringResource(R.string.auto_tunnel_remove, value),
                                Modifier.size(InputChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(stringResource(label)) },
            singleLine = true,
            // A password keyboard does not "correct" names or add spaces after dots. The text stays visible.
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add(text) }),
            trailingIcon = if (text.isBlank()) {
                null
            } else {
                { IconButton(onClick = { add(text) }) { Icon(Icons.Outlined.Add, stringResource(R.string.auto_tunnel_add)) } }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (current != null && current !in values) {
            AssistChip(
                onClick = { add(current) },
                label = { Text(stringResource(R.string.auto_tunnel_add_current, current)) },
                leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) },
            )
        }
    }
}

internal data class Choice<T>(val value: T, val label: String, val description: String? = null)

@Composable
internal fun <T> ChoiceDialog(
    title: String,
    choices: List<Choice<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices.forEach { choice ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(choice.value)
                                onDismiss()
                            }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(selected = choice.value == selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
                        Column {
                            Text(choice.label)
                            choice.description?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
