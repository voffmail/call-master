package space.csky.callmaster

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import space.csky.callmaster.data.Endpoint
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.net.Pairing
import space.csky.callmaster.ui.AppRoot
import space.csky.callmaster.ui.theme.CallMasterTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CallMasterTheme {
                AppRoot()
            }
        }
        requestNotificationPermission()
        intent?.dataString?.let(::handleDeepLink)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.let(::handleDeepLink)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    private fun handleDeepLink(raw: String) {
        val pairingUrl = Pairing.extractPairingUrl(raw) ?: return
        lifecycleScope.launch {
            runCatching { Pairing.redeem(pairingUrl) }
                .onSuccess { redeemed ->
                    val endpoint = Endpoint.create(
                        host = redeemed.host,
                        port = redeemed.port,
                        token = redeemed.token,
                        name = redeemed.host,
                    )
                    val store = SettingsStore(this@MainActivity)
                    store.saveEndpoint(endpoint)
                    store.setActive(endpoint.id)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.server_ready, redeemed.host),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                .onFailure {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.pairing_failed),
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }
}
