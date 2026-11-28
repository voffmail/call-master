package space.csky.callmaster.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import space.csky.callmaster.data.SettingsStore

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    var screen by rememberSaveable { mutableStateOf("main") }
    val endpoints by store.endpoints.collectAsStateWithLifecycle(initialValue = null)
    val list = endpoints

    LaunchedEffect(list?.isEmpty()) {
        if (list?.isEmpty() == true) screen = "main"
    }

    BackHandler(enabled = screen == "settings") { screen = "main" }

    when {
        list == null -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        list.isEmpty() -> OnboardingScreen(store)

        screen == "settings" -> SettingsScreen(store) { screen = "main" }

        else -> MainScreen(store) { screen = "settings" }
    }
}
