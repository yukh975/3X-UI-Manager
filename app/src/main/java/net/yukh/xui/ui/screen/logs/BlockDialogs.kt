package net.yukh.xui.ui.screen.logs

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.yukh.xui.data.repo.PanelRepository
import net.yukh.xui.i18n.tr

@Composable
internal fun BlockSummary(rows: List<LogRow>) {
    val destinations = remember(rows) { blockedDestinations(rows) }
    if (destinations.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) {
        Text(tr("Blocked") + " · " + destinations.sumOf { it.second })
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(tr("Blocked destinations")) },
        text = {
            LazyColumn {
                item { Text(tr("Attempts by domain or IP in the loaded rows. Filters apply.")) }
                items(destinations) { (host, hits) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Text(host ?: tr("Unknown destination"), Modifier.weight(1f))
                        Spacer(Modifier.width(12.dp))
                        Text(hits.toString(), style = MaterialTheme.typography.titleSmall)
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(tr("Close")) } },
    )
}

@Composable
internal fun BlockDetails(repo: PanelRepository, access: AccessDetails, close: () -> Unit) {
    var references by remember(repo, access.outbound) { mutableStateOf<RouteReferences?>(null) }
    LaunchedEffect(repo, access.outbound) {
        val template = if (access.outbound.isBlank()) null else repo.getXraySetting().getOrNull()?.xraySetting
        references = routeReferences(template, access.outbound)
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Block details")) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    val dest = access.destination
                    Text(dest?.host ?: tr("Unknown destination"), style = MaterialTheme.typography.titleMedium)
                    if (dest?.isIp == true) Text(tr("The log only contains an IP address for this destination."))
                    if (access.outbound.isNotBlank()) Text("→ " + access.outbound)
                }
                item { Text(tr("The log does not identify the rule that matched this connection.")) }
                val data = references
                if (data == null) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                } else {
                    item { Text(tr(data.message), style = MaterialTheme.typography.titleSmall) }
                    items(data.rules) { rule ->
                        HorizontalDivider()
                        Text(rule, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(tr("Close")) } },
    )
}
