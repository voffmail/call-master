package space.csky.callmaster.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.journeyapps.barcodescanner.ScanOptions
import space.csky.callmaster.R
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.net.OpencodeClient
import space.csky.callmaster.net.OpencodeException
import space.csky.callmaster.net.Pairing

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!title.isNullOrBlank()) {
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun rememberQrLauncher(onResult: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotBlank() }?.let(onResult)
    }
    return {
        launcher.launch(
            ScanOptions().apply {
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setPrompt("")
                setBeepEnabled(false)
                setOrientationLocked(false)
            },
        )
    }
}

suspend fun addFromPairingText(
    context: Context,
    store: SettingsStore,
    content: String,
): String? {
    val pairingUrl = Pairing.extractPairingUrl(content)
        ?: return context.getString(R.string.pairing_bad_qr)
    return try {
        val redeemed = Pairing.redeem(pairingUrl)
        commitEndpoint(
            context,
            store,
            Endpoint.create(redeemed.host, redeemed.port, redeemed.token, redeemed.host),
        )
    } catch (e: OpencodeException) {
        context.getString(R.string.pairing_failed)
    } catch (e: Exception) {
        context.getString(R.string.pairing_failed)
    }
}

/**
 * Saves the endpoint first so the user does not lose it, then verifies it and returns a
 * human-readable error (or null when everything works).
 */
suspend fun commitEndpoint(
    context: Context,
    store: SettingsStore,
    endpoint: Endpoint,
): String? {
    store.saveEndpoint(endpoint)
    store.setActive(endpoint.id)
    return try {
        val info = OpencodeClient(endpoint.baseUrl, endpoint.token).info()
        if (endpoint.name.isBlank() && info.hostname.isNotBlank()) {
            store.saveEndpoint(endpoint.copy(name = info.hostname))
        }
        null
    } catch (e: OpencodeException) {
        when (e.kind) {
            OpencodeException.Kind.AUTH -> context.getString(R.string.err_auth)
            OpencodeException.Kind.NETWORK -> context.getString(R.string.err_network)
            else -> e.message ?: context.getString(R.string.err_unknown)
        }
    } catch (e: Exception) {
        context.getString(R.string.err_network)
    }
}

/**
 * Opens the opencode web UI with an authenticated browser session. A fresh one-time pairing
 * code is exchanged for a cookie, so the user never has to type the server password.
 */
suspend fun openWebUi(context: Context, endpoint: Endpoint): Boolean {
    val url = withContext(Dispatchers.IO) {
        runCatching {
            val code = OpencodeClient(endpoint.baseUrl, endpoint.token).createPairCode()
            if (code != null) "${endpoint.baseUrl}/auth/connect/$code" else endpoint.baseUrl
        }.getOrDefault(endpoint.baseUrl)
    }
    return runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
}

@Composable
fun ManualEndpointDialog(
    initialHost: String = "",
    initialPort: Int = 4096,
    onDismiss: () -> Unit,
    onConfirm: (host: String, port: Int, token: String) -> Unit,
) {
    val context = LocalContext.current
    var host by remember { mutableStateOf(initialHost) }
    var port by remember { mutableStateOf(initialPort.toString()) }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringResource(R.string.field_host)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    label = { Text(stringResource(R.string.field_port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.field_token)) },
                    singleLine = true,
                )
                Text(
                    stringResource(R.string.manual_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (error != null) {
                    Text(
                        error.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedPort = port.trim().toIntOrNull()
                error = when {
                    host.isBlank() -> context.getString(R.string.err_host)
                    parsedPort == null || parsedPort !in 1..65535 -> context.getString(R.string.err_port)
                    token.isBlank() -> context.getString(R.string.err_token)
                    else -> null
                }
                if (error == null) {
                    onConfirm(host.trim(), parsedPort ?: 4096, token.trim())
                }
            }) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
