package space.csky.callmaster

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import space.csky.callmaster.data.SettingsStore
import space.csky.callmaster.ui.openWebUi

/**
 * Invisible trampoline used by notification taps. It creates a fresh one-time pairing link
 * (so the browser receives an authenticated session cookie) and opens the opencode web UI.
 */
class OpenWebActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val store = SettingsStore(this@OpenWebActivity)
            val endpoint = runCatching { store.activeEndpointValue() }.getOrNull()
            if (endpoint == null) {
                Toast.makeText(
                    this@OpenWebActivity,
                    getString(R.string.main_no_endpoint),
                    Toast.LENGTH_SHORT,
                ).show()
                openApp()
                finish()
                return@launch
            }
            val opened = openWebUi(this@OpenWebActivity, endpoint)
            if (!opened) {
                Toast.makeText(
                    this@OpenWebActivity,
                    getString(R.string.web_open_failed),
                    Toast.LENGTH_SHORT,
                ).show()
                openApp()
            }
            finish()
        }
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }
}
