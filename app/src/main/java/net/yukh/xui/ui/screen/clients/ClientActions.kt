package net.yukh.xui.ui.screen.clients

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import net.yukh.xui.data.json.*
import net.yukh.xui.data.repo.PanelRepository
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.ConfirmDialog

@Composable
internal fun LookupSelected(repo: PanelRepository, emails: Set<String>) {
    var result by remember(emails) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    TextButton(enabled = emails.size in 1..1000, onClick = {
        scope.launch {
            repo.subLookup(emails.toList()).onSuccess { identities ->
                result = identities.mapNotNull { row -> repo.getSubscriptionUrl(row)?.let { row.email + " · " + it } }.joinToString("\n")
            }.onFailure { result = it.message.orEmpty() }
        }
    }) { Text(tr("Subscription links")) }
    if (result.isNotEmpty()) AlertDialog(onDismissRequest = { result = "" }, title = { Text(tr("Subscription links")) },
        text = { LazyColumn { items(result.lines()) { Text(it) } } },
        confirmButton = { TextButton({ clip.setText(AnnotatedString(result)); result = "" }) { Text(tr("Copy")) } },
        dismissButton = { TextButton({ result = "" }) { Text(tr("Close")) } })
}

@Composable
internal fun OrphanAudit(repo: PanelRepository, ready: () -> Unit) {
    var report by remember { mutableStateOf<JsonObject?>(null) }
    var summary by remember { mutableStateOf<JsonObject?>(null) }
    var cursor by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(cursor) {
        repo.unattached(cursor).onSuccess {
            report = it
            if (cursor == 0) summary = it.child("summary")
            if ((summary?.int("totalUnattached") ?: 0) > 0) ready()
        }.onFailure { error = it.message.orEmpty() }
    }
    if (error.isNotEmpty()) Text(error)
    summary?.let { Text(tr("Unbound / active / with traffic") + " · " +
        listOf("totalUnattached","enabledCount","withTrafficCount").joinToString(" / ") { k -> it.string(k) }) }
    report?.let { page ->
        LazyColumn(Modifier.heightIn(max = 180.dp)) {
            items(page.array("items")) { row -> Text("#" + row.jsonObject.string("id") + " · " + row.jsonObject.string("reason")) }
        }
        if (page.bool("hasMore")) TextButton({ cursor = page.int("nextCursor") ?: 0 }) { Text(tr("Next")) }
    }
}

internal fun detachBody(id: Int, ids: Set<Int>, token: String?, job: String): JsonObject {
    require(id > 0 && (if (token != null) token.isNotBlank() && ids.isEmpty() else ids.isNotEmpty() && ids.all { it > 0 }))
    return buildJsonObject {
        put("requestId",job)
        put("inboundIds",JsonArray(listOf(JsonPrimitive(id))))
        put("selection",buildJsonObject {
            if (token != null) { put("mode","allMatching"); put("scopeToken",token) }
            else { put("mode","explicit"); put("clientIds",JsonArray(ids.map(::JsonPrimitive))) }
        })
    }
}

@Composable
internal fun DetachControl(id: Int, repo: PanelRepository, done: () -> Unit) {
    var open by remember(id) { mutableStateOf(false) }
    OutlinedButton({ open = true }) { Text(tr("Detach clients")) }
    if (!open) return
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(mapOf<Int,String>()) }
    var count by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<JsonObject?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var job by remember { mutableStateOf("") }
    var complete by remember { mutableStateOf(false) }
    LaunchedEffect(page,token) {
        data = null
        repo.candidates(id,page,token).onSuccess { data = it }.onFailure { progress = it.message.orEmpty() }
    }
    fun close() { if (!busy) { open = false; if (job.isNotEmpty()) done() } }
    val label = tr("Detached / skipped / errors")
    val pending = tr("Pending")
    fun submit() {
        confirm = false
        busy = true
        scope.launch {
            try {
                if (job.isEmpty()) {
                    val request = java.util.UUID.randomUUID().toString()
                    repo.detachMany(detachBody(id,picked.keys,token,request)).getOrThrow()
                    job = request
                }
                while (isActive) {
                    val state = repo.progress(job).getOrThrow()
                    progress = state.string("processed") + " / " + state.string("total")
                    if (!state.bool("running")) {
                        val result = state.child("result")
                        progress = state.string("error").ifBlank {
                            label + " · " + listOf("detached","skipped","errors").joinToString(" / ") { result.string(it) } +
                                if (result.bool("nodePending")) " · $pending" else ""
                        }
                        complete = true
                        break
                    }
                    delay(1000)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { progress = e.message.orEmpty() }
            finally { busy = false }
        }
    }
    val size = if (token != null) count else picked.size
    AlertDialog(onDismissRequest = ::close, title = { Text(tr("Detach clients") + " · " + size) }, text = {
        Column {
            Text(tr("Keep client accounts and traffic counters."))
            if (busy) LinearProgressIndicator()
            Text(progress)
            if (job.isEmpty()) {
                TextButton(enabled = !busy,onClick = {
                    if (token != null) token = null else {
                        busy = true
                        scope.launch {
                            repo.freeze(id).onSuccess {
                                count = it.int("total") ?: 0
                                token = it.string("scopeToken").takeIf(String::isNotBlank)
                                picked = emptyMap()
                                page = 1
                            }.onFailure { progress = it.message.orEmpty() }
                            busy = false
                        }
                    }
                }) { Text(tr(if (token == null) "Freeze all current members" else "Clear selection")) }
                data?.let { list ->
                    Row {
                        TextButton({ page-- },enabled = page > 1 && !busy) { Text("‹") }
                        Text(tr("Page") + " " + page)
                        TextButton({ page++ },enabled = page*100 < (list.int("total") ?: 0) && !busy) { Text("›") }
                    }
                    LazyColumn(Modifier.heightIn(max = 240.dp)) {
                        items(list.array("items")) { item ->
                            val row = item.jsonObject
                            val key = row.int("id") ?: return@items
                            Row {
                                Checkbox(if (token == null) key in picked else row.bool("inScope"),enabled = token == null && !busy,
                                    onCheckedChange = { picked = if (it) picked + (key to row.string("email")) else picked - key })
                                Text(row.string("email"))
                            }
                        }
                    }
                }
            }
        }
    },confirmButton = {
        if (!complete) TextButton(enabled = !busy && size > 0,onClick = { if (job.isEmpty()) confirm = true else submit() }) {
            Text(tr(if (job.isEmpty()) "Detach clients" else "Refresh"))
        }
    },dismissButton = { TextButton(::close,enabled = !busy) { Text(tr("Close")) } })
    if (confirm) ConfirmDialog(tr("Detach clients") + " · " + size,
        "#" + id + "\n" + picked.values.take(8).joinToString("\n") + "\n" + tr("Keep client accounts and traffic counters."),
        tr("Confirm"),onConfirm = ::submit,onDismiss = { confirm = false })
}
