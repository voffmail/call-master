package space.csky.callmaster.data

import org.json.JSONObject
import java.util.UUID

data class Endpoint(
    val id: String,
    val host: String,
    val port: Int,
    val token: String,
    val name: String = "",
) {
    val baseUrl: String
        get() = "http://${cleanHost(host)}:$port"

    val authority: String
        get() = "${cleanHost(host)}:$port"

    val label: String
        get() = name.ifBlank { authority }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("host", host)
        .put("port", port)
        .put("token", token)
        .put("name", name)

    companion object {
        fun cleanHost(raw: String): String = raw.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
            .substringBefore(':')

        fun create(host: String, port: Int, token: String, name: String = ""): Endpoint =
            Endpoint(
                id = UUID.randomUUID().toString(),
                host = cleanHost(host),
                port = port,
                token = token.trim(),
                name = name,
            )

        fun fromJson(o: JSONObject): Endpoint = Endpoint(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            host = o.optString("host"),
            port = o.optInt("port", 4096),
            token = o.optString("token"),
            name = o.optString("name"),
        )

        fun parseAuthority(authority: String): Pair<String, Int>? {
            val trimmed = authority.trim()
            val hostPart = trimmed.substringBeforeLast(':', trimmed)
            val portPart = if (trimmed.contains(':')) trimmed.substringAfterLast(':') else "4096"
            if (hostPart.isBlank()) return null
            val port = portPart.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return cleanHost(hostPart) to port
        }
    }
}
