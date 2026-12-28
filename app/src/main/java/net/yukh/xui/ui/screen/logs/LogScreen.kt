package net.yukh.xui.ui.screen.logs

import net.yukh.xui.ui.format.formatLogDate
import net.yukh.xui.ui.format.formatTimestamp
import net.yukh.xui.i18n.LocalAppLanguage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import net.yukh.xui.data.json.*
import net.yukh.xui.data.repo.PanelRepository
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.*

internal data class LogRow(
    val text: String,
    val safe: String,
    val event: Int = -1,
    val access: AccessDetails? = null,
    val route: RouteDecision? = null,
)

internal fun accessRow(entry: kotlinx.serialization.json.JsonObject): LogRow {
    val event = entry.int("Event") ?: -1
    val label = listOf("Direct", "Blocked", "Proxy").getOrNull(event) ?: "?"
    val time = entry.string("DateTime")
    val access = AccessDetails(
        address = entry.string("ToAddress"),
        outbound = entry.string("Outbound"),
        source = entry.string("FromAddress"),
        inbound = entry.string("Inbound"),
        client = entry.string("Email"),
        time = time,
        status = label,
    )
    val safe = "$time · $label"
    val text = "$safe\n${access.client}\n${access.source} → ${access.address}\n${access.tags}"
    return LogRow(text, safe, event, access)
}

// Free-form lines can contain arbitrary credentials. Never rely on an IP regex for export.
internal fun textRow(line: String): LogRow {
    val level = listOf("ERROR", "WARN", "DEBUG", "INFO").find { line.contains(it, true) } ?: "LOG"
    return LogRow(line, level + " […]", when (level) { "ERROR" -> 1; "WARN" -> 2; "DEBUG" -> 3; else -> -1 })
}

internal fun accessLogDisabled(config: kotlinx.serialization.json.JsonElement?): Boolean {
    val log = config.asObject().child("log")
    val path = log.string("access").trim()
    return config is kotlinx.serialization.json.JsonObject && config.isNotEmpty() &&
        (path.isEmpty() || path.equals("none", ignoreCase = true))
}

private enum class LogTab(val label: String) {
    PANEL("Panel"), ACCESS("Access log"), ROUTING("Routing"), AWG("AmneziaWG")
}

@Composable
fun LogScreen(repo: PanelRepository, source: Pair<String,String>, close: () -> Unit) {
    val epoch by repo.connectionEpoch.collectAsStateWithLifecycle()
    key(epoch) { LogContent(repo, source, close) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LogContent(repo: PanelRepository, source: Pair<String,String>, close: () -> Unit) {
    val (field,initial) = source
    val owner = LocalLifecycleOwner.current
    val clip = LocalClipboardManager.current
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(if (initial.isBlank()) LogTab.PANEL else LogTab.ACCESS) }
    var query by remember(tab) { mutableStateOf(if (tab == LogTab.ACCESS) initial else "") }
    var count by remember { mutableIntStateOf(100) }
    var interval by remember { mutableIntStateOf(0) }
    var syslog by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf("info") }
    var events by remember { mutableStateOf(setOf(0, 1, 2)) }
    var tick by remember { mutableIntStateOf(0) }
    var options by remember { mutableStateOf(false) }
    var masked by remember { mutableStateOf(true) }
    var export by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var loaded by remember(tab, query, count, events, syslog, level) { mutableStateOf(emptyList<LogRow>()) }
    var policy by remember(tab) { mutableStateOf<RoutePolicy?>(null) }
    var filters by remember(tab) { mutableStateOf(RouteFilter()) }
    val rows = remember(loaded, filters, policy) {
        val current = policy
        if (current == null) loaded else loaded.filter { it.route?.let { r -> filters.matches(r, current) } == true }
    }
    var selectedBlock by remember(tab, query, events) { mutableStateOf<AccessDetails?>(null) }
    var accessDisabled by remember(tab, tick) { mutableStateOf<Boolean?>(null) }
    var loading by remember(tab) { mutableStateOf(true) }
    var error by remember(tab) { mutableStateOf("") }
    val saved = tr("Saved")
    val failed = tr("Export failed")
    val document = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val content = export
        export = ""
        if (uri != null && content.isNotEmpty()) scope.launch {
            message = try {
                withContext(Dispatchers.IO) { checkNotNull(resolver.openOutputStream(uri)).bufferedWriter().use { it.write(content) } }
                saved
            } catch (e: CancellationException) { throw e } catch (e: Exception) { failed }
        }
    }
    val language = LocalAppLanguage.current
    val running = tr("Running")
    val stopped = tr("Stopped")
    val online = tr("Online")
    val offline = tr("Offline")
    val handshake = tr("Last handshake")
    LaunchedEffect(owner, language, tab, query, count, events, level, syslog, tick, interval) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(350)
            do {
                loading = true
                error = ""
                try {
                    val result = when (tab) {
                        LogTab.PANEL -> repo.panelLogs(count, level, syslog).getOrThrow().orEmpty()
                            .filter { it.contains(query, true) }.map(::textRow)
                        LogTab.ACCESS -> repo.accessLogs(count, query.trim(), events).getOrThrow().orEmpty()
                            .asReversed().filter { field.isBlank() || query != initial || it.string(field) == initial }.map(::accessRow)
                        LogTab.ROUTING -> {
                            // Read the panel buffer, never a client-filtered access log. Keep filtering local.
                            val lines = repo.panelLogs(count, "info", false).getOrThrow().orEmpty()
                            val current = policy ?: routePolicy(repo.getXraySetting().getOrNull()?.xraySetting)
                            ensureActive()
                            policy = current
                            withContext(Dispatchers.Default) { lines.mapNotNull { routeRow(it, current) } }
                        }
                        LogTab.AWG -> {
                            val data = repo.awgLogs(count, query.trim()).getOrThrow()
                            val status = if (data.bool("running")) running else stopped
                            listOf(LogRow(status, status)) + data.array("peers").map {
                                val peer = it.asObject()
                                val whenSeen = peer.string("handshake").toLongOrNull()?.takeIf { it > 0 }?.let { it.formatTimestamp(language) }
                                val state = if (peer.bool("online")) online else offline
                                val info = listOf("interface", "tag", "email", "endpoint", "allowedIPs").joinToString(" · ") { key -> peer.string(key) }
                                LogRow("$state · $info\n$handshake · " + (whenSeen ?: "—") + "\n↑ " + peer.string("up") + " B · ↓ " + peer.string("down") + " B", state)
                            } + data.strings("events").map(::textRow)
                        }
                    }
                    ensureActive()
                    loaded = result
                    if (tab == LogTab.ACCESS && result.isEmpty() && accessDisabled == null) {
                        // Consult the template once per visit or manual refresh, never on every poll.
                        val settings = repo.getXraySetting().getOrNull()
                        ensureActive()
                        accessDisabled = accessLogDisabled(settings?.xraySetting)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Error" }
                finally { loading = false }
                if (interval == 0) break
                delay(interval * 1000L)
            } while (isActive)
        }
    }
    selectedBlock?.let { BlockDetails(repo, it) { selectedBlock = null } }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr("Log viewer")) },
            navigationIcon = {
                IconButton(onClick = close) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                }
            },
            actions = {
                IconButton(onClick = {
                    if (tab == LogTab.ROUTING) {
                        loaded = emptyList()
                        policy = null
                    }
                    tick++
                }, enabled = !loading) {
                    Icon(Icons.Outlined.Refresh, contentDescription = tr("Refresh"))
                }
            },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
            item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LogTab.entries.forEach { item ->
                        FilterChip(selected = tab == item, onClick = { tab = item }, label = { Text(tr(item.label)) })
                    }
                }
                if (tab == LogTab.ROUTING) {
                    Text(tr("Recent Xray decisions from the panel log. Client identity is unavailable."),
                        style = MaterialTheme.typography.bodySmall)
                    Field(tr("Domain or IP"), filters.target) { filters = filters.copy(target = it) }
                    policy?.let { current ->
                        SwitchRow(tr(if (current.blackholes == null) "Only tag “blocked”" else "Only blocked routes"),
                            filters.blockedOnly) { filters = filters.copy(blockedOnly = it) }
                    }
                } else Field(tr("Search"), query) { query = it }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ options = !options }) { Text(tr("Filters") + " · $count") }
                    if (tab == LogTab.ACCESS && error.isEmpty()) BlockSummary(rows)
                    if (tab == LogTab.ROUTING && filters != RouteFilter()) {
                        TextButton({ filters = RouteFilter() }) { Text(tr("Clear filters")) }
                    }
                    if (interval > 0) TextButton({ interval = 0 }) { Text(tr("Pause") + " · $interval s") }
                }
                if (options) {
                    if (tab == LogTab.PANEL) {
                        SwitchRow("Syslog", syslog) { syslog = it }
                        LabeledDropdown(tr("Log level"), level, listOf("debug", "info", "notice", "warning", "err")) { level = it }
                    }
                    if (tab == LogTab.ACCESS) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Direct", "Blocked", "Proxy").forEachIndexed { i, label ->
                            FilterChip(i in events, {
                                if (i !in events) events += i else if (events.size > 1) events -= i
                            }, { Text(tr(label)) })
                        }
                    }
                    if (tab == LogTab.ROUTING) {
                        Field(tr("Rule tag"), filters.rule) { filters = filters.copy(rule = it) }
                        Field(tr("Outbound tag"), filters.outbound) { filters = filters.copy(outbound = it) }
                    }
                    LabeledDropdown(tr("Rows"), count.toString(), listOf("50", "100", "200", "500", "1000")) { count = it.toInt() }
                    Text(tr("Refresh interval (s, 0 = off)"), style = MaterialTheme.typography.bodyMedium)
                    LabeledDropdown(tr("Interval"), interval.toString(), listOf("0", "5", "10", "30", "60")) { interval = it.toInt() }
                    SwitchRow(tr("Hide addresses and identifiers on export"), masked) { masked = it }
                }
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        export = rows.joinToString("\n") { if (masked) it.safe else it.text }
                        document.launch("3x-ui-log.txt")
                    },
                    enabled = rows.isNotEmpty() && error.isEmpty(),
                ) { Text(tr(if (masked) "Export masked" else "Export full log")) }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                else if (!loading && rows.isEmpty()) {
                    Text(tr(when {
                        tab == LogTab.ROUTING && loaded.isNotEmpty() -> "No routes match these filters."
                        tab == LogTab.ROUTING -> policy?.hint ?: "No entries"
                        tab != LogTab.ACCESS -> "No entries"
                        accessDisabled == true -> "Xray access logging is off. Check General / Logs on the panel handling this connection."
                        else -> "No entries. Check filters and the Xray access log path."
                    }))
                }
            }
            items(rows) { row ->
                val colors = MaterialTheme.colorScheme
                val color = when (row.event) {
                    0 -> if (isSystemInDarkTheme()) androidx.compose.ui.graphics.Color(0xff80cbc4) else androidx.compose.ui.graphics.Color(0xff00695c)
                    1 -> colors.error
                    2 -> colors.primary
                    3 -> colors.tertiary
                    else -> colors.onSurface
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    val access = row.access
                    val route = row.route
                    if (route != null) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            val type = tr(if (route.destination.isIp) "IP" else "Domain")
                            Text(listOf(type, formatLogDate(route.time, language)).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = color)
                            Text(route.address, style = MaterialTheme.typography.titleSmall)
                            Text(tr(route.ruleLabel) + (route.rule?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium)
                            route.outbound?.let {
                                Text(tr("Outbound tag") + " · " + it, style = MaterialTheme.typography.bodyMedium, color = color)
                            }
                            if (row.event == BLOCKED) Text(tr("Current outbound is a blackhole"),
                                color = color, style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (access == null) {
                        Text(formatLogDate(row.text, language), Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(Modifier.weight(1f)) {
                            Text(tr(access.status) + " · " + formatLogDate(access.time, language), color = color, style = MaterialTheme.typography.bodySmall)
                            val type = access.destination?.let { tr(if (it.isIp) "IP" else "Domain") + " · " }.orEmpty()
                            Text(type + access.address.ifBlank { tr("Unknown destination") }, style = MaterialTheme.typography.titleSmall)
                            Text(listOf(access.client, access.source).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                            Text(access.tags, style = MaterialTheme.typography.bodySmall)
                            if (row.event == BLOCKED) {
                                access.tagHint?.let { hint ->
                                    Text(tr("Outbound tag suggests") + " · " + tr(hint), style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton({ selectedBlock = access }) { Text(tr("Block details")) }
                            }
                        }
                    }
                    IconButton({ clip.setText(AnnotatedString(row.text)) }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = tr("Copy"))
                    }
                }
                HorizontalDivider()
            }
        }
    }
}
