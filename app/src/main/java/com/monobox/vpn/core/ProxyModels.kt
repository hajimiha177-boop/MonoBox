package com.monobox.vpn.core

import org.json.JSONArray
import org.json.JSONObject

enum class ProxyMode(val apiValue: String, val label: String) {
    RULE("rule", "规则"),
    GLOBAL("global", "全局"),
    DIRECT("direct", "直连"),
    ;

    companion object {
        fun fromApi(raw: String?): ProxyMode =
            entries.firstOrNull { it.apiValue.equals(raw?.trim(), ignoreCase = true) } ?: RULE
    }
}

data class ProxyNode(
    val tag: String,
    val protocol: String, // vless, vmess, trojan, shadowsocks, hysteria2, socks, http
    val server: String,
    val port: Int,
    val uuid: String = "",
    val password: String = "",
    val username: String = "",
    val method: String = "",
    val flow: String = "",
    val security: String = "", // "", "tls", "reality"
    val sni: String = "",
    val fingerprint: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val alpn: List<String> = emptyList(),
    val insecure: Boolean = false,
    val transport: String = "", // "", "ws", "grpc", "httpupgrade", "http"
    val wsPath: String = "",
    val wsHost: String = "",
    val grpcServiceName: String = "",
    val alterId: Int = 0,
    val cipher: String = "auto",
    val obfs: String = "",
    val obfsPassword: String = "",
    val detour: String = "",
    val latencyMs: Int? = null,
) {
    val protocolBadge: String
        get() = when (protocol.lowercase()) {
            "shadowsocks", "ss" -> "SS"
            "hysteria2", "hy2" -> "HY2"
            "socks", "socks5" -> "SOCKS5"
            else -> protocol.uppercase()
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("tag", tag)
        put("protocol", protocol)
        put("server", server)
        put("port", port)
        put("uuid", uuid)
        put("password", password)
        put("username", username)
        put("method", method)
        put("flow", flow)
        put("security", security)
        put("sni", sni)
        put("fingerprint", fingerprint)
        put("publicKey", publicKey)
        put("shortId", shortId)
        put("alpn", JSONArray(alpn))
        put("insecure", insecure)
        put("transport", transport)
        put("wsPath", wsPath)
        put("wsHost", wsHost)
        put("grpcServiceName", grpcServiceName)
        put("alterId", alterId)
        put("cipher", cipher)
        put("obfs", obfs)
        put("obfsPassword", obfsPassword)
        put("detour", detour)
        if (latencyMs != null) put("latencyMs", latencyMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): ProxyNode {
            val alpnArr = obj.optJSONArray("alpn")
            val alpnList = buildList {
                if (alpnArr != null) {
                    for (i in 0 until alpnArr.length()) {
                        add(alpnArr.optString(i))
                    }
                }
            }
            return ProxyNode(
                tag = obj.optString("tag"),
                protocol = obj.optString("protocol"),
                server = obj.optString("server"),
                port = obj.optInt("port", 443),
                uuid = obj.optString("uuid"),
                password = obj.optString("password"),
                username = obj.optString("username"),
                method = obj.optString("method"),
                flow = obj.optString("flow"),
                security = obj.optString("security"),
                sni = obj.optString("sni"),
                fingerprint = obj.optString("fingerprint"),
                publicKey = obj.optString("publicKey"),
                shortId = obj.optString("shortId"),
                alpn = alpnList,
                insecure = obj.optBoolean("insecure", false),
                transport = obj.optString("transport"),
                wsPath = obj.optString("wsPath"),
                wsHost = obj.optString("wsHost"),
                grpcServiceName = obj.optString("grpcServiceName"),
                alterId = obj.optInt("alterId", 0),
                cipher = obj.optString("cipher", "auto"),
                obfs = obj.optString("obfs"),
                obfsPassword = obj.optString("obfsPassword"),
                detour = obj.optString("detour"),
                latencyMs = if (obj.has("latencyMs") && !obj.isNull("latencyMs")) obj.optInt("latencyMs") else null,
            )
        }
    }
}

data class SubscriptionUsage(
    val uploadBytes: Long = 0L,
    val downloadBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val expireEpochSec: Long = 0L,
) {
    val usedBytes: Long get() = (uploadBytes + downloadBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes > 0L) (usedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject().apply {
        put("uploadBytes", uploadBytes)
        put("downloadBytes", downloadBytes)
        put("totalBytes", totalBytes)
        put("expireEpochSec", expireEpochSec)
    }

    companion object {
        fun fromJson(obj: JSONObject?): SubscriptionUsage? {
            if (obj == null) return null
            val total = obj.optLong("totalBytes", 0L)
            val up = obj.optLong("uploadBytes", 0L)
            val down = obj.optLong("downloadBytes", 0L)
            val exp = obj.optLong("expireEpochSec", 0L)
            if (total <= 0L && up <= 0L && down <= 0L && exp <= 0L) return null
            return SubscriptionUsage(up, down, total, exp)
        }

        fun parseHeader(headerValue: String?): SubscriptionUsage? {
            if (headerValue.isNullOrBlank()) return null
            var up = 0L
            var down = 0L
            var total = 0L
            var expire = 0L
            headerValue.split(';').forEach { part ->
                val kv = part.trim().split('=', limit = 2)
                if (kv.size == 2) {
                    val key = kv[0].trim().lowercase()
                    val v = kv[1].trim().toDoubleOrNull()?.toLong() ?: 0L
                    when (key) {
                        "upload" -> up = v
                        "download" -> down = v
                        "total" -> total = v
                        "expire" -> expire = v
                    }
                }
            }
            if (total <= 0L && up <= 0L && down <= 0L && expire <= 0L) return null
            return SubscriptionUsage(up, down, total, expire)
        }
    }
}

data class ProfileItem(
    val id: String,
    val name: String,
    val sourceType: String, // "url", "json", "uri"
    val sourceValue: String = "",
    val nodes: List<ProxyNode> = emptyList(),
    val rawSingBoxJson: String? = null,
    val selectorTag: String = "PROXY",
    val subscriptionUsage: SubscriptionUsage? = null,
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("sourceType", sourceType)
        put("sourceValue", sourceValue)
        put("nodes", JSONArray().apply { nodes.forEach { put(it.toJson()) } })
        if (rawSingBoxJson != null) put("rawSingBoxJson", rawSingBoxJson)
        put("selectorTag", selectorTag)
        if (subscriptionUsage != null) put("subscriptionUsage", subscriptionUsage.toJson())
        put("updatedAtMs", updatedAtMs)
    }

    companion object {
        fun fromJson(obj: JSONObject): ProfileItem {
            val arr = obj.optJSONArray("nodes")
            val list = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(ProxyNode.fromJson(it)) }
                    }
                }
            }
            return ProfileItem(
                id = obj.optString("id"),
                name = obj.optString("name"),
                sourceType = obj.optString("sourceType", "uri"),
                sourceValue = obj.optString("sourceValue"),
                nodes = list,
                rawSingBoxJson = if (obj.has("rawSingBoxJson") && !obj.isNull("rawSingBoxJson")) obj.optString("rawSingBoxJson") else null,
                selectorTag = obj.optString("selectorTag", "PROXY"),
                subscriptionUsage = SubscriptionUsage.fromJson(obj.optJSONObject("subscriptionUsage")),
                updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
            )
        }
    }
}
