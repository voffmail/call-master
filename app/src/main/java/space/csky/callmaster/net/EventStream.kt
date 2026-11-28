package space.csky.callmaster.net

import kotlinx.coroutines.delay
import okhttp3.Call
import org.json.JSONObject

/**
 * Long-lived SSE subscription with automatic reconnect. Filtering happens on the server via
 * repeated `types` query parameters, so the phone only receives events it cares about.
 */
class EventStream(
    private val client: OpencodeClient,
    private val types: List<String>,
) {
    @Volatile
    private var call: Call? = null

    @Volatile
    private var closed = false

    fun cancel() {
        closed = true
        call?.cancel()
    }

    suspend fun run(
        onOpen: () -> Unit,
        onFrame: (SseFrame) -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        var attempt = 0
        while (!closed) {
            try {
                val request = client.eventRequest(types)
                val current = client.sseClient().newCall(request)
                call = current
                current.execute().use { response ->
                    if (response.code == 401) {
                        throw OpencodeException(OpencodeException.Kind.AUTH, "Unauthorized")
                    }
                    if (!response.isSuccessful) {
                        throw OpencodeException(OpencodeException.Kind.HTTP, "HTTP ${response.code}")
                    }
                    attempt = 0
                    onOpen()
                    val source = response.body?.source() ?: return@use
                    val parser = SseParser()
                    while (!closed) {
                        val line = source.readUtf8Line() ?: break
                        for (raw in parser.push(line + "\n")) {
                            val data = runCatching { JSONObject(raw.data) }.getOrNull() ?: continue
                            val type = raw.event ?: data.optString("type")
                            onFrame(SseFrame(type, data))
                        }
                    }
                }
            } catch (e: Throwable) {
                if (closed) break
                if (e is OpencodeException && e.kind == OpencodeException.Kind.AUTH) throw e
                onFailure(e)
                attempt++
            } finally {
                call = null
            }
            if (closed) break
            delay(backoffMs(attempt))
        }
    }

    companion object {
        fun backoffMs(attempt: Int): Long {
            if (attempt <= 0) return 1_000L
            val step = (attempt - 1).coerceIn(0, 5)
            return (1_000L shl step).coerceAtMost(30_000L)
        }
    }
}
