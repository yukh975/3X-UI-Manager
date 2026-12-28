package net.yukh.xui

import kotlinx.serialization.json.Json
import net.yukh.xui.ui.screen.logs.*
import org.junit.Assert.*
import org.junit.Test

class RoutingLogTest {
    private val policy = routePolicy(Json.parseToJsonElement("""
        {"log":{"loglevel":"info"},"outbounds":[
          {"tag":"sink","protocol":"blackhole"},
          {"tag":"blocked","protocol":"freedom"},
          {"tag":"reject","protocol":"blackhole"}]}
    """))
    private val prefix = "2026/12/26 14:05:06 INFO - XRAY: [23456789] app/dispatcher: "
    private val hit = "Hit route rule: [ads rule] so taking detour [sink] for [tcp:metrics.example.org:443]"

    @Test fun panelDecisionKeepsExactRuleAndTargetButNoSessionOrClient() {
        val row = routeRow(prefix + hit, policy)!!
        val item = row.route!!
        assertEquals("metrics.example.org", item.destination.host)
        assertFalse(item.destination.isIp)
        assertEquals("tcp:metrics.example.org:443", item.address)
        assertEquals("ads rule", item.rule)
        assertEquals("sink", item.outbound)
        assertEquals(BLOCKED, row.event)
        assertNull(row.access)
        assertEquals("2026/12/26 14:05:06 · Routing", row.safe)
        assertEquals("2026/12/26 14:05:06 $hit", row.text)
        assertFalse(row.text.contains("23456789"))
    }

    @Test fun untaggedAndDefaultDecisionsNeverAcquireInventedTags() {
        val row = routeRow(prefix + "taking detour [reject] for [udp:[2001:db8::2]:53]", policy)!!
        val item = row.route!!
        assertTrue(item.destination.isIp)
        assertEquals("2001:db8::2", item.destination.host)
        assertNull(item.rule)
        assertEquals("Untagged rule", item.ruleLabel)
        assertEquals(BLOCKED, row.event)
        val fallback = routeRow(prefix + "default route for tcp:example.org:443", policy)
        assertNull(fallback)
        val default = routeRow(prefix + "default route for [tcp:example.org:443]", policy)!!.route!!
        assertNull(default.outbound)
        assertNull(default.rule)
        assertEquals("Default route", default.ruleLabel)
        val forced = routeRow("taking platform initialized detour [wan] for [tcp:192.0.2.1:443]", policy)!!.route!!
        assertEquals("Forced outbound", forced.ruleLabel)
        assertNull(forced.rule)
    }

    @Test fun rawXrayAndPanelWrappersDoNotLeakSessionIds() {
        val raw = "2026/12/26 11:22:33.123456 [Info] [99] app/dispatcher: $hit"
        assertEquals("2026/12/26 11:22:33.123456 · Routing", routeRow(raw, policy)!!.safe)
        assertEquals("2026/12/26 14:05:06 · Routing",
            routeRow("2026/12/26 14:05:06 DEBUG - XRAY: $raw", policy)!!.safe)
        assertEquals("Routing", routeRow(hit, policy)!!.safe)
    }

    @Test fun noHeuristicJoinsOrMalformedDecisions() {
        val lines = listOf(
            prefix + "sniffed domain: secret.example",
            "from tcp:192.0.2.1:5987 accepted tcp:203.0.113.1:443 [in -> sink] email: private",
            "2026/12/26 14:05:06 INFO - $hit", "user requested $hit", "$prefix$hit\nsecret",
            hit.dropLast(1), hit + " email: who", hit.replace("443", "70000"),
            hit.replace("metrics.example.org", "username:token@example.org"), "A".repeat(4000) + hit,
        )
        assertTrue(lines.mapNotNull { routeRow(it, policy) }.isEmpty())
        val a = routeRow(prefix + "taking detour [sink] for [tcp:192.0.2.8:443]", policy)!!
        assertEquals("192.0.2.8", a.route!!.destination.host)
        assertNull(a.route.rule)
        assertFalse(a.text.contains("secret"))
    }

    @Test fun filtersAreLocalCaseInsensitiveAndCombined() {
        val decision = routeRow(hit, policy)!!.route!!
        val filter = RouteFilter(" EXAMPLE.Org ", "Ads", "SIN", blockedOnly = true)
        assertTrue(filter.matches(decision, policy))
        assertFalse(filter.copy(target = "other").matches(decision, policy))
        assertFalse(filter.copy(rule = "phishing").matches(decision, policy))
        assertFalse(filter.copy(outbound = "other").matches(decision, policy))
        assertFalse(filter.copy(outbound = "").matches(decision.copy(outbound = "blocked"), policy))
        assertFalse(filter.matches(decision.copy(rule = null), policy))
    }

    @Test fun useConfiguredBlackholesAndFallBackToExactTagOnlyWhenUnavailable() {
        val absent = routePolicy(null)
        val line = hit.replace("[sink]", "[blocked]")
        assertNotEquals(BLOCKED, routeRow(line, policy)!!.event)
        val unknown = routeRow(line, absent)!!
        assertNotEquals(BLOCKED, unknown.event)
        assertTrue(RouteFilter(blockedOnly = true).matches(unknown.route!!, absent))
        assertFalse(absent.isBlocked("blocked-ads"))
        assertFalse(absent.isBlocked("not-blocked"))
        assertFalse(absent.isBlocked(null))
        val noBlocks = routePolicy(Json.parseToJsonElement("""{"outbounds":[{"tag":"blocked","protocol":"freedom"}]}"""))
        assertFalse(noBlocks.isBlocked("blocked"))
    }

    @Test fun diagnosticsDoNotExposeConfigAndAreIndependentOfAccessLog() {
        fun info(log: String) = routePolicy(Json.parseToJsonElement("""{"log":$log}"""))
        val path = info("""{"loglevel":"info","error":"/private/xray.log"}""")
        assertTrue(path.hint.contains("separate file"))
        assertFalse(path.toString().contains("private"))
        assertTrue(info("""{"loglevel":"warning"}""").hint.contains("needs info"))
        assertEquals(routePolicy(null).hint, info("""{"loglevel":"info","access":"none"}""").hint)
    }
}
