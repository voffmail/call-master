package space.csky.callmaster.net

import org.json.JSONObject

data class SseFrame(val type: String, val data: JSONObject)

data class ServerInfo(
    val version: String,
    val hostname: String,
    val urls: List<String>,
)

data class SessionSummary(
    val id: String,
    val title: String,
    val directory: String,
) {
    val displayTitle: String
        get() = title.ifBlank { directory.trimEnd('/').substringAfterLast('/').ifBlank { "opencode" } }
}
