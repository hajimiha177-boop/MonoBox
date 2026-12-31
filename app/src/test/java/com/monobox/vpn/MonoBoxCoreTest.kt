package com.monobox.vpn

import com.monobox.vpn.core.ClashApiClient
import com.monobox.vpn.core.ProxyMode
import com.monobox.vpn.core.SingBoxConfigFactory
import com.monobox.vpn.core.SubscriptionUsage
import com.monobox.vpn.net.Formatters
import com.monobox.vpn.parser.ClashYamlParser
import com.monobox.vpn.parser.ProxyUriParser
import com.monobox.vpn.parser.SubscriptionParser
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class MonoBoxCoreTest {

    @Test
    fun parsesAllSupportedProxyUris() {
        val vless = "vless://11111111-2222-3333-4444-555555555555@us.example.com:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.microsoft.com&fp=chrome&pbk=PUBKEY123&sid=ab12#US-Reality"
        val trojan = "trojan://secretpass@jp.example.com:443?sni=jp.example.com#JP-Trojan"
        val ss = "ss://" + Base64.getEncoder().encodeToString("aes-256-gcm:pass123".toByteArray()) + "@sg.example.com:8388#SG-SS"
        val hy2 = "hysteria2://hy2pass@hk.example.com:443?sni=hk.example.com&insecure=1#HK-HY2"
        val socks = "socks5://user1:pass1@107.158.81.168:1080#US-ISP"

        val nodes = ProxyUriParser.parseLines(listOf(vless, trojan, ss, hy2, socks).joinToString("\n"))
        assertEquals(5, nodes.size)
        assertEquals("US-Reality", nodes[0].tag)
        assertEquals("reality", nodes[0].security)
        assertEquals("PUBKEY123", nodes[0].publicKey)
        assertEquals("trojan", nodes[1].protocol)
        assertEquals("shadowsocks", nodes[2].protocol)
        assertEquals("aes-256-gcm", nodes[2].method)
        assertEquals("hysteria2", nodes[3].protocol)
        assertEquals("socks", nodes[4].protocol)
        assertEquals("user1", nodes[4].username)
    }

    @Test
    fun parsesClashYamlWithoutBeansDependency() {
        val yaml = """
            proxies:
              - name: Tokyo-01
                type: vless
                server: 1.2.3.4
                port: 443
                uuid: 11111111-2222-3333-4444-555555555555
                tls: true
                servername: example.com
                reality-opts:
                  public-key: ABCDEF
                  short-id: 1234
              - name: US-SOCKS
                type: socks5
                server: 107.158.81.168
                port: 1080
                username: pb_demo
                password: isp_static_ip-107.158.81.168
        """.trimIndent()

        val nodes = ClashYamlParser.parse(yaml)
        assertEquals(2, nodes.size)
        assertEquals("Tokyo-01", nodes[0].tag)
        assertEquals("reality", nodes[0].security)
        assertEquals("US-SOCKS", nodes[1].tag)
        assertEquals("socks", nodes[1].protocol)
    }

    @Test
    fun buildsValidSingBox114Config() {
        val nodes = ProxyUriParser.parseLines(
            "vless://11111111-2222-3333-4444-555555555555@us.example.com:443?security=reality&sni=www.apple.com&fp=chrome&pbk=TESTKEY&sid=01#US-Node",
        )
        val jsonStr = SingBoxConfigFactory.buildFromNodes(nodes, ProxyMode.RULE, "US-Node")
        val root = JSONObject(jsonStr)
        assertEquals("127.0.0.1:19090", root.getJSONObject("experimental").getJSONObject("clash_api").getString("external_controller"))
        assertEquals("rule", root.getJSONObject("experimental").getJSONObject("clash_api").getString("default_mode"))
        assertEquals("dns-direct", root.getJSONObject("route").getString("default_domain_resolver"))
        assertEquals("mixed", root.getJSONArray("inbounds").getJSONObject(0).getString("type"))
    }

    @Test
    fun normalizesRawSingBoxJsonAndPreservesDetour() {
        val raw = """
            {
              "inbounds": [{"type": "tun", "tag": "tun-in", "address": ["172.19.0.1/30"]}],
              "outbounds": [
                {"type": "selector", "tag": "出口模式", "outbounds": ["美国家宽", "中转节点"]},
                {"type": "socks", "tag": "美国家宽", "server": "proxy.privatebyte.com", "server_port": 1080, "detour": "中转节点"},
                {"type": "vless", "tag": "中转节点", "server": "1.2.3.4", "server_port": 443, "uuid": "11111111-2222-3333-4444-555555555555"},
                {"type": "direct", "tag": "direct"}
              ],
              "route": {"final": "出口模式"}
            }
        """.trimIndent()
        val norm = SingBoxConfigFactory.normalizeRawSingBoxJson(raw, ProxyMode.GLOBAL)
        assertEquals("出口模式", norm.selectorTag)
        assertEquals(2, norm.nodes.size)
        assertEquals("中转节点", norm.nodes[0].detour)
        val root = JSONObject(norm.configJson)
        assertEquals("mixed", root.getJSONArray("inbounds").getJSONObject(0).getString("type"))
        assertEquals("global", root.getJSONObject("experimental").getJSONObject("clash_api").getString("default_mode"))
    }

    @Test
    fun parsesSubscriptionUserinfoHeader() {
        val usage = SubscriptionUsage.parseHeader("upload=1073741824; download=2147483648; total=10737418240; expire=1798761600")
        assertNotNull(usage)
        assertEquals(3221225472L, usage!!.usedBytes)
        assertEquals(10737418240L, usage.totalBytes)
        assertTrue(usage.usedFraction in 0.29f..0.31f)
    }

    @Test
    fun clashApiClientWorksAgainstMockServer() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"version":"sing-box 1.14.13"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(204))
        server.start()
        try {
            val api = ClashApiClient(baseUrl = server.url("").toString().trimEnd('/'))
            assertEquals("sing-box 1.14.13", api.getVersion())
            assertTrue(api.patchMode(ProxyMode.GLOBAL))
            assertTrue(api.selectProxy("PROXY", "US-Node"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun subscriptionParserDetectsJsonAndUri() {
        val prof = SubscriptionParser.parseContent(
            content = "socks5://u:p@1.2.3.4:1080#Socks-Demo",
            name = "Demo",
            sourceType = "uri",
        )
        assertEquals(1, prof.nodes.size)
        assertEquals("Socks-Demo", prof.nodes[0].tag)
    }

    @Test
    fun formatsBytesAndDuration() {
        assertEquals("1.00 GB", Formatters.formatBytes(1024L * 1024L * 1024L))
        assertEquals("512.0 KB/s", Formatters.formatSpeed(512L * 1024L))
        assertEquals("01:02:03", Formatters.formatDuration((3600L + 120L + 3L) * 1000L))
    }
}
