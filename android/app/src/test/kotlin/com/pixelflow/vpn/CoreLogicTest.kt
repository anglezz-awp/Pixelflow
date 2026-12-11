package com.pixelflow.vpn

import com.pixelflow.vpn.core.ServerParser
import com.pixelflow.vpn.core.XrayConfigGenerator
import com.pixelflow.vpn.model.AppConfig
import com.pixelflow.vpn.model.DeviceSpoofConfig
import com.pixelflow.vpn.model.DeviceSpoofPreset
import com.pixelflow.vpn.model.DnsConfig
import com.pixelflow.vpn.model.HwidMode
import com.pixelflow.vpn.model.ProtocolType
import com.pixelflow.vpn.model.TlsSecurity
import com.pixelflow.vpn.model.TransportType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoreLogicTest {

    @Test
    fun parseVlessRealityVision_andGenerateXrayConfig() {
        val uri = "vless://550e8400-e29b-41d4-a716-446655440000@1.2.3.4:443?type=tcp&security=reality&pbk=PubKey123&fp=chrome&sni=www.microsoft.com&sid=abcd&flow=xtls-rprx-vision#Germany%20Reality"
        val nodes = ServerParser.parseImportText(uri)
        assertEquals(1, nodes.size)
        val node = nodes.first()
        assertEquals(ProtocolType.VLESS, node.protocol)
        assertEquals("Germany Reality", node.name)
        assertEquals(TlsSecurity.REALITY, node.tls.security)
        assertEquals("PubKey123", node.tls.realityPublicKey)
        assertEquals("xtls-rprx-vision", node.flow)

        val cfg = AppConfig(dns = DnsConfig(enableFakeIp = true))
        val out = XrayConfigGenerator.generate(cfg, node, File("nonexistent"))
        assertNotNull(out["stats"])
        assertNotNull(out["fakedns"])
        val proxyOb = out["outbounds"]!!.jsonArray.first().jsonObject
        assertEquals("vless", proxyOb["protocol"]!!.jsonPrimitive.content)
        assertEquals(
            "reality",
            proxyOb["streamSettings"]!!.jsonObject["security"]!!.jsonPrimitive.content
        )
    }

    @Test
    fun parseXrayJsonProfile_preservesBalancerAndXhttp() {
        val jsonArr = """
            [{
              "remarks": "🇷🇺 LTE",
              "observatory": { "subjectSelector": ["vx1", "bridge-vk"], "probeInterval": "1m" },
              "routing": {
                "balancers": [{ "tag": "Main_With_VK_Backup", "selector": ["vx1", "bridge-vk"] }],
                "rules": [{ "type": "field", "network": "tcp,udp", "balancerTag": "Main_With_VK_Backup" }]
              },
              "outbounds": [{
                "tag": "vx1",
                "protocol": "vless",
                "settings": { "vnext": [{ "address": "1.2.3.4", "port": 443, "users": [{ "id": "uuid-1" }] }] },
                "streamSettings": {
                  "network": "xhttp",
                  "xhttpSettings": { "path": "/lte" }
                }
              }]
            }]
        """.trimIndent()

        val nodes = ServerParser.parseImportText(jsonArr)
        assertEquals(1, nodes.size)
        assertEquals(TransportType.XHTTP, nodes[0].transport.type)
        assertEquals("Main_With_VK_Backup", nodes[0].primaryOutboundTag)

        val out = XrayConfigGenerator.generate(AppConfig(), nodes[0], File("nonexistent"))
        assertNotNull(out["observatory"])
        val lastRule = out["routing"]!!.jsonObject["rules"]!!.jsonArray.last().jsonObject
        assertEquals("Main_With_VK_Backup", lastRule["balancerTag"]!!.jsonPrimitive.content)
    }

    @Test
    fun parseClashYaml_parsesNodes() {
        val yaml = """
            proxies:
              - name: "DE Trojan"
                type: trojan
                server: de.example.com
                port: 443
                password: secret
                sni: de.example.com
        """.trimIndent()

        val nodes = ServerParser.parseImportText(yaml)
        assertEquals(1, nodes.size)
        assertEquals(ProtocolType.TROJAN, nodes[0].protocol)
        assertEquals("secret", nodes[0].password)
    }

    @Test
    fun deviceSpoofConfig_resolvesCustomHwidAndHeaders() {
        val (os, ver, model) = DeviceSpoofPreset.IPHONE_IOS.defaultHeaders()
        assertEquals("iOS", os)
        assertTrue(model.startsWith("iPhone"))

        val spoof = DeviceSpoofConfig(
            preset = DeviceSpoofPreset.WINDOWS_DESKTOP,
            hwidMode = HwidMode.CUSTOM,
            customHwid = "PC-HWID-9999",
            deviceOs = "Windows",
            verOs = "11",
            deviceModel = "Desktop",
        )
        assertEquals("PC-HWID-9999", spoof.resolveHwid("android-id-123"))

        val systemSpoof = spoof.copy(hwidMode = HwidMode.SYSTEM_ANDROID_ID)
        assertEquals("android-id-123", systemSpoof.resolveHwid("android-id-123"))
    }
}
