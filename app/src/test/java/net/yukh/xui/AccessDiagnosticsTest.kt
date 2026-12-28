package net.yukh.xui

import kotlinx.serialization.json.*
import net.yukh.xui.ui.screen.logs.*
import org.junit.Assert.*
import org.junit.Test

class AccessDiagnosticsTest {
    private fun entry(target: String, event: Int = 1, tag: String = "blocked") = accessRow(buildJsonObject {
        put("Event", event)
        put("ToAddress", target)
        put("Outbound", tag)
        put("Email", "client")
        put("DateTime", "2026-12-26T09:00:00Z")
    })

    @Test fun extractsDestinationsWithoutLookingUpIPs() {
        assertEquals(LogDestination("metrics.example.org", false), logDestination("tcp:Metrics.Example.ORG.:443"))
        assertEquals(LogDestination("example.org", false), logDestination("example.org"))
        assertEquals(LogDestination("192.0.2.5", true), logDestination("udp:192.0.2.5:53"))
        assertEquals(LogDestination("2001:db8::1", true), logDestination("tcp:[2001:db8::1]:443"))
        assertEquals(LogDestination("2001:db8::1", true), logDestination("2001:db8::1"))
        assertEquals(LogDestination("::1", true), logDestination("[::1]"))
    }

    @Test fun malformedDataDoesNotInventADomain() {
        listOf("", "tcp:", "bad host", "tcp:[::1", "udp:host:99999", "999.0.0.1", "a@b.org", "a/b").forEach {
            assertNull(it, logDestination(it))
        }
    }

    @Test fun groupsLoadedBlocksOnlyAndDoesNotExposeDetailsInMaskedExports() {
        val first = entry("tcp:example.org:443", tag = "blocked-ads")
        assertEquals("Advertising", first.access?.tagHint)
        assertEquals("2026-12-26T09:00:00Z · Blocked", first.safe)
        assertTrue(first.text.contains("blocked-ads"))
        assertNull(entry("example.org").access?.tagHint)
        assertNull(entry("example.org", tag = "not-blocked-ads").access?.tagHint)
        val rows = listOf(first, entry("udp:EXAMPLE.ORG:53"), entry("192.0.2.3:443"),
            entry("example.org", 0), entry("example.org", 2), entry(""), textRow("ERROR"))
        assertEquals(listOf("example.org" to 2, "192.0.2.3" to 1, null to 1), blockedDestinations(rows))
    }

    @Test fun listsOnlyEnabledReferencesInOriginalOrderWithoutDisclosingSecrets() {
        val config = Json.parseToJsonElement("""{"routing":{"rules":[
            {"outboundTag":"blocked","enabled":false,"domain":["old"]},
            {"outboundTag":"blocked","domain":["geosite:category-ads"],"ruleTag":"ads","webhook":{"url":"secret"}},
            {"outboundTag":"direct","domain":["other"]},
            {"outboundTag":"blocked","protocol":"bittorrent","user":["secret"]},
            {"balancerTag":"blocked"}
        ]}}""")
        val details = routeReferences(config, "blocked")
        assertEquals(listOf("#2 · ads\ndomain = geosite:category-ads", "#4\nprotocol = bittorrent"), details.rules)
        assertTrue(routeReferences(config, "").rules.isEmpty())
        assertTrue(routeReferences(config, "missing").rules.isEmpty())
        assertEquals("Routing details unavailable", routeReferences(null, "blocked").message)
        assertTrue(routeReferences(Json.parseToJsonElement(
            """{"routing":{"script":"file.lua","rules":[{"outboundTag":"blocked"}]}}"""), "blocked").rules.isEmpty())
    }
}
