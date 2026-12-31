package com.monobox.vpn.parser

import com.monobox.vpn.core.ProxyNode
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings

object ClashYamlParser {
    @Suppress("UNCHECKED_CAST")
    fun parse(yamlText: String): List<ProxyNode> {
        val settings = LoadSettings.builder().build()
        val loaded = runCatching { Load(settings).loadFromString(yamlText) }.getOrNull() as? Map<String, Any?> ?: return emptyList()
        val proxies = loaded["proxies"] as? List<*> ?: return emptyList()
        return proxies.mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            mapEntryToNode(m)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun mapEntryToNode(m: Map<String, Any?>): ProxyNode? {
        val type = m["type"]?.toString()?.lowercase()?.trim() ?: return null
        val name = m["name"]?.toString()?.trim()?.ifBlank { null } ?: return null
        val server = m["server"]?.toString()?.trim()?.ifBlank { null } ?: return null
        val port = m["port"]?.toString()?.toIntOrNull() ?: return null

        val protocol = when (type) {
            "ss", "shadowsocks" -> "shadowsocks"
            "hy2", "hysteria2" -> "hysteria2"
            "socks5", "socks" -> "socks"
            "vless", "vmess", "trojan", "http", "https" -> type
            else -> return null
        }

        val tlsBool = m["tls"]?.toString()?.equals("true", true) == true
        val realityOpts = m["reality-opts"] as? Map<String, Any?>
        val wsOpts = m["ws-opts"] as? Map<String, Any?>
        val wsHeaders = wsOpts?.get("headers") as? Map<String, Any?>
        val grpcOpts = m["grpc-opts"] as? Map<String, Any?>
        val alpnRaw = m["alpn"] as? List<*>

        val security = when {
            realityOpts != null -> "reality"
            tlsBool || protocol == "trojan" || protocol == "hysteria2" -> "tls"
            else -> ""
        }
        val net = m["network"]?.toString()?.lowercase().orEmpty()
        val transport = if (net == "tcp" || net == "raw") "" else net

        return ProxyNode(
            tag = name,
            protocol = protocol,
            server = server,
            port = port,
            uuid = m["uuid"]?.toString().orEmpty(),
            password = m["password"]?.toString().orEmpty(),
            username = m["username"]?.toString().orEmpty(),
            method = m["cipher"]?.toString().orEmpty(),
            flow = m["flow"]?.toString().orEmpty(),
            security = security,
            sni = m["servername"]?.toString().orEmpty().ifBlank { m["sni"]?.toString().orEmpty() },
            fingerprint = m["client-fingerprint"]?.toString().orEmpty(),
            publicKey = realityOpts?.get("public-key")?.toString().orEmpty(),
            shortId = realityOpts?.get("short-id")?.toString().orEmpty(),
            alpn = alpnRaw?.mapNotNull { it?.toString() }.orEmpty(),
            insecure = m["skip-cert-verify"]?.toString()?.equals("true", true) == true,
            transport = transport,
            wsPath = wsOpts?.get("path")?.toString().orEmpty(),
            wsHost = wsHeaders?.get("Host")?.toString().orEmpty(),
            grpcServiceName = grpcOpts?.get("grpc-service-name")?.toString().orEmpty(),
            alterId = m["alterId"]?.toString()?.toIntOrNull() ?: 0,
            cipher = m["cipher"]?.toString()?.ifBlank { "auto" } ?: "auto",
            obfs = m["obfs"]?.toString().orEmpty(),
            obfsPassword = m["obfs-password"]?.toString().orEmpty(),
        )
    }
}
