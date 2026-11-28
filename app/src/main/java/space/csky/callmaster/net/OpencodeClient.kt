package space.csky.callmaster.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.TimeUnit

fun basicAuthHeader(token: String): String =
    "Basic " + Base64.getEncoder().encodeToString("opencode:$token".toByteArray(Charsets.UTF_8))

class OpencodeException(
    val kind: Kind,
    message: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind { AUTH, NETWORK, HTTP, PARSE }
}

class OpencodeClient(baseUrl: String, private val token: String) {
    private val root: HttpUrl = baseUrl.trimEnd('/').toHttpUrlOrNull()
        ?: throw OpencodeException(OpencodeException.Kind.PARSE, "Bad server URL")

    private val authHeader: String? = token.takeIf { it.isNotBlank() }?.let(::basicAuthHeader)

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun info(): ServerInfo = io {
        val json = getJson(listOf("api", "info"))
        ServerInfo(
            version = json.optString("version"),
            hostname = json.optString("hostname"),
            urls = json.optJSONArray("urls").toStringList(),
        )
    }

    suspend fun sessions(limit: Int = 50): List<SessionSummary> = io {
        val json = getJson(listOf("api", "session"), mapOf("limit" to limit.toString(), "order" to "desc"))
        val data = json.optJSONArray("data") ?: JSONArray()
        (0 until data.length()).mapNotNull { index ->
            data.optJSONObject(index)?.let { o ->
                val id = o.optString("id")
                if (id.isBlank()) return@let null
                SessionSummary(
                    id = id,
                    title = o.optString("title"),
                    directory = o.optJSONObject("location")?.optString("directory").orEmpty(),
                )
            }
        }
    }

    suspend fun messageText(sessionId: String, messageId: String): String? = io {
        val json = getJson(listOf("api", "session", sessionId, "message", messageId))
        val message = json.optJSONObject("data") ?: return@io null
        val content = message.optJSONArray("content") ?: return@io null
        val texts = (0 until content.length()).mapNotNull { i ->
            content.optJSONObject(i)
                ?.takeIf { it.optString("type") == "text" }
                ?.optString("text")
                ?.takeIf { it.isNotBlank() }
        }
        texts.lastOrNull()
    }

    suspend fun replyPermission(sessionId: String, requestId: String, decision: String): Boolean = io {
        val body = JSONObject().put("decision", decision).toString()
            .toRequestBody(JSON_MEDIA)
        val request = requestBuilder(listOf("api", "session", sessionId, "permission", requestId, "reply"))
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> throw OpencodeException(OpencodeException.Kind.AUTH, "Unauthorized")
                response.isSuccessful -> true
                else -> throw OpencodeException(OpencodeException.Kind.HTTP, "HTTP ${response.code}")
            }
        }
    }

    suspend fun createPairCode(): String? = io {
        val body = "{}".toRequestBody(JSON_MEDIA)
        val request = requestBuilder(listOf("api", "pair")).post(body).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@io null
            val json = JSONObject(response.body?.string().orEmpty())
            json.optString("code").takeIf { it.isNotBlank() }
        }
    }

    fun eventRequest(types: List<String>): Request {
        val builder = root.newBuilder().addPathSegment("api").addPathSegment("event")
        types.forEach { builder.addQueryParameter("types", it) }
        return requestBuilder(builder.build()).header("Accept", "text/event-stream").build()
    }

    fun sseClient(): OkHttpClient = http.newBuilder()
        .readTimeout(75, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private fun requestBuilder(segments: List<String>): Request.Builder {
        val builder = root.newBuilder()
        segments.forEach { builder.addPathSegment(it) }
        return requestBuilder(builder.build())
    }

    private fun requestBuilder(url: HttpUrl): Request.Builder {
        val builder = Request.Builder().url(url)
        authHeader?.let { builder.header("Authorization", it) }
        return builder
    }

    private fun getJson(segments: List<String>, query: Map<String, String> = emptyMap()): JSONObject {
        val builder = root.newBuilder()
        segments.forEach { builder.addPathSegment(it) }
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = requestBuilder(builder.build()).get().build()
        http.newCall(request).execute().use { response ->
            when {
                response.code == 401 -> throw OpencodeException(OpencodeException.Kind.AUTH, "Unauthorized")
                !response.isSuccessful -> throw OpencodeException(OpencodeException.Kind.HTTP, "HTTP ${response.code}")
            }
            val body = response.body?.string()
                ?: throw OpencodeException(OpencodeException.Kind.PARSE, "Empty body")
            return try {
                JSONObject(body)
            } catch (e: Exception) {
                throw OpencodeException(OpencodeException.Kind.PARSE, "Bad JSON", e)
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: OpencodeException) {
            throw e
        } catch (e: java.io.IOException) {
            throw OpencodeException(OpencodeException.Kind.NETWORK, e.message, e)
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotBlank() } }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
