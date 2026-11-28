package space.csky.callmaster.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * Best-effort /24 scan for an opencode server. opencode does not advertise itself over mDNS,
 * so we probe `/api/info` on every host of the local subnet in small parallel batches.
 */
object LanScanner {
    data class Candidate(val host: String, val port: Int) {
        val authority: String get() = "$host:$port"
    }

    suspend fun scan(port: Int, timeoutMs: Int = 600): List<Candidate> = withContext(Dispatchers.IO) {
        val hosts = localSubnets()
            .flatMap { base -> (1..254).map { "$base.$it" } }
            .distinct()
        if (hosts.isEmpty()) return@withContext emptyList()

        val found = mutableListOf<Candidate>()
        hosts.chunked(64).forEach { batch ->
            val results = batch.map { host ->
                async {
                    if (probe(host, port, timeoutMs)) Candidate(host, port) else null
                }
            }.awaitAll()
            found += results.filterNotNull()
        }
        found
    }

    private fun probe(host: String, port: Int, timeoutMs: Int): Boolean {
        val connection = try {
            URL("http://$host:$port/api/info").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return false
        }
        return try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            code == 200 || code == 401
        } catch (e: Exception) {
            false
        } finally {
            connection.disconnect()
        }
    }

    private fun localSubnets(): List<String> {
        val subnets = mutableListOf<String>()
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces().toList() }
            .getOrDefault(emptyList())
        for (networkInterface in interfaces) {
            val name = networkInterface.name.lowercase()
            if (!runCatching { networkInterface.isUp }.getOrDefault(false)) continue
            if (runCatching { networkInterface.isLoopback }.getOrDefault(true)) continue
            if (name.startsWith("lo") || name.startsWith("docker") || name.startsWith("veth") ||
                name.startsWith("br-") || name.startsWith("virbr") ||
                name.startsWith("tun") || name.startsWith("tap") || name.startsWith("wg")
            ) {
                continue
            }
            val addresses = runCatching { networkInterface.inetAddresses.toList() }
                .getOrDefault(emptyList())
            for (address in addresses) {
                if (address !is Inet4Address) continue
                if (address.isLoopbackAddress || address.isLinkLocalAddress) continue
                val octets = address.hostAddress?.split(".") ?: continue
                if (octets.size != 4) continue
                val base = octets.take(3).joinToString(".")
                if (base !in subnets) subnets += base
            }
        }
        return subnets
    }
}
