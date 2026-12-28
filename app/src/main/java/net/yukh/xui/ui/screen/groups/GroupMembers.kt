package net.yukh.xui.ui.screen.groups

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import net.yukh.xui.data.repo.PanelRepository
import net.yukh.xui.data.api.dto.ClientPage
import net.yukh.xui.i18n.tr

@Composable
internal fun GroupMembers(group: String, repo: PanelRepository, open: (String) -> Unit) {
    var page by remember(group) { mutableIntStateOf(1) }
    var result by remember(group,page) { mutableStateOf<ClientPage?>(null) }
    var message by remember(group,page) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val saved = tr("Saved")
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    repo.groupExport(group).use { body ->
                        check(body.contentType()?.subtype == "plain")
                        checkNotNull(resolver.openOutputStream(uri)).use { body.byteStream().copyTo(it) }
                    }
                }
                saved
            } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message.orEmpty() }
        }
    }
    LaunchedEffect(group,page) {
        repo.groupPage(group,"links",page).onSuccess { result = it }.onFailure { message = it.message.orEmpty() }
    }
    TextButton({ export.launch("subscriptions.txt") }) { Text(tr("Export subscription links")) }
    if (message.isNotBlank()) Text(message)
    result?.let { data ->
        Row {
            TextButton({ page-- },enabled = page > 1) { Text("‹") }
            Text(tr("Page") + " " + page + " · " + data.total)
            TextButton({ page++ },enabled = page * 100 < data.total) { Text("›") }
        }
        data.items.forEach { client ->
            TextButton({ open(client.email) }) { Text(client.email + " · " + client.comment) }
        }
    }
}
