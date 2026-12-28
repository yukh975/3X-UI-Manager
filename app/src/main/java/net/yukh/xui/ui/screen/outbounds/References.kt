package net.yukh.xui.ui.screen.outbounds

import kotlinx.serialization.json.*
import net.yukh.xui.data.json.*

internal data class ReferencePlan(val config: JsonObject, val affected: List<String>)

// Apply a rename or a deletion to one snapshot, including dependent balancers.
internal fun repairReferences(config: JsonObject, tags: Set<String>, rename: String? = null): ReferencePlan {
    val changed = mutableListOf<String>()
    val removed = mutableSetOf<String>()
    val targets = tags - ""
    fun JsonObject.fix(key: String) = if (string(key) in targets) put(key, rename?.let(::JsonPrimitive)) else this
    fun JsonObject.list(key: String): JsonObject {
        if (strings(key).none { it in targets }) return this
        return putStrings(key, strings(key).mapNotNull { if (it in targets) rename else it })
    }
    var result = config
    var routing = config.child("routing")
    if ("balancers" in routing) routing = routing.putArray("balancers",routing.array("balancers").mapNotNull {
        val b = it as? JsonObject ?: return@mapNotNull it
        val next = b.list("selector").fix("fallbackTag")
        if (b != next) changed += "balancer · " + b.string("tag")
        if (b.strings("selector").isNotEmpty() && next.strings("selector").isEmpty()) {
            b.string("tag").takeIf(String::isNotBlank)?.let(removed::add)
            null
        } else next
    })
    if ("rules" in routing) routing = routing.putArray("rules",routing.array("rules").mapIndexedNotNull { index, element ->
        val r = element as? JsonObject ?: return@mapIndexedNotNull element
        var next = r.fix("outboundTag")
        if (r.string("balancerTag") in removed) next = next.put("balancerTag", null)
        if (next != r) {
            changed += "rule #" + (index + 1) + " " + r.string("ruleTag")
            if (next.string("outboundTag").isEmpty() && next.string("balancerTag").isEmpty()) return@mapIndexedNotNull null
        }
        next
    })
    if (routing != config.child("routing")) result = result.put("routing",routing)
    if (removed.isNotEmpty()) result = net.yukh.xui.ui.screen.xrayedit.syncObservatories(result)
    for (key in listOf("observatory","burstObservatory")) {
        if (key in result && result[key] is JsonObject) result = result.put(key,result.child(key).list("subjectSelector"))
    }
    result = result.putArray("outbounds",config.array("outbounds").mapNotNull { item ->
        val ob = item as? JsonObject ?: return@mapNotNull item
        if (rename == null && ob.string("tag") in targets) return@mapNotNull null
        val stream = ob.child("streamSettings")
        val sock = stream.child("sockopt")
        val proxy = ob.child("proxySettings")
        var next = ob
        if (sock.string("dialerProxy") in targets) next = next.put("streamSettings",stream.put("sockopt",sock.fix("dialerProxy")))
        if (proxy.string("tag") in targets) next = next.put("proxySettings",if (rename == null) null else proxy.fix("tag"))
        if (ob != next) changed += "proxy · " + ob.string("tag")
        next
    })
    return ReferencePlan(result,changed)
}
