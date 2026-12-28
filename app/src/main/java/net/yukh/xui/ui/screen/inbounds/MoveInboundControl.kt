package net.yukh.xui.ui.screen.inbounds

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import net.yukh.xui.data.api.dto.Node
import net.yukh.xui.data.json.int
import net.yukh.xui.data.json.string
import net.yukh.xui.i18n.tr

internal data class MoveDialogState(
    val origin: Int,
    val status: JsonObject? = null,
    val preview: JsonObject? = null,
) {
    val phase: String get() = status?.string("phase").orEmpty()
    val canPlan: Boolean get() = status == null || phase == "completed" || phase == "cancelled"

    // A reservation consumes its preview. Polls can also observe moves made by another client.
    fun withStatus(next: JsonObject?): MoveDialogState {
        val current = when (next?.string("phase")) {
            "completed" -> next.int("targetNodeId")
            "cancelled" -> next.int("sourceNodeId")
            else -> null
        }
        return MoveDialogState(current ?: origin, next)
    }

    fun destinations(nodes: List<Node>): Map<Int, String> = buildMap {
        if (origin != 0) put(0, "Master")
        for (node in nodes) {
            if (node.enable && !node.transitive && node.id != origin) {
                put(node.id, node.remark.ifBlank { node.name } + " #" + node.id)
            }
        }
    }

    fun reservation(): JsonObject? {
        val plan = preview ?: return null
        val target = plan.int("targetNodeId") ?: return null
        val digest = plan.string("snapshotDigest")
        if (!canPlan || plan.int("sourceNodeId") != origin || target == origin || digest.isBlank()) return null
        return buildJsonObject {
            put("destinationId", target)
            put("snapshotDigest", digest)
        }
    }
}

@Composable
internal fun MoveInboundControl(state: InboundEditorState, vm: InboundsViewModel) {
    if (state.loaded?.protocol !in setOf("vless", "vmess", "trojan", "shadowsocks", "http", "mixed",
            "tunnel", "wireguard", "hysteria", "masque", "tun")) return
    var open by remember(state.id) { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }) { Text(tr("Move inbound")) }
    if (!open) return
    val id = state.id
    val origin = state.loaded?.nodeId ?: 0
    var nodes by remember { mutableStateOf(emptyList<Node>()) }
    var move by remember(id, origin) { mutableStateOf(MoveDialogState(origin)) }
    val status = move.status
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var enroll by remember { mutableStateOf<Int?>(null) }
    var enrolled by remember { mutableStateOf(setOf<Int>()) }
    val phase = move.phase
    val operation = status?.string("operationId").orEmpty()
    val canCancel = phase == "reserved" || phase == "aborting" ||
        (phase == "recovery_required" && status?.string("step") in setOf(
            "reserve_source", "reserve_destination", "capture_source", "stage_destination", "validate_destination",
        ))
    suspend fun refresh() {
        vm.moveStatus(id).onSuccess { move = move.withStatus(it) }.onFailure { error = it.message }
    }
    LaunchedEffect(id) {
        refresh()
        vm.destinations().onSuccess { nodes = it }.onFailure { error = it.message }
        busy = false
    }
    LaunchedEffect(phase, error, busy) {
        if (!busy && phase in setOf("executing", "cleanup_pending", "aborting") && error == null) {
            while (true) {
                delay(2500)
                refresh()
            }
        }
    }
    fun close() {
        if (busy) return
        open = false
        if (status != null) {
            vm.closeEditor()
            vm.load(force = true)
        }
    }
    fun request(action: String, destination: Int? = null) {
        if (busy) return
        val body = when (action) {
            "preview" -> buildJsonObject { put("destinationId", requireNotNull(destination)) }
            "reserve" -> move.reservation() ?: return
            else -> null
        }
        move = move.copy(preview = null)
        busy = true
        error = null
        scope.launch {
            try {
                if (body != null) {
                    val result = if (action == "preview") vm.previewMove(id, body) else vm.reserveMove(id, body)
                    result.onSuccess {
                        move = if (action == "preview") move.copy(preview = it) else move.withStatus(it)
                    }.onFailure {
                        error = it.message
                        refresh()
                    }
                } else {
                    if (action != "refresh") vm.changeMove(operation, action).onFailure { error = it.message }
                    refresh()
                }
            } finally {
                busy = false
            }
        }
    }
    enroll?.let { target ->
        AlertDialog(onDismissRequest = { enroll = null }, title = { Text(tr("Register node") + " #$target") },
            text = { Text(tr("Allow this panel to coordinate moves on the node using its node-admin credential?")) },
            confirmButton = { TextButton(onClick = {
                enroll = null
                busy = true
                error = null
                move = move.copy(preview = null)
                scope.launch {
                    try {
                        vm.repo.enrollMove(target).onSuccess { enrolled += target }.onFailure { error = it.message }
                        refresh()
                    } finally { busy = false }
                }
            }) { Text(tr("Register node")) } }, dismissButton = { TextButton({ enroll = null }) { Text(tr("Cancel")) } })
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(tr("Move inbound")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Uses saved settings. Enable the inbound manually at the destination after moving."))
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (phase.isNotBlank()) {
                    Text(phase + " " + status?.string("step").orEmpty())
                    Text("#" + status?.string("sourceNodeId") + " → #" + status?.string("targetNodeId"))
                }
                if (move.canPlan) {
                    if (error != null) Text(tr("Check node permissions, registration, port conflicts and dependencies."))
                    nodes.filter { it.enable && !it.transitive }.forEach { node ->
                        TextButton(enabled = !busy && node.id !in enrolled, onClick = { enroll = node.id }) {
                            Text(tr(if (node.id in enrolled) "Registered" else "Register node") + " #" + node.id + " " + node.remark)
                        }
                    }
                }
                if (move.canPlan && error == null) {
                    move.destinations(nodes).forEach { (key, name) ->
                        TextButton(enabled = !busy, onClick = { request("preview", key) }) { Text("→ " + name) }
                    }
                    move.preview?.let { plan ->
                        Text(plan.string("sourceName") + " " + plan.string("sourceAddress") + " → " +
                            plan.string("targetName") + " " + plan.string("targetAddress"))
                        Text(tr("Port") + " " + plan.string("port") + " · " + tr("Clients") + " " + plan.string("clientCount"))
                        Button(enabled = !busy && move.reservation() != null,
                            onClick = { request("reserve") }) { Text(tr("Reserve move")) }
                    }
                } else if (operation.isNotBlank() && error == null) {
                    if (phase == "reserved") {
                        Button(enabled = !busy, onClick = { request("start") }) { Text(tr("Start move")) }
                    }
                    if (canCancel) {
                        OutlinedButton(enabled = !busy, onClick = { request("cancel") }) { Text(tr("Cancel move")) }
                    }
                    if (phase == "recovery_required") {
                        Button(enabled = !busy, onClick = { request("recover") }) { Text(tr("Recover move")) }
                    }
                }
                TextButton(enabled = !busy, onClick = { request("refresh") }) { Text(tr("Refresh")) }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = ::close) { Text(tr("Close")) } },
    )
}
