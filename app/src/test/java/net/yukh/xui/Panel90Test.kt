package net.yukh.xui

import kotlinx.serialization.json.*
import net.yukh.xui.data.api.dto.InboundModel
import net.yukh.xui.data.json.*
import net.yukh.xui.ui.screen.inbounds.*
import net.yukh.xui.ui.screen.clients.detachBody
import net.yukh.xui.ui.screen.logs.*
import net.yukh.xui.ui.screen.outbounds.*
import net.yukh.xui.ui.screen.paneladmin.*
import net.yukh.xui.ui.components.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.util.zip.ZipInputStream

class Panel90Test {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun disabledAccessLogIsDifferentFromEmptyOrUnavailable() {
        assertTrue(accessLogDisabled(obj("""{"log":{"access":"none"}}""")))
        assertTrue(accessLogDisabled(obj("""{"log":{"access":" "}}""")))
        assertTrue(accessLogDisabled(obj("""{"log":{}}""")))
        assertFalse(accessLogDisabled(obj("""{"log":{"access":"/var/log/x-ui/access.log"}}""")))
        assertFalse(accessLogDisabled(null))
        assertFalse(accessLogDisabled(obj("{}")))
    }

    @Test fun protectedExport() {
        val input = obj("""{"FromAddress":"1.2.3.4","ToAddress":"test","Email":"alice","Inbound":"private","Event":1}""")
        val row = accessRow(input)
        assertTrue(row.text.contains("alice"))
        assertEquals("· Blocked",row.safe.trim())
        assertEquals("ERROR […]",textRow("ERROR alice@example.org?token=123").safe)
    }

    private val config = obj("""{"dns":{"keep":true},"routing":{"rules":[{"outboundTag":"a"},{"balancerTag":"b","outboundTag":"d"},{"balancerTag":"b"}],
        "balancers":[{"tag":"b","selector":["a","c"]},{"tag":"other","selector":["d"],"fallbackTag":"a"}]},
        "outbounds":[{"tag":"a"},{"tag":"c"},{"tag":"d","streamSettings":{"sockopt":{"dialerProxy":"a","mark":7}}}]}""")

    @Test fun deleteCascade() {
        val fixed = repairReferences(config,setOf("a","c")).config
        val routing = fixed.child("routing")
        assertEquals(1,routing.array("rules").size)
        assertEquals(obj("""{"outboundTag":"d"}"""),routing.array("rules").single())
        assertEquals(1,routing.array("balancers").size)
        assertFalse("fallbackTag" in routing.array("balancers").single().jsonObject)
        assertTrue(fixed.child("dns").bool("keep"))
        assertEquals(obj("""{"mark":7}"""),fixed.array("outbounds").single().jsonObject.child("streamSettings").child("sockopt"))
    }

    @Test fun partialSelectionAndRename() {
        val r = repairReferences(config,setOf("a")).config.child("routing")
        assertEquals(listOf("c"),r.array("balancers").first().jsonObject.strings("selector"))
        val rename = repairReferences(config,setOf("a"),"new").config
        assertEquals("new",rename.child("routing").array("rules").first().jsonObject.string("outboundTag"))
        assertEquals("new",rename.array("outbounds").last().jsonObject.child("streamSettings").child("sockopt").string("dialerProxy"))
    }

    @Test fun cloneIsDisabledAndIndependent() {
        val raw = obj("""{"method":"aes-128-gcm","password":"original","clients":[{"email":"old"}]}""")
        val model = InboundModel(id=1,tag="source",nodeId=3,port=123,protocol="shadowsocks",settings=raw)
        val copy = freshClone(model,456)
        assertFalse(copy.enable)
        assertEquals(0,copy.id)
        assertEquals(3,copy.nodeId)
        assertTrue(copy.settings.jsonObject.array("clients").isEmpty())
        assertNotEquals("original",copy.settings.jsonObject.string("password"))
        assertEquals(1,raw.array("clients").size)
    }

    @Test fun archiveDoesNotExportServerSecrets() {
        val line = """{"totalPeers":1,"peerOffset":0,"inbound":{"id":5,"port":51820,"protocol":"amneziawg","settings":{"server":{"privateKey":"server-secret","publicKey":"pub","clientAllowedIPs":"10.0.0.0/8"},"clients":[{"email":"../../etc","privateKey":"client-only","allowedIPs":["10.1.2.3/32"]}]}}}"""
        val bytes = ByteArrayOutputStream()
        exportPeers(5,"::1",line.reader(),bytes)
        ZipInputStream(bytes.toByteArray().inputStream()).use {
            assertEquals("peer-1.conf",it.nextEntry.name)
            val text = it.bufferedReader().readText()
            assertFalse(text.contains("server-secret"))
            assertTrue(text.contains("[::1]:51820"))
            assertTrue(text.contains("10.0.0.0/8"))
        }
        assertTrue(runCatching { exportPeers(5,"host",line.replace("Peers\":1","Peers\":2").reader(),ByteArrayOutputStream()) }.isFailure)
    }

    @Test fun detachIsScoped() {
        val one = detachBody(9,setOf(1,4),null,"id")
        assertEquals("explicit",one.child("selection").string("mode"))
        assertEquals("allMatching",detachBody(9,emptySet(),"scope","id").child("selection").string("mode"))
        assertTrue(runCatching { detachBody(9,emptySet(),null,"id") }.isFailure)
    }

    @Test fun independentEvents() {
        val input = obj("""{"tgEnabledEvents":"cpu.high,login.attempt","foo":1}""")
        assertEquals(input,withTrafficEvent(withTrafficEvent(input,"tgEnabledEvents",true),"tgEnabledEvents",false))
        assertTrue(happPreset().startsWith("happ://routing/onadd/"))
    }

    @Test fun xrayFields() {
        assertTrue(validAlphabet("abcdefghijklmnopqrstuvwxyz234567"))
        assertFalse(validAlphabet("Abcdefghijklmnopqrstuvwxyz23456a"))
        assertFalse(validRange("30-10"))
        assertTrue(validRange("10-30"))
    }
}
