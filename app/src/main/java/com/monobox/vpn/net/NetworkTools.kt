package com.monobox.vpn.net

import com.monobox.vpn.core.ProxyNode
import com.monobox.vpn.core.SingBoxConfigFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.util.concurrent.TimeUnit

data class ExitIpInfo(
    val ip: String,
    val country: String,
    val org: String = "",
    val latencyMs: Int? = null,
)

object IpLookup {
    fun fetch(useLocalProxy: Boolean): ExitIpInfo? {
        val builder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
        if (useLocalProxy) {
            builder.proxy(
                Proxy(
                    Proxy.Type.HTTP,
                    InetSocketAddress("127.0.0.1", SingBoxConfigFactory.MIXED_PORT),
                ),
            )
        }
        val client = builder.build()

        // Try ipinfo.io/json first, then ip-api.com/json
        return queryIpInfo(client) ?: queryIpApi(client)
    }

    private fun queryIpInfo(client: OkHttpClient): ExitIpInfo? = runCatching {
        val start = System.currentTimeMillis()
        val req = Request.Builder().url("https://ipinfo.io/json").header("Accept", "application/json").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obj = JSONObject(resp.body?.string().orEmpty())
            val ip = obj.optString("ip").takeIf { it.isNotBlank() } ?: return null
            val country = obj.optString("country").ifBlank { "--" }
            val org = obj.optString("org")
            val rtt = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            ExitIpInfo(ip = ip, country = country, org = org, latencyMs = rtt)
        }
    }.getOrNull()

    private fun queryIpApi(client: OkHttpClient): ExitIpInfo? = runCatching {
        val start = System.currentTimeMillis()
        val req = Request.Builder().url("http://ip-api.com/json?fields=query,countryCode,isp").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val obj = JSONObject(resp.body?.string().orEmpty())
            val ip = obj.optString("query").takeIf { it.isNotBlank() } ?: return null
            val country = obj.optString("countryCode").ifBlank { "--" }
            val org = obj.optString("isp")
            val rtt = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            ExitIpInfo(ip = ip, country = country, org = org, latencyMs = rtt)
        }
    }.getOrNull()
}

object LatencyTester {
    fun tcpPing(node: ProxyNode, timeoutMs: Int = 2500): Int? {
        if (node.server.isBlank() || node.port <= 0) return null
        return runCatching {
            val start = System.nanoTime()
            Socket().use { s ->
                s.connect(InetSocketAddress(node.server, node.port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        }.getOrNull()
    }
}
