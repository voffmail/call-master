package space.csky.callmaster.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import space.csky.callmaster.BuildConfig
import space.csky.callmaster.R
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.Prefs
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.util.formatClock
import kotlin.math.roundToInt

private val DEFAULT_DURATIONS = listOf(15, 30, 60, 120, 0)
private val IDLE_OPTIONS = listOf(0, 5, 10, 15, 30)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(store: SettingsStore, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val prefs by store.prefs.collectAsStateWithLifecycle(initialValue = Prefs())
    val endpoints by store.endpoints.collectAsStateWithLifecycle(initialValue = emptyList())
    val active by store.activeEndpoint.collectAsStateWithLifecycle(initialValue = null)

    var showManual by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Endpoint?>(null) }

    val launchQr = rememberQrLauncher { content ->
        scope.launch {
            val error = addFromPairingText(context, store, content)
            if (error != null) snackbar.showSnackbar(error)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text(stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SectionCard(stringResource(R.string.settings_servers)) {
                    if (endpoints.isEmpty()) {
                        Text(
                            stringResource(R.string.settings_no_servers),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    endpoints.forEach { endpoint ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { store.setActive(endpoint.id) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = endpoint.id == active?.id,
                                onClick = { scope.launch { store.setActive(endpoint.id) } },
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    endpoint.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    endpoint.authority,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (endpoint.token.isBlank()) {
                                    Text(
                                        stringResource(R.string.settings_token_missing),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            IconButton(onClick = { deleteTarget = endpoint }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.common_delete),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = launchQr) {
                            Text(stringResource(R.string.settings_add_qr))
                        }
                        TextButton(onClick = { showManual = true }) {
                            Text(stringResource(R.string.settings_add_manual))
                        }
                    }
                    Text(
                        stringResource(R.string.settings_web_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item {
                SectionCard(stringResource(R.string.settings_monitoring)) {
                    Text(
                        stringResource(R.string.settings_default_duration),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DEFAULT_DURATIONS.forEach { minutes ->
                            FilterChip(
                                selected = prefs.defaultDurationMin == minutes,
                                onClick = { scope.launch { store.setDefaultDuration(minutes) } },
                                label = {
                                    Text(
                                        if (minutes == 0) {
                                            stringResource(R.string.settings_forever)
                                        } else {
                                            stringResource(R.string.settings_duration_min, minutes)
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.settings_idle_timeout),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IDLE_OPTIONS.forEach { minutes ->
                            FilterChip(
                                selected = prefs.idleTimeoutMin == minutes,
                                onClick = { scope.launch { store.setIdleTimeout(minutes) } },
                                label = {
                                    Text(
                                        if (minutes == 0) {
                                            stringResource(R.string.settings_idle_off)
                                        } else {
                                            stringResource(R.string.settings_duration_min, minutes)
                                        },
                                    )
                                },
                            )
                        }
                    }
                    SwitchRow(
                        title = stringResource(R.string.settings_extend_on_event),
                        checked = prefs.extendOnEvent,
                        onCheckedChange = { scope.launch { store.setExtendOnEvent(it) } },
                    )
                }
            }

            item {
                SectionCard(stringResource(R.string.settings_notifications)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_only_screen_off),
                        checked = prefs.onlyScreenOff,
                        onCheckedChange = { scope.launch { store.setOnlyScreenOff(it) } },
                    )
                    SwitchRow(
                        title = stringResource(R.string.settings_hide_text),
                        checked = prefs.hideText,
                        onCheckedChange = { scope.launch { store.setHideText(it) } },
                    )
                    SwitchRow(
                        title = stringResource(R.string.settings_quiet_hours),
                        checked = prefs.quietEnabled,
                        onCheckedChange = { scope.launch { store.setQuietEnabled(it) } },
                    )
                    if (prefs.quietEnabled) {
                        TimeSlider(
                            label = stringResource(R.string.settings_quiet_from),
                            value = prefs.quietFrom,
                            onChange = { scope.launch { store.setQuietFrom(it) } },
                        )
                        TimeSlider(
                            label = stringResource(R.string.settings_quiet_to),
                            value = prefs.quietTo,
                            onChange = { scope.launch { store.setQuietTo(it) } },
                        )
                    }
                }
            }

            item {
                SectionCard(stringResource(R.string.settings_about)) {
                    Text(
                        stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        stringResource(R.string.settings_about_text),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.settings_battery_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) {
                        Text(stringResource(R.string.settings_battery_button))
                    }
                }
            }
        }
    }

    if (showManual) {
        ManualEndpointDialog(
            onDismiss = { showManual = false },
            onConfirm = { host, port, token ->
                showManual = false
                scope.launch {
                    val error = commitEndpoint(context, store, Endpoint.create(host, port, token, host))
                    if (error != null) snackbar.showSnackbar(error)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.settings_delete_server_title)) },
            text = { Text(stringResource(R.string.settings_delete_server_text, target.label)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { store.removeEndpoint(target.id) }
                    deleteTarget = null
                }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun TimeSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value.toFloat().coerceIn(0f, 1425f)) }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                formatClock(local.roundToInt()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local.roundToInt()) },
            valueRange = 0f..1425f,
            steps = 94,
        )
    }
}
