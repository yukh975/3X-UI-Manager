package net.yukh.xui.ui.screen.logs

import kotlinx.serialization.json.JsonElement
import net.yukh.xui.data.json.*
import okhttp3.HttpUrl

internal const val BLOCKED = 1

internal data class LogDestination(val host: String, val isIp: Boolean)

// ToAddress can be tcp:example.org:443, udp:[::1]:53 or just an address.
// Parse literals locally. A reverse lookup cannot recover the requested domain.
internal fun logDestination(raw: String): LogDestination? {
    val address = raw.trim().removePrefix("tcp:").removePrefix("udp:")
    val host = when {
        address.startsWith("[") && "]" in address -> {
            val tail = address.substringAfter(']')
            if (tail.isNotEmpty() && !tail.validPortSuffix()) return null
            address.substringBefore(']') + "]"
        }
        address.count { it == ':' } == 1 -> {
            if (!address.substring(address.indexOf(':')).validPortSuffix()) return null
            address.substringBefore(':')
        }
        else -> address
    }.removeSuffix(".")
    if (host.isEmpty() || host.length > 253 || '%' in host) return null
    val canonical = try {
        HttpUrl.Builder().scheme("https").host(host).build().host
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (':' in canonical) return LogDestination(canonical, true)
    val labels = canonical.split('.')
    if (labels.any { it.isEmpty() || it.length > 63 }) return null
    val numeric = canonical.all { it.isDigit() || it == '.' }
    if (numeric && (labels.size != 4 || labels.any { it.toIntOrNull() !in 0..255 })) return null
    return LogDestination(canonical, numeric)
}

private fun String.validPortSuffix() = startsWith(':') && drop(1).toIntOrNull() in 1..65535

internal data class AccessDetails(
    val address: String,
    val outbound: String,
    val source: String,
    val inbound: String,
    val client: String,
    val time: String,
    val status: String,
) {
    val destination = logDestination(address)
    val tags = "$inbound → $outbound"

    // Administrator-defined names are hints only. Never infer a rule from an IP or shared tag.
    val tagHint: String?
        get() = when (outbound.lowercase()) {
            "blocked-ads" -> "Advertising"
            "blocked-malware" -> "Malware"
            "blocked-phishing" -> "Phishing"
            "blocked-torrent", "blocked-bittorrent" -> "BitTorrent"
            "blocked-private" -> "Private addresses"
            else -> null
        }
}

internal fun blockedDestinations(rows: List<LogRow>): List<Pair<String?, Int>> =
    rows.asSequence().filter { it.event == BLOCKED && it.access != null }
        .groupingBy { it.access?.destination?.host }.eachCount().toList()
        .sortedByDescending { it.second }

internal data class RouteReferences(val message: String, val rules: List<String> = emptyList())

// A template can change after the event. Only list current references to the same outbound.
// Do not retain the template (it can include credentials) or include it in exports.
internal fun routeReferences(config: JsonElement?, outbound: String): RouteReferences {
    val routing = config.asObject().child("routing")
    if (outbound.isBlank() || routing.isEmpty()) return RouteReferences("Routing details unavailable")
    if (routing.string("script").isNotBlank()) {
        return RouteReferences("A routing script is set under General / Logs, so Xray ignores these rules.")
    }
    val references = routing.array("rules").mapIndexedNotNull { i, element ->
        val rule = element.asObject()
        if (rule.boolOrNull("enabled") == false || rule.string("outboundTag") != outbound) {
            return@mapIndexedNotNull null
        }
        val criteria = listOf("domain", "domains", "ip", "protocol", "network", "port", "inboundTag")
            .mapNotNull { key ->
                val values = rule.strings(key)
                val value = if (values.isEmpty()) rule.string(key) else values.joinToString(limit = 3)
                if (value.isBlank()) null else "$key = $value"
            }
        val title = listOf("#${i + 1}", rule.string("ruleTag"), rule.string("comment"))
            .filter { it.isNotBlank() }.joinToString(" · ")
        (listOf(title) + criteria).joinToString("\n")
    }
    return if (references.isEmpty()) RouteReferences("No enabled rules point to this outbound.")
    else RouteReferences("Current rules for this outbound", references)
}
