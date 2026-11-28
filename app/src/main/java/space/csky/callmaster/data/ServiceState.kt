package space.csky.callmaster.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

object ServiceState {
    enum class Phase { IDLE, CONNECTING, LISTENING }

    data class State(
        val phase: Phase = Phase.IDLE,
        val connected: Boolean = false,
        val endpointLabel: String? = null,
        val serverVersion: String? = null,
        val activeUntil: Long? = null,
        val error: String? = null,
        val stopReason: String? = null,
    )

    data class LogEntry(
        val at: Long,
        val type: String,
        val summary: String,
        val error: Boolean = false,
    )

    val state = MutableStateFlow(State())
    val log = MutableStateFlow<List<LogEntry>>(emptyList())

    fun update(block: (State) -> State) = state.update(block)

    fun addLog(type: String, summary: String, error: Boolean = false) {
        val entry = LogEntry(System.currentTimeMillis(), type, summary, error)
        log.update { current -> (listOf(entry) + current).take(200) }
    }

    fun reset(phase: Phase = Phase.IDLE) {
        state.value = State(phase = phase)
    }
}
