package com.monobox.vpn.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ClashApiClient(
    private val baseUrl: String = "http://${SingBoxConfigFactory.CLASH_API_HOST}:${SingBoxConfigFactory.CLASH_API_PORT}",
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build(),
) {
    private val streamClient: OkHttpClient = client.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun waitUntilReady(timeoutMs: Long = 8_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (getVersion() != null) return true
            try {
                Thread.sleep(150)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    fun getVersion(): String? = try {
        val req = Request.Builder().url("$baseUrl/version").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            JSONObject(body).optString("version").ifBlank { "sing-box" }
        }
    } catch (_: Exception) {
        null
    }

    fun patchMode(mode: ProxyMode): Boolean {
        val payload = JSONObject().put("mode", mode.apiValue).toString()
        val req = Request.Builder()
            .url("$baseUrl/configs")
            .patch(payload.toRequestBody(jsonType))
            .build()
        return client.newCall(req).execute().use { it.isSuccessful }
    }

    fun selectProxy(groupTag: String, nodeTag: String): Boolean {
        val encodedGroup = URLEncoder.encode(groupTag, "UTF-8").replace("+", "%20")
        val payload = JSONObject().put("name", nodeTag).toString()
        val req = Request.Builder()
            .url("$baseUrl/proxies/$encodedGroup")
            .put(payload.toRequestBody(jsonType))
            .build()
        return client.newCall(req).execute().use { it.isSuccessful }
    }

    fun testProxyDelay(
        nodeTag: String,
        testUrl: String = "https://www.gstatic.com/generate_204",
        timeoutMs: Int = 3500,
    ): Int? = try {
        val encodedTag = URLEncoder.encode(nodeTag, "UTF-8").replace("+", "%20")
        val encodedUrl = URLEncoder.encode(testUrl, "UTF-8")
        val req = Request.Builder()
            .url("$baseUrl/proxies/$encodedTag/delay?timeout=$timeoutMs&url=$encodedUrl")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string().orEmpty()
            val delay = JSONObject(body).optInt("delay", -1)
            if (delay > 0) delay else null
        }
    } catch (_: Exception) {
        null
    }

    fun streamTraffic(
        shouldContinue: () -> Boolean,
        onSample: (upBytesPerSec: Long, downBytesPerSec: Long) -> Unit,
    ) {
        val req = Request.Builder().url("$baseUrl/traffic").get().build()
        val call = streamClient.newCall(req)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return
                val reader = BufferedReader(InputStreamReader(resp.body?.byteStream() ?: return))
                while (shouldContinue()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    try {
                        val obj = JSONObject(line)
                        val up = obj.optLong("up", 0L).coerceAtLeast(0L)
                        val down = obj.optLong("down", 0L).coerceAtLeast(0L)
                        onSample(up, down)
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            call.cancel()
        }
    }
}
