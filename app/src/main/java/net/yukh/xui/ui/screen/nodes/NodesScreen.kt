package net.yukh.xui.ui.screen.nodes

import net.yukh.xui.ui.format.formatTimestamp
import androidx.core.content.edit
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.xui.data.api.dto.Node
import net.yukh.xui.data.repo.ServerTraffic
import net.yukh.xui.i18n.tr
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.ui.components.PanelFeatureUnsupported
import net.yukh.xui.ui.format.formatBytes
import net.yukh.xui.ui.format.formatSpeed
import net.yukh.xui.ui.format.LocalSpeedInBits
import kotlinx.coroutines.delay
import net.yukh.xui.ui.format.formatPercent
import net.yukh.xui.ui.format.formatUptime
import net.yukh.xui.data.json.string
import net.yukh.xui.data.json.boolOrNull
import net.yukh.xui.ui.screen.dashboard.BUCKET_OPTIONS
import net.yukh.xui.ui.screen.dashboard.ChartSeries
import net.yukh.xui.ui.screen.dashboard.MetricBlock
import net.yukh.xui.ui.screen.dashboard.MetricChartState
import net.yukh.xui.ui.screen.dashboard.MetricHistoryDialog

@Composable
fun NodesScreen(
    vm: NodesViewModel = hiltViewModel(),
    showAddButton: Boolean = true,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val language = LocalAppLanguage.current
    var metricSelection by remember(state.panel3120, state.items.map { it.id }) {
        mutableStateOf<Pair<Int, MetricBlock>?>(null)
    }
    var routing by remember(state.panel3130) { mutableStateOf(false) }
    if (routing) SharedRoutingDialog(state.items, vm) { routing = false }
    var pendingUpdate by remember { mutableStateOf<Int?>(null) }
    var pendingRestart by remember { mutableStateOf<Pair<Node, Boolean>?>(null) }

    LaunchedEffect(state.panel3120) {
        if (state.panel3120) {
            while (true) {
                delay(5_000)
                vm.refreshLiveNodes()
            }
        } else {
            pendingRestart = null
        }
    }

    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(state.transientMessage) {
        state.transientMessage?.let {
            snackbarHostState.showSnackbar(tr(language, it))
            vm.dismissMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (state.loading) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        } else {
            // Swipe down anywhere on the list to refresh node statuses, mirroring
            // the Dashboard's pull-to-refresh.
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = { vm.load(force = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    state.error != null && state.items.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }

                    state.unsupported -> PanelFeatureUnsupported(tr("Nodes"))


                    state.items.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            Icons.Outlined.Hub,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            tr("No nodes. Tap + to add a remote panel."),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (showAddButton) 88.dp else 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.panel3130) item {
                            Column {
                                state.fleet?.let { fleet ->
                                    val online = if (fleet.boolOrNull("onlineComplete") == false) "—" else fleet.string("onlineCount")
                                    Text(tr("Clients") + " " + fleet.string("clientCount") + " · " + tr("Online") + " " + online)
                                }
                                val live = state.items.filter { node ->
                                    node.enable && node.online && !node.transitive &&
                                        node.heartbeatAgeMillis?.let { it in 0L until 30_000L } == true
                                }
                                if (live.isNotEmpty()) {
                                    val bits = LocalSpeedInBits.current
                                    val up = live.mapNotNull { if ("netUp" in it.unavailableMetrics) null else it.netUp }
                                    val down = live.mapNotNull { if ("netDown" in it.unavailableMetrics) null else it.netDown }
                                    val upload = if (up.size == live.size) formatSpeed(up.sum(), bits) else "—"
                                    val download = if (down.size == live.size) formatSpeed(down.sum(), bits) else "—"
                                    Text(tr("Nodes") + " ↑ $upload · ↓ $download")
                                }
                                TextButton(onClick = { routing = true }) { Text(tr("Shared routing")) }
                            }
                        }
                        items(state.items, key = { it.id }) { node ->
                            NodeRow(
                                node = node,
                                latestVersion = state.latestVersion,
                                traffic = state.trafficByNode[node.id],
                                updating = node.id in state.updatingIds || node.id in state.restartingIds,
                                liveNodes = state.panel3120,
                                onRestart = { panel -> pendingRestart = node to panel },
                                onUpdate = { pendingUpdate = node.id },
                                onMetric = { block -> metricSelection = node.id to block },
                                onClick = { vm.openEditEditor(node.id) },
                            )
                        }
                    }
                }
            }
        }

        if (showAddButton) {
            FloatingActionButton(
                onClick = vm::openCreateEditor,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) { Icon(Icons.Filled.Add, contentDescription = tr("Add node")) }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) { Snackbar { Text(it.visuals.message) } }
    }

    metricSelection?.let { (id, block) ->
        val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("chart", 0)
        var bucket by remember(id, block) { mutableIntStateOf(prefs.getInt("nodes", 30)) }
        var chart by remember(id, block, bucket) {
            mutableStateOf(MetricChartState(block, bucket, loading = true))
        }
        LaunchedEffect(id, block, bucket) {
            val series = block.series.map { metric ->
                ChartSeries(metric.label, vm.nodeMetricHistory(id, metric.key, bucket).getOrDefault(emptyList()))
            }
            chart = MetricChartState(block, bucket, series)
        }
        MetricHistoryDialog(
            state = chart,
            onBucket = { bucket = it; prefs.edit { putInt("nodes",it) } },
            onDismiss = { metricSelection = null },
            bucketOptions = listOf(30 to "30m") + BUCKET_OPTIONS.drop(1),
        )
    }

    pendingRestart?.let { (node, panel) ->
        AlertDialog(
            onDismissRequest = { pendingRestart = null },
            title = { Text(tr(if (panel) "Restart node panel?" else "Restart node Xray?")) },
            text = { Text(node.remark.ifBlank { node.name }.ifBlank { "#${node.id}" }) },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestart = null
                    vm.restartNode(node, panel)
                }) { Text(tr("Restart")) }
            },
            dismissButton = { TextButton(onClick = { pendingRestart = null }) { Text(tr("Cancel")) } },
        )
    }

    pendingUpdate?.let { id ->
        var dev by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingUpdate = null },
            title = { Text(tr("Update node?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { dev = !dev },
                    ) {
                        Checkbox(checked = dev, onCheckedChange = { dev = it })
                        Text(tr("Update to dev build (latest commit)"))
                    }
                    if (dev) {
                        Text(
                            tr("Dev builds are unstable."),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    Text(
                        tr("The node restarts during the update. If the app reaches the panel through this node, the connection will drop — reconnect manually."),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.updateNode(id, dev); pendingUpdate = null }) { Text(tr("Update")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingUpdate = null }) { Text(tr("Cancel")) }
            },
        )
    }

    // The node editor is rendered as a full-screen overlay by MainScreen
    // (activity window) so its insets/keyboard handling work correctly.
}

@Composable
private fun NodeRow(
    node: Node,
    latestVersion: String,
    traffic: ServerTraffic?,
    updating: Boolean,
    liveNodes: Boolean,
    onRestart: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onMetric: (MetricBlock) -> Unit,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (node.enable) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(10.dp).background(
                        color = if (node.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        shape = CircleShape,
                    ),
                )
                Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        node.remark.ifBlank { node.name }.ifBlank { "#${node.id}" },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "${node.scheme}://${node.address}:${node.port}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    if (node.online) tr("online") else node.status.ifBlank { tr("offline") },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (node.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            if (node.online) {
                Spacer(Modifier.height(4.dp))
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                Text(
                    "${tr("CPU")}: ${node.cpuPct.formatPercent()}  ·  ${tr("RAM")}: ${node.memPct.formatPercent()}",
                    style = MaterialTheme.typography.labelMedium,
                )
                if (liveNodes && node.enable && !node.transitive) {
                    val fresh = node.heartbeatAgeMillis?.let { it in 0L until 30_000L } == true
                    val bits = LocalSpeedInBits.current
                    val up = node.netUp?.takeIf { fresh && "netUp" !in node.unavailableMetrics }
                    val down = node.netDown?.takeIf { fresh && "netDown" !in node.unavailableMetrics }
                    Text(
                        "↑ ${up?.let { formatSpeed(it, bits) } ?: "—"} · ↓ ${down?.let { formatSpeed(it, bits) } ?: "—"}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    var restartMenu by remember(node.id) { mutableStateOf(false) }
                    Box {
                        TextButton(enabled = !updating, onClick = { restartMenu = true }) {
                            Text(tr("Restart") + "…")
                        }
                        DropdownMenu(expanded = restartMenu && !updating, onDismissRequest = { restartMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Xray") },
                                onClick = { restartMenu = false; onRestart(false) },
                            )
                            DropdownMenuItem(
                                text = { Text(tr("Panel")) },
                                onClick = { restartMenu = false; onRestart(true) },
                            )
                        }
                    }
                }
                if (node.latencyMs > 0) {
                    Text("${tr("Ping")}: ${node.latencyMs} ms", style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    "${node.inboundCount} ${tr("inbounds")}  ·  ${node.clientCount} ${tr("clients")}",
                    style = MaterialTheme.typography.labelMedium,
                    color = muted,
                )
                if (node.uptimeSecs > 0) {
                    Text("${tr("Uptime")}: ${node.uptimeSecs.formatUptime()}", style = MaterialTheme.typography.labelMedium, color = muted)
                }
                if (node.panelVersion.isNotBlank()) {
                    val outdated = latestVersion.isNotBlank() &&
                        node.panelVersion.removePrefix("v") != latestVersion
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("3x-ui: v${node.panelVersion}", style = MaterialTheme.typography.labelMedium, color = muted)
                        if (outdated) {
                            TextButton(onClick = onUpdate, enabled = !updating) {
                                Text(if (updating) tr("Updating…") else tr("Update"))
                            }
                        }
                    }
                }
            } else if (node.lastError.isNotBlank()) {
                Text(node.lastError, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (node.xrayVersion.isNotBlank()) Text("Xray " + node.xrayVersion + " · " + node.xrayState)
            node.configDirty?.let { dirty ->
                val label = when {
                    !node.enable -> "Paused"
                    node.xrayError.isNotBlank() -> "Configuration error"
                    dirty -> "Pending"
                    !node.online -> "Offline"
                    else -> "Up to date"
                }
                Text(tr(label) + " " + node.xrayError)
            }
            node.onlineObservation?.let { o ->
                val seen = o.string("observedAt").toLongOrNull()?.takeIf { it > 0 }?.let { it.formatTimestamp(LocalAppLanguage.current) }
                Text(listOfNotNull(tr("Online"),tr(o.string("status")),o.string("synced") + "/" + o.string("total"),
                    seen, o.string("failure").takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            node.telemetry?.let { metrics ->
                val counters = listOf("tcpCount" to "TCP", "udpCount" to "UDP", "load1" to tr("Load"))
                    .mapNotNull { (key, label) -> metrics.string(key).takeIf { it.isNotBlank() }?.let { "$label $it" } }
                if (counters.isNotEmpty()) Text(counters.joinToString(" · "))
            }
            if (liveNodes && node.id > 0 && !node.transitive) {
                Row {
                    listOf(MetricBlock.CPU, MetricBlock.MEMORY, MetricBlock.NET).forEach { block ->
                        TextButton(onClick = { onMetric(block) }) { Text(tr(block.title)) }
                    }
                }
            }
            // Proxied traffic this month (central counter, shown even if the node
            // is momentarily offline). A trailing "*" flags a non-monthly inbound.
            traffic?.let { t ->
                val flag = if (t.allMonthly) "" else " *"
                Text(
                    "${tr("Traffic this month")}: ${t.bytes.formatBytes()}$flag",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
