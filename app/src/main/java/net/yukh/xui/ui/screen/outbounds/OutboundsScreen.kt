package net.yukh.xui.ui.screen.outbounds

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.api.dto.OUTBOUND_PROTOCOLS
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import net.yukh.xui.data.api.dto.outboundAddressSummary
import net.yukh.xui.data.api.dto.outboundProtocol
import net.yukh.xui.data.api.dto.TestOutboundResult
import net.yukh.xui.data.api.dto.outboundTag
import net.yukh.xui.data.json.asObject
import net.yukh.xui.data.parse.parseVlessLink
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.PanelFeatureUnsupported
import net.yukh.xui.ui.components.ConfirmDialog
import net.yukh.xui.ui.components.ExportJsonDialog
import net.yukh.xui.ui.components.ImportJsonDialog

private val outboundsJson = Json { prettyPrint = true; isLenient = true }

/** Parse an outbounds-import payload: a bare array or `{outbounds:[…]}`. */
private fun parseOutboundsImport(text: String): List<JsonObject>? {
    val el = try { outboundsJson.parseToJsonElement(text.trim()) } catch (e: Exception) { return null }
    val arr = when (el) {
        is JsonArray -> el
        is JsonObject -> el["outbounds"] as? JsonArray
        else -> null
    }
    return arr?.map { it.asObject() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutboundsScreen(
    onClose: () -> Unit,
    vm: OutboundsViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.load() }
    val lang = LocalAppLanguage.current
    LaunchedEffect(state.savedMessage) {
        state.savedMessage?.let { snackbar.showSnackbar(tr(lang, it)); vm.dismissSavedMessage() }
    }
    LaunchedEffect(state.error) {
        if (state.available) state.error?.let { snackbar.showSnackbar(tr(lang,it)); vm.dismissError() }
    }

    val close = net.yukh.xui.ui.components.discardGuard(state.dirty, onClose)
    // --- Editor overlay ---
    val editing = state.editing
    if (editing != null) {
        // System back leaves the editor like its arrow does; it used to close the whole
        // Outbounds screen and drop every edit made so far.
        val cancel = net.yukh.xui.ui.components.discardGuard(editing.isNew || editing.draft != state.outbounds.getOrNull(editing.index), vm::closeEditor)
        var confirmDelete by remember { mutableStateOf(false) }
        OutboundEditorScreen(
            editing = editing,
            error = state.editorError,
            onDraftChange = vm::updateDraft,
            onDone = vm::saveDraft,
            onCancel = cancel,
            onDelete = if (!editing.isNew) ({ confirmDelete = true }) else null,
            protocols = buildList {
                addAll(OUTBOUND_PROTOCOLS)
                if (state.panel380) add("amneziawg")
                if (state.panel3130) add("masque")
                if (state.openVpnEnabled) add("openvpn")
            },
            vm = vm,
            panel3130 = state.panel3130,
            openVpnEnabled = state.openVpnEnabled,
            panel3100 = state.panel3100,
        )
        if (confirmDelete) {
            ConfirmDialog(
                title = tr("Delete outbound?"),
                text = (listOf(editing.draft.outboundTag()) + vm.plan(setOf(editing.index)).affected).joinToString("\n"),
                confirmLabel = tr("Delete"),
                destructive = true,
                onConfirm = {
                    confirmDelete = false
                    val i = editing.index
                    vm.closeEditor()
                    vm.delete(setOf(i))
                },
                onDismiss = { confirmDelete = false },
            )
        }
        return
    }

    // --- List ---
    var selected by remember(state.outbounds) { mutableStateOf(emptySet<Int>()) }
    var pendingDelete by remember(state.outbounds) { mutableStateOf<Set<Int>?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var linkText by remember { mutableStateOf("") }
    var linkError by remember { mutableStateOf<String?>(null) }
    val invalidLink = tr("Not a valid vless:// link")
    var outboundsMenu by remember { mutableStateOf(false) }
    var showSubs by rememberSaveable { mutableStateOf(false) }
    var exportJson by remember { mutableStateOf<String?>(null) }
    var showImportJson by remember { mutableStateOf(false) }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(tr("Outbounds")) },
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                    }
                },
                actions = {
                    if (state.available) {
                        // Save as a compact diskette icon (the text button made the
                        // title wrap); everything else moves into the ⋮ menu.
                        IconButton(onClick = vm::save, enabled = state.dirty && !state.saving) {
                            if (state.saving) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Outlined.Save, contentDescription = tr("Save"))
                            }
                        }
                        Box {
                            IconButton(onClick = { outboundsMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = tr("More"))
                            }
                            DropdownMenu(expanded = outboundsMenu, onDismissRequest = { outboundsMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(tr("Outbound subscriptions")) },
                                    onClick = { outboundsMenu = false; showSubs = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(tr(if (state.panel3130) "Import link" else "Import from vless:// link")) },
                                    onClick = { outboundsMenu = false; showImport = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Import")) },
                                    onClick = { outboundsMenu = false; showImportJson = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(tr("Export")) },
                                    enabled = state.outbounds.isNotEmpty(),
                                    onClick = {
                                        outboundsMenu = false
                                        exportJson = outboundsJson.encodeToString(JsonElement.serializer(), JsonArray(state.outbounds))
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.available) {
                FloatingActionButton(onClick = vm::openNew) {
                    Icon(Icons.Filled.Add, contentDescription = tr("Add outbound"))
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) { Snackbar { Text(it.visuals.message) } } },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                state.unsupported -> PanelFeatureUnsupported(tr("Outbounds"))


                !state.available -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        tr("Couldn't load the Xray config"),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        tr("On panel v3.3.0+ the Xray config works with an API token. On older panels it's only exposed to a login session — reconnect with login/password."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 12.dp, bottom = 88.dp),
                ) {
                    item {
                        OutboundTestModeRow(mode = state.testMode, onModeChange = vm::setTestMode)
                    }
                    if (selected.isNotEmpty()) item {
                        TextButton({ pendingDelete = selected }, enabled = !state.saving) { Text(tr("Delete") + " · " + selected.size) }
                    }
                    itemsIndexed(state.outbounds) { index, ob ->
                        androidx.compose.material3.FilterChip(index in selected, {
                            selected = if (index in selected) selected - index else selected + index
                        }, { Text("#" + (index + 1) + " " + ob.outboundTag()) })
                        OutboundRow(
                            index = index,
                            total = state.outbounds.size,
                            tag = ob.outboundTag(),
                            protocol = ob.outboundProtocol(),
                            address = ob.outboundAddressSummary(),
                            testing = index in state.testing,
                            result = state.testResults[index],
                            onTest = { vm.testOutbound(index) },
                            onClick = { vm.openEdit(index) },
                            onUp = { vm.move(index, -1) },
                            onDown = { vm.move(index, +1) },
                            onDelete = { pendingDelete = setOf(index) },
                        )
                    }

                    if (state.subscriptionOutbounds.isNotEmpty()) {
                        item {
                            Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
                                Text(
                                    tr("From outbound subscriptions"),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    tr("Fetched by the panel and merged into the config — testable and usable in routing, but edited through the subscription, not here."),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        itemsIndexed(state.subscriptionOutbounds) { index, ob ->
                            SubscriptionOutboundRow(
                                tag = ob.outboundTag(),
                                protocol = ob.outboundProtocol(),
                                address = ob.outboundAddressSummary(),
                                testing = index in state.subTesting,
                                result = state.subTestResults[index],
                                onTest = { vm.testSubscriptionOutbound(index) },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { idx ->
        val tag = (idx.map { state.outbounds[it].outboundTag() } + vm.plan(idx).affected).joinToString("\n")
        ConfirmDialog(
            title = tr("Delete outbound?"),
            text = tag.ifBlank { tr("This outbound") },
            confirmLabel = tr("Delete"),
            destructive = true,
            onConfirm = { pendingDelete = null; vm.delete(idx) },
            onDismiss = { pendingDelete = null },
        )
    }

    exportJson?.let { json ->
        ExportJsonDialog(title = tr("Export outbounds"), json = json, onDismiss = { exportJson = null })
    }

    if (showImportJson) {
        val invalidMsg = tr("Invalid JSON")
        ImportJsonDialog(
            title = tr("Import outbounds"),
            onImport = { txt ->
                val parsed = parseOutboundsImport(txt) ?: return@ImportJsonDialog invalidMsg
                vm.appendOutbounds(parsed)
                null
            },
            onDismiss = { showImportJson = false },
        )
    }

    if (showSubs) {
        BackHandler(onBack = { showSubs = false })
        OutboundSubsScreen(onClose = { showSubs = false })
    }

    if (showImport) {
        val scope = rememberCoroutineScope()
        var parsing by remember { mutableStateOf(false) }
        val invalidShare = tr("Invalid share link")
        AlertDialog(
            onDismissRequest = { showImport = false; linkText = ""; linkError = null },
            title = { Text(tr(if (state.panel3130) "Import link" else "Import from vless:// link")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormTextField(
                        value = linkText,
                        onValueChange = { linkText = it; linkError = null },
                        label = tr(if (state.panel3130) "Share link" else "Paste vless:// link"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    linkError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !parsing, onClick = {
                    val input = linkText
                    parsing = true
                    scope.launch {
                        val parsed = if (state.panel3130) vm.parseLink(input).getOrNull() else parseVlessLink(input)
                        parsing = false
                        if (input != linkText) return@launch
                        if (parsed == null) {
                            linkError = if (state.panel3130) invalidShare else invalidLink
                        } else {
                            showImport = false
                            linkText = ""
                            linkError = null
                            vm.openImported(parsed)
                        }
                    }
                }) { Text(tr("Import")) }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false; linkText = ""; linkError = null }) { Text(tr("Cancel")) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutboundTestModeRow(mode: String, onModeChange: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Text(tr("Test mode"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("tcp" to "TCP", "http" to "HTTP", "real" to tr("Real delay")).forEach { (value, label) ->
                FilterChip(
                    selected = mode == value,
                    onClick = { onModeChange(value) },
                    label = { Text(label, maxLines = 1, softWrap = false) },
                )
            }
        }
    }
}

@Composable
private fun OutboundRow(
    index: Int,
    total: Int,
    tag: String,
    protocol: String,
    address: String,
    testing: Boolean,
    result: TestOutboundResult?,
    onTest: () -> Unit,
    onClick: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("#${index + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(tag.ifBlank { "(no tag)" }, style = MaterialTheme.typography.titleSmall)
                    val sub = buildString {
                        append(protocol)
                        if (address.isNotBlank()) append("  ·  ").also { append(address) }
                    }
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (index == 0) {
                        Text(tr("default route"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    result?.let { TestResultLine(it) }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (testing) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = onTest) { Text(tr("Test")) }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onUp, enabled = index > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = tr("Move up"))
                }
                IconButton(onClick = onDown, enabled = index < total - 1) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = tr("Move down"))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, contentDescription = tr("Delete"))
                }
            }
        }
    }
}

/** An outbound injected by a subscription: same identity/test affordances as a
 *  manual one, minus the edit/reorder/delete actions the panel doesn't allow. */
@Composable
private fun SubscriptionOutboundRow(
    tag: String,
    protocol: String,
    address: String,
    testing: Boolean,
    result: TestOutboundResult?,
    onTest: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tag.ifBlank { "—" }, style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(protocol.takeIf { it.isNotBlank() }, address.takeIf { it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result?.let { TestResultLine(it) }
            }
            if (testing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onTest) { Text(tr("Test")) }
            }
        }
    }
}

/** Delay / egress / error line under an outbound after a connectivity test. */
@Composable
private fun TestResultLine(result: TestOutboundResult) {
    val line = if (result.success) {
        buildString {
            append("⚡ ${result.delay} ms")
            result.egress?.let { e ->
                val ip = e.ipv4.ifBlank { e.ipv6 }
                if (ip.isNotBlank()) append("  ·  $ip")
                if (e.country.isNotBlank()) append("  ·  ${e.country}")
                if (e.warp.isNotBlank() && e.warp != "off") append("  ·  WARP")
            }
        }
    } else {
        "✗ ${result.error.ifBlank { tr("unreachable") }}"
    }
    Text(
        line,
        style = MaterialTheme.typography.labelMedium,
        color = if (result.success) Color(0xFF34C759) else MaterialTheme.colorScheme.error,
    )
}
