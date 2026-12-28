package net.yukh.xui.ui.components

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.serialization.json.*
import net.yukh.xui.data.json.*
import net.yukh.xui.i18n.tr

internal fun validAlphabet(value: String): Boolean = value.isBlank() ||
    (value.matches(Regex("[A-Za-z0-9]{32}")) && value.lowercase().toSet().size == 32)

internal fun validRange(value: String): Boolean {
    val bounds = value.split('-').map { it.toIntOrNull() ?: return false }
    return bounds.size in 1..2 && bounds.first() >= 0 && bounds.last() >= bounds.first()
}

@Composable
private fun StringsField(key: String, obj: JsonObject, set: (JsonObject) -> Unit) {
    var text by remember { mutableStateOf(obj.strings(key).joinToString()) }
    Field(key,text) { text = it; set(obj.putStrings(key,parseCsv(it))) }
}

@Composable
private fun RecordFields(obj: JsonObject, fields: List<String>, set: (JsonObject) -> Unit) {
    fields.forEach { key ->
        val value = obj.string(key)
        val edit: (String) -> Unit = { set(if (it.isEmpty()) obj.put(key,null) else obj.putString(key,it)) }
        when (key) {
            "password" -> FormTextField(value,edit,label = tr("Password"),singleLine = true,visualTransformation = PasswordVisualTransformation())
            "direction" -> LabeledDropdown(key,value,listOf("c2s","s2c"),onSelect = edit)
            else -> Field(key,value,onChange = edit)
        }
        if (key == "alphabet" && !validAlphabet(value)) Text(tr("Use 32 unique letters or digits."),color = MaterialTheme.colorScheme.error)
        if (key in listOf("length","delay") && value.isNotBlank() && !validRange(value))
            Text(tr("Enter a number or range, e.g. 50-150."),color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Records(parent: JsonObject, key: String, defaults: JsonObject, change: (JsonObject) -> Unit,
    fields: @Composable (JsonObject, (JsonObject) -> Unit) -> Unit) {
    val list = parent.array(key)
    fun update(items: List<JsonElement>) = change(if (items.isEmpty()) parent.put(key,null) else parent.putArray(key,items))
    list.forEachIndexed { index, row ->
        val obj = row as? JsonObject ?: return@forEachIndexed
        Text("$key #" + (index+1))
        fields(obj) { next -> update(list.toMutableList().also { it[index] = next }) }
        TextButton({ update(list.filterIndexed { i,_ -> i != index }) }) { Text(tr("Delete") + " · $key") }
    }
    OutlinedButton({ update(list + listOf(defaults)) }) { Text("+ $key") }
}

@Composable
internal fun MaskFields(stream: JsonObject, inbound: Boolean, set: (JsonObject) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    TextButton({ expanded = !expanded }) { Text("FinalMask · " + if (expanded) "−" else "+") }
    if (!expanded) return
    val masks = stream.child("finalmask")
    for (transport in listOf("tcp","udp")) {
        val list = masks.array(transport)
        fun update(items: List<JsonElement>) {
            val next = if (items.isEmpty()) masks.put(transport,null) else masks.putArray(transport,items)
            set(stream.put("finalmask",next.takeIf { it.isNotEmpty() }))
        }
        val kinds = if (transport == "tcp") listOf("xmc","proxy-protocol") else if (inbound) listOf("xdns") else listOf("xdns","turn")
        list.forEachIndexed { index, element ->
            val mask = element.asObject()
            val type = mask.string("type")
            if (type !in kinds) return@forEachIndexed
            val s = mask.child("settings")
            fun write(obj: JsonObject) = update(list.toMutableList().also { it[index] = mask.put("settings",obj) })
            SectionTitle("$transport · $type")
            when (type) {
                "proxy-protocol" -> LabeledDropdown("Version",s.string("version"),listOf("1","2")) { write(s.putInt("version",it.toInt())) }
                "turn" -> Records(s,"servers",buildJsonObject {},::write) { row, edit ->
                    RecordFields(row,listOf("server","username","password"),edit)
                }
                "xdns" -> Records(s,"domains",buildJsonObject {},::write) { row, edit ->
                    StringsField("names",row,edit)
                    RecordFields(row,listOf("alphabet"),edit)
                }
                "xmc" -> {
                    RecordFields(s,listOf("hostname"),::write)
                    SwitchRow("Yggdrasil", "yggdrasil" in s) { on ->
                        write(if (on) s.put("profiles",null).put("password",null).put("yggdrasil",buildJsonObject { put("api","") })
                            else s.put("yggdrasil",null))
                    }
                    if ("yggdrasil" in s) {
                        val login = s.child("yggdrasil")
                        RecordFields(login,listOf("api","username","password","player")) { write(s.put("yggdrasil",it)) }
                        if (inbound) StringsField("allow",login) { write(s.put("yggdrasil",it)) }
                    } else {
                        RecordFields(s,listOf("password"),::write)
                        Records(s,"profiles",buildJsonObject {},::write) { profile, edit ->
                            RecordFields(profile,listOf("username","uuid","texturesValue","texturesSignature"),edit)
                        }
                    }
                    SwitchRow("Padding",!s.bool("noPadding")) { write(s.putBool("noPadding",!it)) }
                    if (!s.bool("noPadding")) Records(s,"paddings",buildJsonObject { put("direction","c2s"); put("length","44") },::write) { row, edit ->
                        RecordFields(row,listOf("direction","length","delay"),edit)
                    }
                }
            }
            TextButton({ update(list.filterIndexed { i,_ -> i != index }) }) { Text(tr("Delete") + " · $type") }
        }
        kinds.forEach { kind ->
            OutlinedButton({ update(list + listOf(buildJsonObject {
                put("type",kind)
                put("settings",buildJsonObject { if (kind == "proxy-protocol") put("version",2) })
            })) }) { Text("+ " + transport.uppercase() + " · " + kind) }
        }
    }
}

@Composable
internal fun FirewallFields(settings: JsonObject, set: (JsonObject) -> Unit) {
    SectionTitle("Freedom · Firewall")
    Records(settings,"finalRules",buildJsonObject { put("action","allow") },set) { rule,edit ->
        LabeledDropdown("Action",rule.string("action"),listOf("allow","block")) { edit(rule.putString("action",it)) }
        StringsField("ip",rule,edit)
        RecordFields(rule,listOf("network","port"),edit)
        if (rule.string("action") == "block") {
            LabeledDropdown("replyType",rule.string("replyType"),listOf("none","http","custom")) { edit(rule.putString("replyType",it)) }
            if (rule.string("replyType") == "custom") RecordFields(rule,listOf("customResponseData"),edit)
        }
    }
}
