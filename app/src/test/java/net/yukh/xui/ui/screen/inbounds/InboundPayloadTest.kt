package net.yukh.xui.ui.screen.inbounds

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import net.yukh.xui.data.api.dto.InboundModel
import net.yukh.xui.data.json.putString
import net.yukh.xui.data.json.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboundPayloadTest {
    private val ssSettings = Json.parseToJsonElement(
        """{"method":"aes-256-gcm","network":"tcp,udp","password":"test","extra":{"keep":true}}""",
    ).jsonObject

    private fun shadowsocks(transport: String = "tcp") = InboundEditorState(
        isNew = false, panel3130 = true, protocol = "shadowsocks", port = "443",
        settingsText = ssSettings.toString(),
        stream = Json.parseToJsonElement("""{"network":"$transport","security":"reality"}""").jsonObject,
    )

    @Test
    fun shadowsocksRealityShowsAndSendsTcpOnlyForNewAndExistingInbounds() {
        for (network in listOf("tcp", "raw")) for (isNew in listOf(true, false)) {
            val state = shadowsocks(network).copy(isNew = isNew)
            val payload = Json.parseToJsonElement("""{"clients":[{"email":"kept"}]}""").jsonObject
            val withClients = JsonObject(ssSettings + payload)
            assertTrue(state.canSave)
            assertEquals(ssSettings.putString("network", "tcp"), parseJsonObject(state.displayedSettingsText))
            assertEquals(withClients.putString("network", "tcp"), state.toInboundModel(withClients).settings)
            assertEquals("tcp", state.toInboundModel(JsonObject(emptyMap())).settings.jsonObject.string("network"))
        }
    }

    @Test
    fun switchingAwayFromRealityKeepsUdpAndOtherProtocolsAndOlderPanelsAreUnchanged() {
        val ss = shadowsocks()
        for (state in listOf(
            ss.copy(stream = ss.stream.putString("security", "none")),
            ss.copy(stream = ss.stream.putString("security", "tls")),
            ss.copy(protocol = "vless"),
            ss.copy(panel3130 = false),
        )) {
            assertEquals(ssSettings.toString(), state.displayedSettingsText)
            assertEquals(ssSettings, state.toInboundModel(ssSettings).settings)
        }
    }

    @Test
    fun shadowsocksRealityRefusesOtherTransportsAndKeepsInvalidDraftsEditable() {
        val ss = shadowsocks()
        assertFalse(shadowsocks("ws").canSave)
        assertFalse(ss.copy(stream = ss.stream.putString("method", "xhttp")).canSave)
        assertEquals("{", ss.copy(settingsText = "{").displayedSettingsText)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
        isLenient = true
        encodeDefaults = true
    }

    @Test
    fun `an edit sends back the fields the panel would otherwise reset`() {
        val loaded = json.decodeFromString(
            InboundModel.serializer(),
            """{"id":7,"remark":"r","port":443,"protocol":"vless","tag":"my-in","subSortIndex":5,
               "excludeFromSub":true,"trafficReset":"monthly","trafficResetDay":15,"preserveClientTraffic":true,"clientStats":[]}""",
        )
        val state = InboundEditorState(isNew = false, id = 7, remark = "renamed", port = "8443", protocol = "vless", loaded = loaded)

        val body = json.encodeToJsonElement(InboundModel.serializer(), state.toInboundModel(JsonObject(emptyMap()))).jsonObject

        assertEquals("\"my-in\"", body["tag"].toString())
        assertEquals("5", body["subSortIndex"].toString())
        assertEquals("true", body["excludeFromSub"].toString())
        assertEquals("15", body["trafficResetDay"].toString())
        assertEquals("true", body["preserveClientTraffic"].toString())

        val disabled = state.copy(preserveClientTraffic = false).toInboundModel(JsonObject(emptyMap()))
        assertEquals("false", json.encodeToJsonElement(InboundModel.serializer(), disabled).jsonObject["preserveClientTraffic"].toString())
        assertEquals("\"renamed\"", body["remark"].toString())
        assertEquals("8443", body["port"].toString())
    }

    @Test
    fun `a new inbound sends the panel's defaults and an empty tag to generate`() {
        val body = InboundEditorState(isNew = true, port = "443").toInboundModel(JsonObject(emptyMap()))
        assertEquals("", body.tag)
        assertEquals(1, body.subSortIndex)
        assertEquals(false, body.excludeFromSub)
        assertEquals(1, body.trafficResetDay)
        assertNull(json.encodeToJsonElement(InboundModel.serializer(), body).jsonObject["preserveClientTraffic"])
    }
}
