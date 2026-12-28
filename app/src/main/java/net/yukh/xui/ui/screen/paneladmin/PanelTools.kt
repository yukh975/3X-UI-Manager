package net.yukh.xui.ui.screen.paneladmin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import net.yukh.xui.data.json.*
import net.yukh.xui.data.repo.*
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.*

@Composable
internal fun PinButton(repo: PanelRepository, address: String, port: String, sni: String, accept: (List<String>) -> Unit) {
    key(address, port, sni) {
        val scope = rememberCoroutineScope()
        var error by remember { mutableStateOf("") }
        var hashes by remember { mutableStateOf(emptyList<String>()) }
        val server = address.ifBlank { sni }
        val target = (if (server.contains(':') && !server.startsWith("[")) "[$server]" else server) +
            ":" + (port.toIntOrNull()?.takeIf { it > 0 } ?: 443)
        OutlinedButton(enabled = server.isNotBlank(), onClick = {
            scope.launch { repo.certHash(target,sni).onSuccess { hashes = it }.onFailure { error = it.message.orEmpty() } }
        }) { Text(tr("Get certificate pin") + " · " + target) }
        if (error.isNotEmpty()) Text(error)
        val presented = hashes
        if (presented.isNotEmpty()) ConfirmDialog(tr("Pinned SHA256"), presented.joinToString("\n"), tr("Add"),
            onConfirm = { accept(presented) }, onDismiss = { hashes = emptyList() })
    }
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
internal fun happPreset(): String {
    val preset = """{"Name":"Russia Bypass","GlobalProxy":"true","RouteOrder":"block-proxy-direct",
        "RemoteDNSType":"DoH","RemoteDNSDomain":"https://cloudflare-dns.com/dns-query","RemoteDNSIP":"1.1.1.1",
        "DomesticDNSType":"DoH","DomesticDNSDomain":"https://common.dot.dns.yandex.net/dns-query","DomesticDNSIP":"77.88.8.8",
        "DnsHosts":{"cloudflare-dns.com":"1.1.1.1","common.dot.dns.yandex.net":"77.88.8.8"},
        "DirectSites":["geosite:private","geosite:category-ru","domain:ru","domain:su","domain:xn--p1ai"],
        "DirectIp":["geoip:ru","geoip:private","127.0.0.0/8","10.0.0.0/8","172.16.0.0/12","192.168.0.0/16","169.254.0.0/16","224.0.0.0/4","255.255.255.255"],
        "BlockIp":[],"BlockSites":[],"ProxyIp":[],"ProxySites":[],"DomainStrategy":"IPIfNonMatch","UseChunkFiles":"true","FakeDNS":"false"}"""
    return "happ://routing/onadd/" + kotlin.io.encoding.Base64.encode(Json.parseToJsonElement(preset).toString().toByteArray())
}

internal fun withTrafficEvent(source: JsonObject, key: String, on: Boolean): JsonObject {
    val items = parseCsv(source.string(key)).toMutableSet()
    if (on) items.add("client.traffic.high") else items.remove("client.traffic.high")
    return source.putString(key,items.joinToString(","))
}

@Composable
internal fun PanelTools(repo: PanelRepository, exit: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    var dirty by remember(page) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember(page) { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val saved = tr("Saved")
    val changed = tr("Configuration changed. Reopen.")
    val close = discardGuard(dirty) { if (!busy) exit() }
    fun perform(write: Boolean = false, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = ""
        scope.launch {
            try {
                block()
                if (write) { dirty = false; status = saved; revision++ }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.message ?: "Error" }
            finally { busy = false }
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().imePadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(close) { Text(tr("Close")) }
            val sections = listOf("Subscriptions and alerts","Subscription hosts","Subscription balancers","Inherited rules","PIA").map { tr(it) }
            LabeledDropdown(tr("Section"),sections[page],sections,!dirty && !busy) { page = sections.indexOf(it) }
            if (status.isNotEmpty()) Text(status)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            key(page, revision) {
                var raw by remember { mutableStateOf<JsonObject?>(null) }
                var list by remember { mutableStateOf(emptyList<JsonObject>()) }
                var original by remember { mutableStateOf<JsonObject?>(null) }
                var pending by remember { mutableStateOf<JsonObject?>(null) }
                var confirm by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    perform {
                        require(panelVersionAtLeast(repo.panelVersion(),3,13,0)) { "3X-UI ≥ 3.13.0" }
                        when (page) {
                            0 -> { raw = repo.getRawSettings().getOrThrow(); pending = raw }
                            1 -> list = repo.hosts().getOrThrow().orEmpty()
                            2 -> list = repo.subBalancers().getOrThrow().orEmpty()
                            3 -> list = repo.masterRules().getOrThrow().orEmpty()
                            4 -> raw = repo.pia("data",buildJsonObject {}).getOrThrow() ?: buildJsonObject {}
                        }
                    }
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (page == 0) {
                        TextButton({ clip.setText(AnnotatedString(repo.mcpEndpoint())) }) { Text(tr("Copy MCP address")) }
                        pending?.let { data ->
                            fun edit(next: JsonObject) { pending = next; dirty = next != raw }
                            SectionTitle(tr("Traffic spike alerts"))
                            for ((k,label) in listOf("clientTrafficAlertMB" to "Traffic (MB)", "clientTrafficAlertMinutes" to "Window (minutes)")) {
                                Field(tr(label), data.string(k), numeric = true) { v ->
                                    if (v.isBlank()) edit(data.put(k,null)) else v.toIntOrNull()?.let { edit(data.putInt(k,it)) }
                                }
                            }
                            for ((channel,prefix) in listOf("Telegram" to "tg","Discord" to "discord","Email" to "smtp","WeChat" to "wechat")) {
                                val k = prefix + "EnabledEvents"
                                SwitchRow(channel,"client.traffic.high" in parseCsv(data.string(k))) { edit(withTrafficEvent(data,k,it)) }
                            }
                            SectionTitle(tr("Subscriptions"))
                            SwitchRow(tr("Allow manual profiles on the HWID page and in Telegram"),data.bool("subHwidManualImportOnPage")) {
                                edit(data.putBool("subHwidManualImportOnPage",it))
                            }
                            if (data.bool("subHwidManualImportOnPage")) Text(tr("Anyone with the link may copy manual profiles."))
                            SwitchRow(tr("Detect Incy"),data.bool("subIncyAppAutoDetect")) { edit(data.putBool("subIncyAppAutoDetect",it)) }
                            SwitchRow(tr("Happ routing"),data.bool("subEnableRouting")) { edit(data.putBool("subEnableRouting",it)) }
                            Field(tr("Routing preset"),data.string("subRoutingRules")) { edit(data.putString("subRoutingRules",it)) }
                            OutlinedButton({ edit(data.putString("subRoutingRules",happPreset()).putBool("subEnableRouting",true)) }) {
                                Text("Happ · Russia Bypass")
                            }
                            LabeledDropdown(tr("Panel inbound order"),data.string("inboundListOrder"),listOf("id","remark","port","protocol","subSortIndex")) {
                                edit(data.putString("inboundListOrder",it))
                            }
                            Button(enabled = dirty && !busy && data.int("clientTrafficAlertMB") in 0..104857600 &&
                                data.int("clientTrafficAlertMinutes") in 0..1440, onClick = {
                                perform(true) {
                                    val before = checkNotNull(raw)
                                    val latest = repo.getRawSettings().getOrThrow()
                                    val keys = data.keys.filter { data[it] != before[it] }
                                    require(keys.all { latest[it] == before[it] }) { changed }
                                    repo.updateSettings(JsonObject(latest + data.filterKeys { it in keys })).getOrThrow()
                                }
                            }) { Text(tr("Save")) }
                        }
                    }
                    if (page in 1..3 && pending == null && !busy) {
                        if (page == 1) OutlinedButton({
                            pending = buildJsonObject { put("security","same"); put("port",0) }
                            dirty = true
                        }) { Text(tr("Add host")) }
                        if (list.isEmpty()) Text(tr("No entries"))
                        list.forEach { row ->
                            OutlinedButton({ original = row; pending = row }) {
                                Text(row.string("remark").ifBlank { row.string("masterGuid") } + " " + row.string("strategy"))
                            }
                        }
                    }
                    if (page in 1..3) pending?.let { obj ->
                        val group = obj.string("groupId")
                        fun edit(next: JsonObject) { pending = next; dirty = next != original }
                        when (page) {
                            1 -> HostFields(repo,obj,::edit)
                            2 -> {
                                Text(obj.string("remark") + " · " + obj.string("strategy"))
                                val probe = obj.child("observatory")
                                if (obj.string("strategy") in listOf("leastPing","leastLoad")) {
                                    for (key in listOf("destination","interval","sampling")) {
                                        Field(tr(key),probe.string(key)) { value ->
                                            val next = when {
                                                value.isBlank() -> probe.put(key,null)
                                                key == "sampling" -> probe.putInt(key,value.toIntOrNull() ?: 0)
                                                else -> probe.putString(key,value)
                                            }
                                            edit(obj.put("observatory",next))
                                        }
                                    }
                                }
                            }
                            3 -> { Text(obj.string("masterGuid")); Text(obj.string("rules")) }
                        }
                        if (page != 3) Button(enabled = !busy && dirty, onClick = {
                            perform(true) {
                                if (page == 1) repo.writeHost(group,obj).getOrThrow()
                                else {
                                    val values = listOf("remark","strategy","sortOrder","enabled").associateWith { obj.string(it) }.toMutableMap()
                                    for (field in listOf("memberWeights","observatory")) {
                                        if (obj.child(field).isNotEmpty()) values[field] = obj.child(field).toString()
                                    }
                                    repo.saveProbe(requireNotNull(obj.int("id")),obj.array("inboundIds").map { it.jsonPrimitive.int },values).getOrThrow()
                                }
                            }
                        }) { Text(tr("Save")) }
                        if ((page == 1 && group.isNotBlank()) || page == 3) {
                            TextButton({ confirm = true }) { Text(tr("Delete")) }
                            if (confirm) ConfirmDialog(tr("Delete"),obj.string("remark").ifBlank { obj.string("masterGuid") },tr("Delete"),
                                onConfirm = {
                                    confirm = false
                                    perform(true) {
                                        if (page == 1) repo.deleteHost(group).getOrThrow()
                                        else repo.removeMaster(obj.string("masterGuid")).getOrThrow()
                                    }
                                },onDismiss = { confirm = false },destructive = true)
                        }
                        TextButton({ pending = null; original = null; dirty = false }) { Text(tr(if (dirty) "Discard" else "Back")) }
                    }
                    if (page == 4) raw?.let { account ->
                        var username by remember { mutableStateOf("") }
                        var password by remember { mutableStateOf("") }
                        var auto by remember { mutableStateOf(false) }
                        val renew = tr("Automatic token renewal")
                        Text(renew + " · " + account.bool("autoRenew"))
                        Field(tr("Username"),username) { username = it }
                        FormTextField(password,{ password = it },label = tr("Password"),visualTransformation = PasswordVisualTransformation())
                        SwitchRow(renew,auto) { auto = it }
                        if (auto) Text(tr("Requires encrypted password storage on the panel."))
                        Button(enabled = !busy && username.isNotBlank() && password.isNotBlank(), onClick = {
                            val form = buildJsonObject { put("username",username); put("password",password); put("autoRenew",auto) }
                            password = ""
                            perform(true) { repo.pia("reg",form).getOrThrow() }
                        }) { Text(tr("Sign in")) }
                        if (account.bool("autoRenew")) TextButton({ perform(true) { repo.pia("disableRenewal",buildJsonObject {}).getOrThrow() } }) {
                            Text(tr("Disable renewal"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostFields(repo: PanelRepository, obj: JsonObject, edit: (JsonObject) -> Unit) {
    for (key in listOf("remark","serverDescription","sni","hostHeader","path")) {
        Field(tr(key),obj.string(key)) { edit(obj.putString(key,it)) }
    }
    var ids by remember { mutableStateOf(obj.array("inboundIds").joinToString()) }
    Field(tr("Inbound IDs"),ids) { text ->
        if (text.all { it.isDigit() || it in ", " }) {
            ids = text
            edit(obj.putArray("inboundIds",parseCsv(text).mapNotNull { it.toIntOrNull()?.let(::JsonPrimitive) }))
        }
    }
    for (key in listOf("hosts","tags","pinnedPeerCertSha256")) {
        var text by remember(obj.strings(key)) { mutableStateOf(obj.strings(key).joinToString(",")) }
        Field(tr(key),text) { value ->
            text = value
            edit(obj.putStrings(key,value.split(",").map { it.trim() }.let { if (value.isBlank()) emptyList() else it }))
        }
    }
    Field(tr("Port"),obj.string("port"),true) { edit(obj.putInt("port",it.toIntOrNull() ?: 0)) }
    SwitchRow(tr("Enabled"),!obj.bool("isDisabled")) { edit(obj.putBool("isDisabled",!it)) }
    val sock = remember(obj) { runCatching { Json.parseToJsonElement(obj.string("sockoptParams").ifBlank { "{}" }).jsonObject }.getOrNull() }
    if (sock != null) Field("dialerProxy",sock.string("dialerProxy")) {
        edit(obj.putString("sockoptParams",(if (it.isEmpty()) sock.put("dialerProxy",null) else sock.putString("dialerProxy",it)).toString()))
    }
    PinButton(repo,obj.strings("hosts").firstOrNull().orEmpty(),obj.string("port"),obj.string("sni")) {
        edit(obj.putStrings("pinnedPeerCertSha256",(obj.strings("pinnedPeerCertSha256") + it).distinct()))
    }
}
