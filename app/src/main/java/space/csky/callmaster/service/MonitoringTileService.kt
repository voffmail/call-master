package space.csky.callmaster.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import space.csky.callmaster.R
import space.csky.callmaster.data.Prefs
import space.csky.callmaster.data.ServiceState
import space.csky.callmaster.data.SettingsStore

class MonitoringTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
        observeJob?.cancel()
        observeJob = scope.launch {
            ServiceState.state.collect { updateTile() }
        }
    }

    override fun onStopListening() {
        observeJob?.cancel()
        observeJob = null
        super.onStopListening()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val running = ServiceState.state.value.phase != ServiceState.Phase.IDLE
        if (running) {
            ConnectionService.stop(this)
            updateTile()
        } else {
            scope.launch {
                val prefs = runCatching { SettingsStore(this@MonitoringTileService).prefsValue() }
                    .getOrDefault(Prefs())
                ConnectionService.start(this@MonitoringTileService, prefs.defaultDurationMin)
                updateTile()
            }
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val running = ServiceState.state.value.phase != ServiceState.Phase.IDLE
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_notify)
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = getString(
                if (running) R.string.main_status_listening else R.string.main_status_idle,
            )
        }
        tile.updateTile()
    }
}
