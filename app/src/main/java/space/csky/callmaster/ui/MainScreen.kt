package space.csky.callmaster.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import space.csky.callmaster.R
import space.csky.callmaster.data.Prefs
import space.csky.callmaster.data.ServiceState
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.net.OpencodeClient
import space.csky.callmaster.service.ConnectionService
import space.csky.callmaster.util.formatDuration
import space.csky.callmaster.util.formatLogTime
import java.time.Instant

private val DURATIONS = listOf(15, 30, 60, 120, 0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(store: SettingsStore, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by ServiceState.state.collectAsStateWithLifecycle()
    val events by ServiceState.log.collectAsStateWithLifecycle()
    val endpoint by store.activeEndpoint.collectAsStateWithLifecycle(initialValue = null)
    val prefs by store.prefs.collectAsStateWithLifecycle(initialValue = Prefs())

    var durationChoice by rememberSaveable { mutableIntStateOf(-1) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var detail by remember { mutableStateOf<ServiceState.LogEntry?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = SystemClock.elapsedRealtime()
        }
    }

    val duration = if (durationChoice >= 0) durationChoice else prefs.defaultDurationMin
    val running = state.phase != ServiceState.Phase.IDLE

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.btn_settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusCard(state = state, now = now, configuredLabel = endpoint?.label)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DURATIONS.forEach { minutes ->
                    FilterChip(
                        selected = duration == minutes,
                        onClick = { durationChoice = minutes },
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

            if (running) {
                Button(
                    onClick = { ConnectionService.stop(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.main_stop))
                }
            } else {
                Button(
                    onClick = { ConnectionService.start(context, duration) },
                    enabled = endpoint != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (duration <= 0) {
                            stringResource(R.string.main_start_forever)
                        } else {
                            stringResource(R.string.main_start, duration)
                        },
                    )
                }
            }

            FilledTonalButton(
                onClick = {
                    val target = endpoint ?: return@FilledTonalButton
                    scope.launch {
                        if (!openWebUi(context, target)) {
                            snackbar.showSnackbar(context.getString(R.string.web_open_failed))
                        }
                    }
                },
                enabled = endpoint != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_open_web))
            }

            Text(stringResource(R.string.log_title), style = MaterialTheme.typography.titleMedium)

            if (events.isEmpty()) {
                Text(
                    stringResource(R.string.log_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(events) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { detail = entry },
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                formatLogTime(entry.at),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (entry.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    entry.type,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Text(
                stringResource(R.string.main_idle_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    detail?.let { entry ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(entry.type) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        formatLogTime(entry.at),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(entry.summary, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                val target = endpoint
                TextButton(onClick = {
                    detail = null
                    if (target != null) {
                        scope.launch {
                            if (!openWebUi(context, target)) {
                                snackbar.showSnackbar(context.getString(R.string.web_open_failed))
                            }
                        }
                    }
                }) {
                    Text(stringResource(R.string.btn_open_web))
                }
            },
            dismissButton = {
                TextButton(onClick = { detail = null }) {
                    Text(stringResource(R.string.common_close))
                }
            },
        )
    }
}

@Composable
private fun StatusCard(state: ServiceState.State, now: Long, configuredLabel: String?) {
    val context = LocalContext.current
    val dotColor = when {
        state.phase == ServiceState.Phase.IDLE -> MaterialTheme.colorScheme.outline
        state.connected -> Color(0xFF3DBA6A)
        else -> Color(0xFFE0A93B)
    }
    val phaseText = when (state.phase) {
        ServiceState.Phase.IDLE -> stringResource(R.string.main_status_idle)
        ServiceState.Phase.CONNECTING -> stringResource(R.string.main_status_connecting)
        ServiceState.Phase.LISTENING -> stringResource(R.string.main_status_listening)
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(dotColor, CircleShape),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(phaseText, style = MaterialTheme.typography.titleMedium)
                if (state.connected) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.main_connected),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                (state.endpointLabel ?: configuredLabel)?.let { stringResource(R.string.main_endpoint, it) }
                    ?: stringResource(R.string.main_no_endpoint),
                style = MaterialTheme.typography.bodyMedium,
            )
            val activeUntil = state.activeUntil
            if (state.phase != ServiceState.Phase.IDLE && activeUntil != null) {
                val remaining = (activeUntil - now).coerceAtLeast(0L)
                Text(
                    stringResource(R.string.main_remaining, formatDuration(context, remaining)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!state.error.isNullOrBlank()) {
                Text(
                    state.error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (state.phase == ServiceState.Phase.IDLE && !state.stopReason.isNullOrBlank()) {
                Text(
                    state.stopReason.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!state.serverVersion.isNullOrBlank()) {
                Text(
                    "opencode ${state.serverVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
