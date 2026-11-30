package net.yukh.xui.ui.screen.clients

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.format.formatBytes
import net.yukh.xui.ui.format.formatDateTime

@Composable
internal fun ClientHistoryDialog(state: ClientsUiState, vm: ClientsViewModel) {
    val history = state.history
    val language = LocalAppLanguage.current
    AlertDialog(
        onDismissRequest = vm::closeClientHistory,
        title = { Text(tr("Client history")) },
        text = {
            val error = state.historyError
            when {
                error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                history == null -> CircularProgressIndicator()
                else -> LazyColumn(
                    modifier = Modifier.heightIn(max = 450.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text("${tr("Lifetime traffic")}: ${traffic(history.lifetimeUp, history.lifetimeDown)}")
                        Text("${tr("Current cycle")}: ${traffic(history.currentUp, history.currentDown)}")
                    }
                    if (history.nodes.isNotEmpty()) {
                        item { Text(tr("Usage by node"), style = MaterialTheme.typography.titleSmall) }
                        items(history.nodes) { node ->
                            Text("${node.nodeName.ifBlank { "#${node.nodeId}" }} · ${traffic(node.up, node.down)}")
                        }
                    }
                    if (history.windows.isNotEmpty()) {
                        item { Text(tr("Past cycles"), style = MaterialTheme.typography.titleSmall) }
                        items(history.windows) { window ->
                            Text("${window.at.formatDateTime(language)} · ${traffic(window.up, window.down)}")
                            if (window.reason.isNotBlank()) Text(window.reason, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (history.changes.isNotEmpty()) {
                        item { Text(tr("Change history"), style = MaterialTheme.typography.titleSmall) }
                        items(history.changes) { change ->
                            Text("${change.at.formatDateTime(language)} · ${change.field}")
                            Text("${change.oldValue} → ${change.newValue}", style = MaterialTheme.typography.bodySmall)
                            if (change.source.isNotBlank()) Text(change.source, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::closeClientHistory) { Text(tr("Close")) } },
        dismissButton = {
            if (state.historyError != null) {
                TextButton(onClick = vm::openClientHistory) { Text(tr("Retry")) }
            }
        },
    )
}

private fun traffic(up: Long, down: Long): String = "↑ ${up.formatBytes()} · ↓ ${down.formatBytes()}"
