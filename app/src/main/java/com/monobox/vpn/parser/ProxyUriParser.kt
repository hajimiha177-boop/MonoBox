package com.monobox.vpn.parser

import com.monobox.vpn.core.ProxyNode
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

object ProxyUriParser {
    fun parseLines(raw: String): List<ProxyNode> {
        val text = maybeDecodeBase64(raw.trim())
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { parseSingle(it) }
            .toList()
    }

    fun parseSingle(line: String): ProxyNode? {
        val trimmed = line.trim()
        return when {
            trimmed.startsWith("vless://", ignoreCase = true) -> parseVless(trimmed)
            trimmed.startsWith("vmess://", ignoreCase = true) -> parseVmess(trimmed)
            trimmed.startsWith("trojan://", ignoreCase = true) -> parseTrojan(trimmed)
            trimmed.startsWith("ss://", ignoreCase = true) -> parseShadowsocks(trimmed)
            trimmed.startsWith("hysteria2://", ignoreCase = true) ||
                trimmed.startsWith("hy2://", ignoreCase = true) -> parseHysteria2(trimmed)
            trimmed.startsWith("socks://", ignoreCase = true) ||
                trimmed.startsWith("socks5://", ignoreCase = true) -> parseSocks(trimmed)
            else -> null
        }
    }

    private fun parseVless(raw: String): ProxyNode? = runCatching {
        val uri = URI(raw)
        val uuid = uri.userInfo?.let(::decode) ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)
        val tag = uri.rawFragment?.let(::decode)?.ifBlank { null } ?: "VLESS-$host"
        val security = q["security"].orEmpty().lowercase()
        val transport = q["type"].orEmpty().lowercase()
        ProxyNode(
            tag = tag,
            protocol = "vless",
            server = host,
            port = port,
            uuid = uuid,
            flow = q["flow"].orEmpty(),
            security = security,
            sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() },
            fingerprint = q["fp"].orEmpty(),
            publicKey = q["pbk"].orEmpty(),
            shortId = q["sid"].orEmpty(),
            alpn = q["alpn"].orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() },
            insecure = q["allowInsecure"] == "1" || q["insecure"] == "1",
            transport = if (transport == "tcp" || transport == "raw") "" else transport,
            wsPath = q["path"].orEmpty(),
            wsHost = q["host"].orEmpty(),
            grpcServiceName = q["serviceName"].orEmpty(),
        )
    }.getOrNull()

    private fun parseVmess(raw: String): ProxyNode? = runCatching {
        val b64 = raw.substringAfter("://").trim()
        val decoded = decodeBase64Flexible(b64) ?: return null
        val obj = JSONObject(decoded)
        val host = obj.optString("add")
        val port = obj.optString("port").toIntOrNull() ?: obj.optInt("port", 443)
        val uuid = obj.optString("id")
        if (host.isBlank() || uuid.isBlank()) return null
        val tag = obj.optString("ps").ifBlank { "VMess-$host" }
        val tls = obj.optString("tls").lowercase()
        val net = obj.optString("net").lowercase()
        ProxyNode(
            tag = tag,
            protocol = "vmess",
            server = host,
            port = port,
            uuid = uuid,
            alterId = obj.optString("aid").toIntOrNull() ?: obj.optInt("aid", 0),
            cipher = obj.optString("scy").ifBlank { "auto" },
            security = if (tls == "tls") "tls" else "",
            sni = obj.optString("sni").ifBlank { obj.optString("host") },
            fingerprint = obj.optString("fp"),
            transport = if (net == "tcp" || net == "none") "" else net,
            wsPath = obj.optString("path"),
            wsHost = obj.optString("host"),
            grpcServiceName = obj.optString("path"),
        )
    }.getOrNull()

    private fun parseTrojan(raw: String): ProxyNode? = runCatching {
        val uri = URI(raw)
        val password = uri.userInfo?.let(::decode) ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)
        val tag = uri.rawFragment?.let(::decode)?.ifBlank { null } ?: "Trojan-$host"
        val transport = q["type"].orEmpty().lowercase()
        ProxyNode(
            tag = tag,
            protocol = "trojan",
            server = host,
            port = port,
            password = password,
            security = q["security"].orEmpty().ifBlank { "tls" },
            sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() },
            fingerprint = q["fp"].orEmpty(),
            alpn = q["alpn"].orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() },
            insecure = q["allowInsecure"] == "1" || q["insecure"] == "1",
            transport = if (transport == "tcp") "" else transport,
            wsPath = q["path"].orEmpty(),
            wsHost = q["host"].orEmpty(),
            grpcServiceName = q["serviceName"].orEmpty(),
        )
    }.getOrNull()

    private fun parseShadowsocks(raw: String): ProxyNode? = runCatching {
        val withoutScheme = raw.substringAfter("://")
        val tag = if (withoutScheme.contains("#")) decode(withoutScheme.substringAfter("#")) else ""
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")
        val (userInfo, hostPort) = if (mainPart.contains("@")) {
            val left = mainPart.substringBefore("@")
            val right = mainPart.substringAfter("@")
            val decodedLeft = if (left.contains(":")) decode(left) else (decodeBase64Flexible(left) ?: left)
            decodedLeft to right
        } else {
            val full = decodeBase64Flexible(mainPart) ?: return null
            full.substringBefore("@") to full.substringAfter("@")
        }
        val method = userInfo.substringBefore(":")
        val password = userInfo.substringAfter(":")
        val host = hostPort.substringBeforeLast(":").trim('[', ']')
        val port = hostPort.substringAfterLast(":").toIntOrNull() ?: return null
        if (host.isBlank() || method.isBlank()) return null
        ProxyNode(
            tag = tag.ifBlank { "SS-$host" },
            protocol = "shadowsocks",
            server = host,
            port = port,
            method = method,
            password = password,
        )
    }.getOrNull()

    private fun parseHysteria2(raw: String): ProxyNode? = runCatching {
        val normalized = if (raw.startsWith("hy2://", true)) "hysteria2://" + raw.substring(6) else raw
        val uri = URI(normalized)
        val password = uri.userInfo?.let(::decode) ?: return null
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 443
        val q = parseQuery(uri.rawQuery)
        val tag = uri.rawFragment?.let(::decode)?.ifBlank { null } ?: "HY2-$host"
        ProxyNode(
            tag = tag,
            protocol = "hysteria2",
            server = host,
            port = port,
            password = password,
            security = "tls",
            sni = q["sni"].orEmpty(),
            insecure = q["insecure"] == "1" || q["allowInsecure"] == "1",
            obfs = q["obfs"].orEmpty(),
            obfsPassword = q["obfs-password"].orEmpty(),
        )
    }.getOrNull()

    private fun parseSocks(raw: String): ProxyNode? = runCatching {
        val uri = URI(raw)
        val host = uri.host ?: return null
        val port = if (uri.port > 0) uri.port else 1080
        val tag = uri.rawFragment?.let(::decode)?.ifBlank { null } ?: "SOCKS-$host"
        val userInfo = uri.userInfo?.let(::decode).orEmpty()
        val (user, pass) = if (userInfo.contains(":")) {
            userInfo.substringBefore(":") to userInfo.substringAfter(":")
        } else {
            val decoded = decodeBase64Flexible(userInfo)
            if (decoded != null && decoded.contains(":")) {
                decoded.substringBefore(":") to decoded.substringAfter(":")
            } else {
                "" to ""
            }
        }
        ProxyNode(
            tag = tag,
            protocol = "socks",
            server = host,
            port = port,
            username = user,
            password = pass,
        )
    }.getOrNull()

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        rawQuery.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                map[decode(pair.substring(0, idx))] = decode(pair.substring(idx + 1))
            }
        }
        return map
    }

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private fun maybeDecodeBase64(input: String): String {
        if (input.contains("://")) return input
        val decoded = decodeBase64Flexible(input) ?: return input
        return if (decoded.contains("://")) decoded else input
    }

    private fun decodeBase64Flexible(input: String): String? = runCatching {
        val clean = input.replace("\\s".toRegex(), "").replace('-', '+').replace('_', '/')
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
    }.getOrNull()
}
