package com.monobox.vpn.core

import org.json.JSONArray
import org.json.JSONObject

object SingBoxConfigFactory {
    const val MIXED_PORT = 10808
    const val CLASH_API_PORT = 19090
    const val CLASH_API_HOST = "127.0.0.1"
    const val DEFAULT_SELECTOR_TAG = "PROXY"

    /**
     * Generates a clean sing-box 1.14+ compliant JSON configuration from parsed ProxyNodes.
     */
    fun buildFromNodes(
        nodes: List<ProxyNode>,
        mode: ProxyMode = ProxyMode.RULE,
        selectedTag: String? = null,
    ): String {
        val uniqueNodes = deduplicateTags(nodes)
        val nodeTags = uniqueNodes.map { it.tag }
        val selectorMembers = JSONArray().apply {
            nodeTags.forEach { put(it) }
            put("direct")
        }
        val defaultNode = when {
            selectedTag != null && nodeTags.contains(selectedTag) -> selectedTag
            nodeTags.isNotEmpty() -> nodeTags.first()
            else -> "direct"
        }

        val outbounds = JSONArray().apply {
            put(
                JSONObject().apply {
                    put("type", "selector")
                    put("tag", DEFAULT_SELECTOR_TAG)
                    put("outbounds", selectorMembers)
                    put("default", defaultNode)
                },
            )
            uniqueNodes.forEach { node ->
                buildOutbound(node)?.let { put(it) }
            }
            put(
                JSONObject().apply {
                    put("type", "direct")
                    put("tag", "direct")
                },
            )
        }

        val root = JSONObject().apply {
            put(
                "log",
                JSONObject().apply {
                    put("level", "info")
                    put("timestamp", true)
                },
            )
            put(
                "dns",
                JSONObject().apply {
                    put(
                        "servers",
                        JSONArray().apply {
                            put(
                                JSONObject().apply {
                                    put("tag", "dns-remote")
                                    put("type", "https")
                                    put("server", "1.1.1.1")
                                    put("detour", DEFAULT_SELECTOR_TAG)
                                },
                            )
                            put(
                                JSONObject().apply {
                                    put("tag", "dns-direct")
                                    put("type", "udp")
                                    put("server", "223.5.5.5")
                                },
                            )
                        },
                    )
                    put(
                        "rules",
                        JSONArray().apply {
                            put(JSONObject().put("clash_mode", "direct").put("server", "dns-direct"))
                            put(JSONObject().put("clash_mode", "global").put("server", "dns-remote"))
                            put(JSONObject().put("domain_suffix", JSONArray().put(".cn")).put("server", "dns-direct"))
                        },
                    )
                    put("final", "dns-remote")
                    put("strategy", "prefer_ipv4")
                },
            )
            put(
                "inbounds",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("type", "mixed")
                            put("tag", "mixed-in")
                            put("listen", "127.0.0.1")
                            put("listen_port", MIXED_PORT)
                            put("set_system_proxy", false)
                        },
                    )
                },
            )
            put("outbounds", outbounds)
            put(
                "route",
                JSONObject().apply {
                    put("default_domain_resolver", "dns-direct")
                    put("auto_detect_interface", false)
                    put(
                        "rules",
                        JSONArray().apply {
                            put(JSONObject().put("action", "sniff"))
                            put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
                            put(JSONObject().put("clash_mode", "direct").put("outbound", "direct"))
                            put(JSONObject().put("clash_mode", "global").put("outbound", DEFAULT_SELECTOR_TAG))
                            put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
                            put(JSONObject().put("domain_suffix", JSONArray().put(".cn")).put("outbound", "direct"))
                        },
                    )
                    put("final", DEFAULT_SELECTOR_TAG)
                },
            )
            put(
                "experimental",
                JSONObject().apply {
                    put(
                        "clash_api",
                        JSONObject().apply {
                            put("external_controller", "$CLASH_API_HOST:$CLASH_API_PORT")
                            put("default_mode", mode.apiValue)
                            put("access_control_allow_origin", JSONArray().put("*"))
                        },
                    )
                },
            )
        }
        return root.toString(2)
    }

    /**
     * Normalizes an imported raw sing-box JSON config so it runs cleanly inside MonoBox's
     * VpnService + hev-socks5-tunnel + Clash API architecture while preserving all user outbounds
     * (including chained detour outbounds).
     */
    fun normalizeRawSingBoxJson(
        rawJson: String,
        mode: ProxyMode = ProxyMode.RULE,
    ): NormalizedSingBoxConfig {
        val root = JSONObject(rawJson)

        // 1. Replace any TUN inbound with local mixed inbound on MIXED_PORT
        val newInbounds = JSONArray()
        newInbounds.put(
            JSONObject().apply {
                put("type", "mixed")
                put("tag", "mixed-in")
                put("listen", "127.0.0.1")
                put("listen_port", MIXED_PORT)
                put("set_system_proxy", false)
            },
        )
        root.put("inbounds", newInbounds)

        // 2. Inspect outbounds to discover selector tag, direct tag, and display nodes
        val outbounds = root.optJSONArray("outbounds") ?: JSONArray()
        var selectorTag = DEFAULT_SELECTOR_TAG
        var foundSelector = false
        var directTag = "direct"
        var foundDirect = false
        val discoveredNodes = mutableListOf<ProxyNode>()

        for (i in 0 until outbounds.length()) {
            val ob = outbounds.optJSONObject(i) ?: continue
            val type = ob.optString("type").lowercase()
            val tag = ob.optString("tag")
            if (type == "selector" && !foundSelector && tag.isNotBlank()) {
                selectorTag = tag
                foundSelector = true
            }
            if (type == "direct" && tag.isNotBlank()) {
                directTag = tag
                foundDirect = true
            }
            if (type !in setOf("selector", "urltest", "direct", "block", "dns") && tag.isNotBlank()) {
                discoveredNodes.add(
                    ProxyNode(
                        tag = tag,
                        protocol = type,
                        server = ob.optString("server"),
                        port = ob.optInt("server_port", 443),
                        detour = ob.optString("detour"),
                    ),
                )
            }
        }
        if (!foundDirect) {
            outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        }
        if (!foundSelector && discoveredNodes.isNotEmpty()) {
            val selMembers = JSONArray().apply {
                discoveredNodes.forEach { put(it.tag) }
                put(directTag)
            }
            val newOutbounds = JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("type", "selector")
                        put("tag", DEFAULT_SELECTOR_TAG)
                        put("outbounds", selMembers)
                        put("default", discoveredNodes.first().tag)
                    },
                )
                for (i in 0 until outbounds.length()) {
                    put(outbounds.get(i))
                }
            }
            root.put("outbounds", newOutbounds)
            selectorTag = DEFAULT_SELECTOR_TAG
        } else {
            root.put("outbounds", outbounds)
        }

        // 3. Ensure route has clash_mode rules for Rule / Global / Direct switching
        val route = root.optJSONObject("route") ?: JSONObject().also { root.put("route", it) }
        route.put("auto_detect_interface", false)
        val existingRules = route.optJSONArray("rules") ?: JSONArray()
        var hasDirectMode = false
        var hasGlobalMode = false
        for (i in 0 until existingRules.length()) {
            val r = existingRules.optJSONObject(i) ?: continue
            when (r.optString("clash_mode").lowercase()) {
                "direct" -> hasDirectMode = true
                "global" -> hasGlobalMode = true
            }
        }
        val mergedRules = JSONArray()
        mergedRules.put(JSONObject().put("action", "sniff"))
        mergedRules.put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
        if (!hasDirectMode) {
            mergedRules.put(JSONObject().put("clash_mode", "direct").put("outbound", directTag))
        }
        if (!hasGlobalMode) {
            mergedRules.put(JSONObject().put("clash_mode", "global").put("outbound", selectorTag))
        }
        for (i in 0 until existingRules.length()) {
            val r = existingRules.optJSONObject(i) ?: continue
            val act = r.optString("action")
            if (act == "sniff" || act == "hijack-dns") continue
            mergedRules.put(r)
        }
        route.put("rules", mergedRules)
        if (!route.has("final")) {
            route.put("final", selectorTag)
        }

        // 4. Ensure experimental.clash_api is enabled
        val exp = root.optJSONObject("experimental") ?: JSONObject().also { root.put("experimental", it) }
        val clashApi = exp.optJSONObject("clash_api") ?: JSONObject().also { exp.put("clash_api", it) }
        clashApi.put("external_controller", "$CLASH_API_HOST:$CLASH_API_PORT")
        clashApi.put("default_mode", mode.apiValue)
        clashApi.put("access_control_allow_origin", JSONArray().put("*"))

        return NormalizedSingBoxConfig(
            configJson = root.toString(2),
            selectorTag = selectorTag,
            nodes = discoveredNodes,
        )
    }

    private fun buildOutbound(node: ProxyNode): JSONObject? {
        if (node.server.isBlank() || node.port <= 0) return null
        val obj = JSONObject().apply {
            put("tag", node.tag)
            put("server", node.server)
            put("server_port", node.port)
            if (node.detour.isNotBlank()) put("detour", node.detour)
        }
        when (node.protocol.lowercase()) {
            "vless" -> {
                obj.put("type", "vless")
                obj.put("uuid", node.uuid)
                if (node.flow.isNotBlank()) obj.put("flow", node.flow)
                attachTls(obj, node)
                attachTransport(obj, node)
            }
            "vmess" -> {
                obj.put("type", "vmess")
                obj.put("uuid", node.uuid)
                obj.put("security", node.cipher.ifBlank { "auto" })
                obj.put("alter_id", node.alterId)
                attachTls(obj, node)
                attachTransport(obj, node)
            }
            "trojan" -> {
                obj.put("type", "trojan")
                obj.put("password", node.password)
                attachTls(obj, node, forceTls = true)
                attachTransport(obj, node)
            }
            "shadowsocks", "ss" -> {
                obj.put("type", "shadowsocks")
                obj.put("method", node.method.ifBlank { "aes-256-gcm" })
                obj.put("password", node.password)
            }
            "hysteria2", "hy2" -> {
                obj.put("type", "hysteria2")
                obj.put("password", node.password)
                if (node.obfs.isNotBlank()) {
                    obj.put(
                        "obfs",
                        JSONObject().apply {
                            put("type", node.obfs)
                            if (node.obfsPassword.isNotBlank()) put("password", node.obfsPassword)
                        },
                    )
                }
                attachTls(obj, node, forceTls = true)
            }
            "socks", "socks5" -> {
                obj.put("type", "socks")
                obj.put("version", "5")
                if (node.username.isNotBlank()) obj.put("username", node.username)
                if (node.password.isNotBlank()) obj.put("password", node.password)
            }
            "http", "https" -> {
                obj.put("type", "http")
                if (node.username.isNotBlank()) obj.put("username", node.username)
                if (node.password.isNotBlank()) obj.put("password", node.password)
                if (node.protocol.equals("https", true) || node.security == "tls") {
                    attachTls(obj, node, forceTls = true)
                }
            }
            else -> return null
        }
        return obj
    }

    private fun attachTls(obj: JSONObject, node: ProxyNode, forceTls: Boolean = false) {
        val sec = node.security.lowercase()
        if (!forceTls && sec != "tls" && sec != "reality") return
        val tls = JSONObject().apply {
            put("enabled", true)
            if (node.sni.isNotBlank()) put("server_name", node.sni)
            if (node.insecure) put("insecure", true)
            if (node.alpn.isNotEmpty()) put("alpn", JSONArray(node.alpn))
            val fp = node.fingerprint.ifBlank { if (sec == "reality") "chrome" else "" }
            if (fp.isNotBlank()) {
                put(
                    "utls",
                    JSONObject().apply {
                        put("enabled", true)
                        put("fingerprint", fp)
                    },
                )
            }
            if (sec == "reality" && node.publicKey.isNotBlank()) {
                put(
                    "reality",
                    JSONObject().apply {
                        put("enabled", true)
                        put("public_key", node.publicKey)
                        if (node.shortId.isNotBlank()) put("short_id", node.shortId)
                    },
                )
            }
        }
        obj.put("tls", tls)
    }

    private fun attachTransport(obj: JSONObject, node: ProxyNode) {
        when (node.transport.lowercase()) {
            "ws" -> {
                obj.put(
                    "transport",
                    JSONObject().apply {
                        put("type", "ws")
                        if (node.wsPath.isNotBlank()) put("path", node.wsPath)
                        if (node.wsHost.isNotBlank()) {
                            put("headers", JSONObject().put("Host", node.wsHost))
                        }
                    },
                )
            }
            "grpc" -> {
                obj.put(
                    "transport",
                    JSONObject().apply {
                        put("type", "grpc")
                        if (node.grpcServiceName.isNotBlank()) put("service_name", node.grpcServiceName)
                    },
                )
            }
            "httpupgrade" -> {
                obj.put(
                    "transport",
                    JSONObject().apply {
                        put("type", "httpupgrade")
                        if (node.wsPath.isNotBlank()) put("path", node.wsPath)
                        if (node.wsHost.isNotBlank()) put("host", node.wsHost)
                    },
                )
            }
        }
    }

    private fun deduplicateTags(nodes: List<ProxyNode>): List<ProxyNode> {
        val seen = mutableMapOf<String, Int>()
        return nodes.map { node ->
            val base = node.tag.trim().ifBlank { "${node.protocol}-${node.server}" }
            val count = seen[base] ?: 0
            seen[base] = count + 1
            if (count == 0) node.copy(tag = base) else node.copy(tag = "$base #${count + 1}")
        }
    }
}

data class NormalizedSingBoxConfig(
    val configJson: String,
    val selectorTag: String,
    val nodes: List<ProxyNode>,
)
