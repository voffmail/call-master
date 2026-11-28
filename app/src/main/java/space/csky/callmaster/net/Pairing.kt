package space.csky.callmaster.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

/**
 * opencode pairing: `opencode pair --url http://host:port` prints a one-time link.
 * Opening it with `Accept: application/json` returns a token that is used as the Basic password.
 */
object Pairing {
    data class Redeemed(val host: String, val port: Int, val token: String)

    fun extractPairingUrl(text: String): String? {
        val trimmed = text.trim()
        val candidate = when {
            trimmed.startsWith("callmaster://", ignoreCase = true) -> {
                runCatching {
                    val uri = java.net.URI(trimmed)
                    uri.rawQuery
                        ?.split("&")
                        ?.firstOrNull { it.startsWith("url=") }
                        ?.substringAfter("url=")
                        ?.let { URLDecoder.decode(it, "UTF-8") }
                }.getOrNull()
            }

            else -> trimmed
        } ?: return null

        return candidate.takeIf {
            (it.startsWith("http://") || it.startsWith("https://")) && it.contains("/auth/connect/")
        }
    }

    suspend fun redeem(pairingUrl: String): Redeemed = withContext(Dispatchers.IO) {
        val url = pairingUrl.trim().toHttpUrlOrNull()
            ?: throw OpencodeException(OpencodeException.Kind.PARSE, "Bad pairing URL")
        val http = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 401) {
                    throw OpencodeException(OpencodeException.Kind.AUTH, "Pairing rejected")
                }
                if (!response.isSuccessful) {
                    throw OpencodeException(OpencodeException.Kind.HTTP, "HTTP ${response.code}")
                }
                val token = runCatching { JSONObject(body).optString("token") }.getOrDefault("")
                if (token.isBlank()) {
                    throw OpencodeException(OpencodeException.Kind.PARSE, "No token in response")
                }
                Redeemed(host = url.host, port = url.port, token = token)
            }
        } catch (e: OpencodeException) {
            throw e
        } catch (e: java.io.IOException) {
            throw OpencodeException(OpencodeException.Kind.NETWORK, e.message, e)
        }
    }
}
