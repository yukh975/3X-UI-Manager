package net.yukh.xui.ui.screen.logs

import kotlinx.serialization.json.JsonElement
import net.yukh.xui.data.json.array
import net.yukh.xui.data.json.asObject
import net.yukh.xui.data.json.child
import net.yukh.xui.data.json.string

// Only a dispatch decision identifies the rule and target together. In particular,
// a nearby "sniffed domain" or access-log entry can belong to another connection.
internal data class RouteDecision(
    val time: String,
    val address: String,
    val destination: LogDestination,
    val rule: String?,
    val outbound: String?,
    val forced: Boolean = false,
) {
    val ruleLabel: String get() = when {
        outbound == null -> "Default route"
        forced -> "Forced outbound"
        rule == null -> "Untagged rule"
        else -> "Rule tag"
    }
}

internal data class RouteFilter(
    val target: String = "",
    val rule: String = "",
    val outbound: String = "",
    val blockedOnly: Boolean = false,
) {
    fun matches(route: RouteDecision, policy: RoutePolicy): Boolean {
        val search = target.trim()
        return (route.address.contains(search, true) || route.destination.host.contains(search, true)) &&
            route.rule.orEmpty().contains(rule.trim(), true) &&
            route.outbound.orEmpty().contains(outbound.trim(), true) &&
            (!blockedOnly || policy.isBlocked(route.outbound))
    }
}

// Retain only the tags and a generic hint, never the configuration or log file path.
internal data class RoutePolicy(val blackholes: Set<String>?, val hint: String) {
    fun isBlocked(tag: String?): Boolean = tag != null &&
        (blackholes?.contains(tag) ?: (tag == "blocked"))
}

internal fun routePolicy(config: JsonElement?): RoutePolicy {
    val settings = config.asObject()
    val log = settings.child("log")
    val outbounds = settings.array("outbounds").map { it.asObject() }
        .filter { it.string("tag").isNotBlank() && it.string("protocol").isNotBlank() }
    val tags = outbounds.takeIf { it.isNotEmpty() }?.filter { it.string("protocol") == "blackhole" }
        ?.map { it.string("tag") }?.toSet()
    val hint = when {
        log.string("loglevel").lowercase() in setOf("warning", "error", "none") ->
            "Xray needs info or debug logging to record routes. The app does not change this setting."
        log.string("error").isNotBlank() ->
            "Xray diagnostic output is disabled or goes to a separate file. The panel log may not contain routes."
        else -> "No routes in these rows. Check that Xray sends info or debug messages to the panel log."
    }
    return RoutePolicy(tags, hint)
}

// 3X-UI forwards the Xray console to the panel buffer with an XRAY prefix.
// The original timestamp and severity may remain when the panel wraps a raw line.
private const val STAMP = """[0-9]{4}/[0-9]{2}/[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?"""
private val dispatchLine = Regex(
    """(?:(?:($STAMP) +(?:INFO|DEBUG|ERROR|WARNING) +- +)?XRAY: +)?""" +
        """(?:($STAMP) +)?(?:\[(?:Info|Debug)] +)?(?:\[[0-9]{1,20}] +)?""" +
        """(?:app/dispatcher: +)?((?:Hit route rule: |taking |default route for ).+)""",
)
private val detour = Regex(
    """(?:(?:Hit route rule: \[([^\[\]]{1,256})] so taking|taking( platform initialized)?) """ +
        """detour \[([^\[\]]{1,256})] for|default route for) \[((?:tcp|udp):\S{1,512})]""",
)

internal fun routeRow(line: String, policy: RoutePolicy): LogRow? {
    if (line.length > 2048 || line.any { it.isISOControl() }) return null
    val (panelTime, rawTime, message) = dispatchLine.matchEntire(line.trim())?.destructured ?: return null
    val (tag, forced, out, address) = detour.matchEntire(message)?.destructured ?: return null
    val destination = logDestination(address) ?: return null
    val time = panelTime.ifEmpty { rawTime }
    val decision = RouteDecision(time, address, destination, tag.ifEmpty { null }, out.ifEmpty { null }, forced.isNotEmpty())
    // Never include a session ID, tag or destination in the default export.
    val safe = listOf(time, "Routing").filter { it.isNotEmpty() }.joinToString(" · ")
    val event = if (policy.blackholes != null && policy.isBlocked(decision.outbound)) BLOCKED else -1
    return LogRow(listOf(time, message).filter { it.isNotEmpty() }.joinToString(" "), safe, event, route = decision)
}
