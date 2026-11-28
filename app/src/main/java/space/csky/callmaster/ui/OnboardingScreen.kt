package space.csky.callmaster.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.csky.callmaster.R
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.discovery.LanScanner

@Composable
fun OnboardingScreen(store: SettingsStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var scanning by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<LanScanner.Candidate>?>(null) }
    var tokenTarget by remember { mutableStateOf<LanScanner.Candidate?>(null) }
    var showManual by remember { mutableStateOf(false) }

    val launchQr = rememberQrLauncher { content ->
        scope.launch {
            busy = true
            val error = addFromPairingText(context, store, content)
            busy = false
            if (error != null) snackbar.showSnackbar(error)
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.onboarding_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Card {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(R.string.onboarding_step1), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.onboarding_step2), style = MaterialTheme.typography.bodyMedium)
                }
            }

            Button(
                onClick = launchQr,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_scan_qr))
            }

            OutlinedButton(
                onClick = {
                    scanning = true
                    scope.launch {
                        val found = runCatching { LanScanner.scan(4096) }.getOrDefault(emptyList())
                        scanning = false
                        if (found.isEmpty()) {
                            snackbar.showSnackbar(context.getString(R.string.scan_empty))
                        } else {
                            candidates = found
                        }
                    }
                },
                enabled = !scanning && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.btn_find_server))
            }

            if (scanning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.scanning), style = MaterialTheme.typography.bodySmall)
                }
            }

            TextButton(onClick = { showManual = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_manual))
            }

            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.checking), style = MaterialTheme.typography.bodySmall)
            }

            Text(
                stringResource(R.string.main_idle_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    candidates?.let { list ->
        AlertDialog(
            onDismissRequest = { candidates = null },
            title = { Text(stringResource(R.string.server_pick_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.scan_found, list.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    list.forEach { candidate ->
                        TextButton(
                            onClick = {
                                tokenTarget = candidate
                                candidates = null
                            },
                        ) {
                            Text(candidate.authority)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { candidates = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    tokenTarget?.let { target ->
        ManualEndpointDialog(
            initialHost = target.host,
            initialPort = target.port,
            onDismiss = { tokenTarget = null },
            onConfirm = { host, port, token ->
                tokenTarget = null
                scope.launch {
                    busy = true
                    val error = commitEndpoint(context, store, Endpoint.create(host, port, token, host))
                    busy = false
                    if (error != null) snackbar.showSnackbar(error)
                }
            },
        )
    }

    if (showManual) {
        ManualEndpointDialog(
            onDismiss = { showManual = false },
            onConfirm = { host, port, token ->
                showManual = false
                scope.launch {
                    busy = true
                    val error = commitEndpoint(context, store, Endpoint.create(host, port, token, host))
                    busy = false
                    if (error != null) snackbar.showSnackbar(error)
                }
            },
        )
    }
}
