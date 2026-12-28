package net.yukh.xui.data.api.dto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class Panel313CompatibilityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun olderPanelsDoNotExposeNewControls() {
        val node = json.decodeFromString<Node>("""{"id":1,"status":"online","netUp":1024}""")
        assertNull(node.configDirty)
        assertEquals(1024L, node.netUp)
        assertFalse(json.decodeFromString<XraySettingEnvelope>("""{"xraySetting":{}}""").openvpnEnabled)
    }

    @Test
    fun fleetAndOpenVpnCapabilitiesAreReadIndependently() {
        val overview = json.decodeFromString<NodeOverview>(
            """{"nodes":[{"id":3,"configDirty":true,"xrayError":"invalid config","telemetry":{"tcpCount":2}}],
               "master":{},"fleet":{"onlineCount":0,"onlineComplete":false}}""",
        )
        assertEquals(true, overview.nodes.single().configDirty)
        assertEquals("invalid config", overview.nodes.single().xrayError)
        assertEquals("2", overview.nodes.single().telemetry?.get("tcpCount").toString())
        val envelope = json.decodeFromString<XraySettingEnvelope>(
            """{"openvpnEnabled":true,"xraySetting":{"unknownSetting":123}}""",
        )
        assertTrue(envelope.openvpnEnabled)
        assertEquals("123", envelope.xraySetting.jsonObject["unknownSetting"].toString())
    }

    @Test
    fun cloningInheritsPolicyWithoutReusingCredentialsOrTunnelAddresses() {
        val detail = json.decodeFromString<ClientDetail>(
            """{"client":{"email":"source","uuid":"unique","password":"old","subId":"old",
               "privateKey":"old","allowedIPs":"10.0.0.1/32","clientHostRuleIds":[4],
               "wgDeviceLimit":3,"flow":"xtls-rprx-vision","resetWeekday":5},"inboundIds":[1,2]}""",
        )
        assertEquals(listOf(1, 2), detail.inboundIds)
        val policy = detail.client.clonePolicy()
        assertEquals(3, policy.wgDeviceLimit)
        assertEquals(5, policy.resetWeekday)
        assertEquals(listOf(4), policy.clientHostRuleIds)
        assertEquals("xtls-rprx-vision", policy.flow)
        assertTrue(policy.allowedIPs.isEmpty())
        assertTrue(listOf(policy.id, policy.email, policy.password, policy.subId, policy.privateKey).all { it.isEmpty() })
    }
}
