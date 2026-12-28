package net.yukh.xui.ui.screen.nodes

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.api.dto.Node
import net.yukh.xui.data.json.*
import net.yukh.xui.data.json.string
import net.yukh.xui.i18n.tr

private val routingJson = Json { prettyPrint = true }

@Composable
internal fun SharedRoutingDialog(nodes: List<Node>, vm: NodesViewModel, close: () -> Unit) {
    var current by remember { mutableStateOf<JsonObject?>(null) }
    var rules by remember { mutableStateOf("") }
    var targets by remember { mutableStateOf(emptySet<Int>()) }
    var savedTargets by remember { mutableStateOf(emptySet<Int>()) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val changed = tr("Configuration changed. Reopen.")
    fun accept(result: Result<JsonObject>) {
        result.onSuccess { config ->
            current = config
            savedTargets = config.array("nodeIds").mapNotNull { (it as? JsonPrimitive)?.intOrNull }.toSet()
            targets = savedTargets
            rules = routingJson.encodeToString(JsonArray.serializer(), config.array("rules"))
        }.onFailure { error = it.message }
        busy = false
    }
    LaunchedEffect(Unit) { accept(vm.sharedRouting()) }
    val parsed = remember(rules) { runCatching { Json.parseToJsonElement(rules).jsonArray }.getOrNull() }
    val valid = parsed != null && parsed.all { it is JsonObject }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(tr("Shared routing")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Requires admin or node-admin. Nodes skip rules with missing outbounds. Deselecting removes shared rules."))
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                current?.let { config ->
                    if (valid && !busy) {
                        fun replace(index: Int, item: JsonObject?) {
                            val list = parsed.toMutableList()
                            if (item == null) list.removeAt(index) else list[index] = item
                            rules = JsonArray(list).toString()
                        }
                        parsed.forEachIndexed { index, element ->
                            val r = element.jsonObject
                            Text("#" + (index + 1))
                            for (key in listOf("domain","ip","inboundTag")) {
                                net.yukh.xui.ui.components.Field(key, r.strings(key).joinToString()) { v ->
                                    replace(index, if (v.isBlank()) r.put(key,null) else r.putStrings(key,v.split(",").map { it.trimStart() }))
                                }
                            }
                            for (key in listOf("port","network","outboundTag","balancerTag")) {
                                net.yukh.xui.ui.components.Field(key,r.string(key)) { v ->
                                    replace(index, if (v.isEmpty()) r.put(key,null) else r.putString(key,v))
                                }
                            }
                            TextButton({ replace(index,null) }) { Text(tr("Delete")) }
                        }
                        TextButton({ rules = JsonArray(parsed + listOf(buildJsonObject { put("type","field") })).toString() }) { Text(tr("Add rule")) }
                    }
                    FormTextField(value = rules, onValueChange = { rules = it }, enabled = !busy,
                        isError = !valid, label = "rules · JSON", maxLines = 10)
                    for (node in nodes.filter { !it.transitive }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(node.id in targets, enabled = !busy, onCheckedChange = { checked ->
                                targets = if (checked) targets + node.id else targets - node.id
                            })
                            Column {
                                Text(node.remark.ifBlank { node.name })
                                if (node.id in savedTargets) {
                                    val applied = node.routingHash.isNotBlank() && node.routingHash == config.string("hash")
                                    Text(if (node.routingError.isNotBlank()) node.routingError else tr(if (applied) "Applied" else "Pending"))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid && !busy && current != null, onClick = {
                val rulesToSave = parsed ?: return@TextButton
                val body = buildJsonObject {
                    put("rules", rulesToSave)
                    put("nodeIds", JsonArray(targets.map { JsonPrimitive(it) }))
                }
                busy = true
                error = null
                scope.launch {
                    val latest = vm.sharedRouting()
                    if (latest.isFailure || latest.getOrNull() != current) {
                        error = latest.exceptionOrNull()?.message ?: changed
                        busy = false
                    } else accept(vm.saveRouting(body))
                }
            }) { Text(tr("Save")) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text(tr("Close")) } },
    )
}
