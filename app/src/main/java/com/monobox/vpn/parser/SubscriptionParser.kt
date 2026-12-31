package com.monobox.vpn.parser

import com.monobox.vpn.core.ProfileItem
import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.SingBoxConfigFactory
import com.monobox.vpn.core.SubscriptionUsage
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

object SubscriptionParser {
    private val userAgents = listOf(
        "sing-box/1.14.13",
        "clash-verge/v2.0.0",
        "ClashMeta/1.18.0",
        "Mozilla/5.0 (Linux; Android 14)",
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun importFromInput(
        rawInput: String,
        preferredName: String? = null,
        mode: ProxyMode = ProxyMode.RULE,
    ): ProfileItem {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) error("请输入订阅链接、节点链接或 sing-box JSON")

        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            val fetched = fetchUrl(trimmed)
            val fallbackName = preferredName?.takeIf { it.isNotBlank() }
                ?: runCatching { URI(trimmed).host?.removePrefix("www.") }.getOrNull()?.ifBlank { null }
                ?: "订阅配置"
            return parseContent(
                content = fetched.body,
                name = fallbackName,
                sourceType = "url",
                sourceValue = trimmed,
                usage = fetched.usage,
                mode = mode,
            )
        }

        return parseContent(
            content = trimmed,
            name = preferredName?.takeIf { it.isNotBlank() } ?: if (trimmed.startsWith("{")) "本地 sing-box 配置" else "导入节点",
            sourceType = if (trimmed.startsWith("{")) "json" else "uri",
            sourceValue = "",
            usage = null,
            mode = mode,
        )
    }

    fun parseContent(
        content: String,
        name: String,
        sourceType: String,
        sourceValue: String = "",
        usage: SubscriptionUsage? = null,
        mode: ProxyMode = ProxyMode.RULE,
    ): ProfileItem {
        val trimmed = content.trim()
        // 1. Raw sing-box JSON
        if (trimmed.startsWith("{")) {
            val parsedObj = runCatching { JSONObject(trimmed) }.getOrNull()
            if (parsedObj != null && parsedObj.has("outbounds")) {
                val normalized = SingBoxConfigFactory.normalizeRawSingBoxJson(trimmed, mode)
                if (normalized.nodes.isEmpty()) error("sing-box JSON 中未找到可用代理节点")
                return ProfileItem(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    sourceType = sourceType,
                    sourceValue = sourceValue,
                    nodes = normalized.nodes,
                    rawSingBoxJson = normalized.configJson,
                    selectorTag = normalized.selectorTag,
                    subscriptionUsage = usage,
                )
            }
        }

        // 2. Clash YAML
        if (trimmed.contains("proxies:")) {
            val yamlNodes = ClashYamlParser.parse(trimmed)
            if (yamlNodes.isNotEmpty()) {
                return ProfileItem(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    sourceType = sourceType,
                    sourceValue = sourceValue,
                    nodes = yamlNodes,
                    selectorTag = SingBoxConfigFactory.DEFAULT_SELECTOR_TAG,
                    subscriptionUsage = usage,
                )
            }
        }

        // 3. Proxy URI lines or Base64 subscription
        val uriNodes = ProxyUriParser.parseLines(trimmed)
        if (uriNodes.isNotEmpty()) {
            return ProfileItem(
                id = UUID.randomUUID().toString(),
                name = name,
                sourceType = sourceType,
                sourceValue = sourceValue,
                nodes = uriNodes,
                selectorTag = SingBoxConfigFactory.DEFAULT_SELECTOR_TAG,
                subscriptionUsage = usage,
            )
        }

        error("无法识别该订阅或配置格式，请检查链接或 JSON 内容")
    }

    private data class FetchedSubscription(val body: String, val usage: SubscriptionUsage?)

    private fun fetchUrl(url: String): FetchedSubscription {
        var lastError: Throwable? = null
        for (ua in userAgents) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        if (body.isNotBlank()) {
                            val header = resp.header("Subscription-Userinfo")
                                ?: resp.header("subscription-userinfo")
                            return FetchedSubscription(body, SubscriptionUsage.parseHeader(header))
                        }
                    } else {
                        lastError = IllegalStateException("HTTP ${resp.code}")
                    }
                }
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException("订阅拉取失败: ${lastError?.message ?: "网络异常"}")
    }
}
