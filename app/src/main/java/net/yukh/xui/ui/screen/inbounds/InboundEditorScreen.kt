package net.yukh.xui.ui.screen.inbounds

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.api.dto.InboundCapabilities
import net.yukh.xui.data.api.dto.InboundTemplates
import net.yukh.xui.data.api.dto.VlessEncAuth
import net.yukh.xui.data.json.asObject
import net.yukh.xui.data.json.bool
import net.yukh.xui.data.json.array
import net.yukh.xui.data.json.child
import net.yukh.xui.data.json.int
import net.yukh.xui.data.json.parseCsv
import net.yukh.xui.data.json.putString
import net.yukh.xui.data.json.string
import net.yukh.xui.data.json.strings
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.ConfirmDialog
import net.yukh.xui.ui.components.EditorTopBar
import net.yukh.xui.ui.format.formatDate

private val keygenJson = Json { prettyPrint = true; isLenient = true }

private val NETWORKS = listOf("tcp", "ws", "grpc", "httpupgrade", "xhttp", "kcp")
private val FINGERPRINTS = listOf("chrome", "firefox", "safari", "ios", "android", "edge", "random", "randomized")
private val SNIFF_TARGETS = listOf("http", "tls", "quic", "fakedns")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InboundEditorScreen(
    state: InboundEditorState,
    vm: InboundsViewModel,
) {
    var showDatePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSave by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var showStreamAdvanced by remember { mutableStateOf(false) }
    var showVlessKeygen by remember { mutableStateOf(false) }
    val invalidJsonMsg = tr("Invalid JSON")

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            EditorTopBar(
                title = if (state.isNew) tr("New inbound") else tr("Edit inbound"),
                navigationIcon = {
                    IconButton(onClick = vm::closeEditor) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Cancel"))
                    }
                },
                actions = {
                    TextButton(onClick = { confirmSave = true }, enabled = state.canSave) {
                        if (state.saving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(tr("Save"))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!state.isNew && !state.loading) {
                Surface(tonalElevation = 3.dp) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text("  " + tr("Delete inbound"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- Basics ----
            FormTextField(
                value = state.remark,
                onValueChange = vm::setEditorRemark,
                label = tr("Remark"),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(tr("Enabled"), state.enable, vm::setEditorEnable)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FormTextField(
                    value = state.port,
                    onValueChange = vm::setEditorPort,
                    label = tr("Port"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = (state.port.toIntOrNull() ?: 0) !in 1..65535,
                    modifier = Modifier.weight(1f),
                )
                FormTextField(
                    value = state.listen,
                    onValueChange = vm::setEditorListen,
                    label = tr("Listen IP (blank = all)"),
                    singleLine = true,
                    modifier = Modifier.weight(1.4f),
                )
            }
            if (state.port == "62789") {
                Text(
                    tr("Port 62789 is the reserved internal Xray API port — the panel may reject it."),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // Reachability monitoring — only for a saved inbound (needs a real port).
            if (!state.isNew) {
                SwitchRow(tr("Monitor reachability"), state.monitored, vm::setEditorMonitored)
                Text(
                    tr("Panel alerts notify you if this inbound's port stops answering (for inbounds exposed directly, without a reverse proxy)."),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LabeledDropdown(
                tr("Protocol"), state.protocol,
                InboundTemplates.protocols(state.panel380, state.panel3100), state.isNew, vm::setEditorProtocol,
            )
            if (state.stream.string("security") == "reality") Text(tr("REALITY requires clients supporting X25519MLKEM768."))
            if (state.panel3130) {
                if (state.protocol == "tun") state.settingsObject?.let { obj ->
                    Field("GUID",obj.string("guid"), { vm.setEditorSettings(obj.putString("guid",it).toString()) })
                }
                if (state.protocol !in listOf("tun","amneziawg","tuic","mtproto"))
                    net.yukh.xui.ui.components.MaskFields(state.stream,true,vm::setEditorStreamRaw)
            }
            ProtocolSettingsFields(state, vm)
            if (state.panel3130 && !state.isNew && state.loaded != null) {
                InboundTools(state, vm)
                net.yukh.xui.ui.screen.clients.DetachControl(state.id, vm.repo) { vm.closeEditor(); vm.load(true) }
                MoveInboundControl(state, vm)
            }
            if (state.panel3130 && state.protocol in listOf("wireguard", "amneziawg")) {
                state.settingsObject?.let { settings ->
                    val config = if (state.protocol == "amneziawg") settings.child("server") else settings
                    Field(tr("Client AllowedIPs"), config.string("clientAllowedIPs"), vm::setClientRoutes)
                    if (state.protocol == "amneziawg") {
                        var generation by remember { mutableStateOf("3.1") }
                        var confirm by remember { mutableStateOf(false) }
                        LabeledDropdown("AmneziaWG", generation, listOf("1.0", "2.0", "3.1"), true) { generation = it }
                        OutlinedButton(onClick = { confirm = true }) { Text(tr("Generate profile")) }
                        if (confirm) androidx.compose.material3.AlertDialog(
                            onDismissRequest = { confirm = false },
                            title = { Text("AmneziaWG " + generation) },
                            text = { Text(tr("Replace parameters? All devices will need updated profiles.")) },
                            confirmButton = { TextButton(onClick = {
                                confirm = false
                                vm.regenerateAwg(generation)
                            }) { Text(tr("Generate profile")) } },
                            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Cancel")) } },
                        )
                    }
                }
            }

            HorizontalDivider()

            // ---- Limits ----
            FormTextField(
                value = state.totalGb,
                onValueChange = vm::setEditorTotalGb,
                label = tr("Traffic limit (GB, 0 = unlimited)"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            LabeledDropdown(tr("Traffic reset"), state.trafficReset, InboundTemplates.TRAFFIC_RESET, true, vm::setEditorTrafficReset)
            val preserveClientTraffic = state.preserveClientTraffic
            if (state.trafficReset != "never" && preserveClientTraffic != null) {
                SwitchRow(tr("Keep client usage"), preserveClientTraffic, vm::setEditorPreserveClientTraffic)
            }
            if (state.protocol == "vless") {
                SwitchRow(tr("Disable XTLS flow"), state.disableFlow, vm::setEditorDisableFlow)
                Text(
                    tr("Stops the panel injecting xtls-rprx-vision into this inbound. Vision keeps working on your other inbounds. Needs panel v3.7.0."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(tr("Expiry"), style = MaterialTheme.typography.labelMedium)
                Text(state.expiryTime.formatDate(LocalAppLanguage.current), style = MaterialTheme.typography.bodyLarge)
                // Buttons on their own line, as in the client editor: beside the date they
                // squeezed its column and wrapped the text over several lines.
                FlowRow(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.expiryTime != 0L) {
                        OutlinedButton(onClick = { vm.setEditorExpiry(0) }) { Text(tr("Never")) }
                    }
                    androidx.compose.material3.Button(onClick = { showDatePicker = true }) { Text(tr("Pick date")) }
                }
            }

            HorizontalDivider()

            if (state.protocol == "tuic") {
                // TUIC is served by the panel's tuic-server sidecar, not Xray (panel v3.8.0).
                Text(
                    tr("TUIC runs in the panel's own tuic-server process, not in Xray, so it has no transport, TLS/REALITY or sniffing settings. Its certificate, SNI and QUIC options are in the protocol settings JSON below."),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
            }
            if (InboundCapabilities.hasStream(state.protocol)) {
                // ---- Transport ----
                SectionTitle(tr("Transport"))
                if (InboundCapabilities.hasSelectableNetwork(state.protocol)) {
                    LabeledDropdown(tr("Network"), state.network, NETWORKS, state.network != "xdrive", vm::setNetwork)
                }
                when {
                    state.protocol == "masque" -> {
                        val ms = state.stream.child("masqueSettings")
                        Field(tr("Path"), ms.string("path"), vm::setMasquePath, placeholder = InboundTemplates.MASQUE_DEFAULT_PATH)
                    }
                    state.network == "ws" -> {
                        val ws = state.stream.child("wsSettings")
                        Field(tr("Path"), ws.string("path"), vm::setWsPath)
                        Field(tr("Host"), ws.string("host"), vm::setWsHost)
                    }
                    state.network == "httpupgrade" -> {
                        val hu = state.stream.child("httpupgradeSettings")
                        Field(tr("Path"), hu.string("path"), vm::setHttpPath)
                        Field(tr("Host"), hu.string("host"), vm::setHttpHost)
                    }
                    state.network == "grpc" -> {
                        val g = state.stream.child("grpcSettings")
                        Field(tr("Service name"), g.string("serviceName"), vm::setGrpcService)
                    }
                    state.network == "xdrive" -> Text(
                        tr("XDRIVE storage is edited in the stream settings JSON below. Its security stays None: Xray would read TLS here as the storage API's client TLS."),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider()

                // ---- Security ----
                if (state.panel3130 && state.network in listOf("ws", "xhttp", "httpupgrade")) {
                    if (state.network == "xhttp") {
                        val xhttp = state.stream.child("xhttpSettings")
                        Field(tr("Path"), xhttp.string("path"), vm::setXhttpPath)
                        Field("HTTP/2 · MaxReadFrameSize", xhttp.child("h2Params").string("MaxReadFrameSize"),
                            vm::setFrameSize, placeholder = "16384–16777215", numeric = true, isError = !state.frameSizeValid)
                    }
                    TextButton(onClick = {
                        val path = "/" + java.util.UUID.randomUUID().toString().take(12)
                        when (state.network) {
                            "ws" -> vm.setWsPath(path)
                            "httpupgrade" -> vm.setHttpPath(path)
                            else -> vm.setXhttpPath(path)
                        }
                    }) { Text(tr("Random path")) }
                }
                val securities = if (state.supportsShadowsocksReality)
                    listOf("none", "tls", "reality")
                else InboundCapabilities.securities(state.protocol, state.network)
                if (securities.isNotEmpty()) {
                    SectionTitle(tr("Security"))
                    LabeledDropdown(tr("Security"), state.security, securities, securities.size > 1, vm::setSecurity)
                    if (state.shadowsocksReality) {
                        Text(
                            tr("Shadowsocks with REALITY requires TCP transport and disables native UDP."),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.supportsShadowsocksReality) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.error,
                        )
                    }
                    when (state.security) {
                        "tls" -> {
                            val tls = state.stream.child("tlsSettings")
                            val cert = tls.array("certificates").firstOrNull()?.asObject() ?: JsonObject(emptyMap())
                            Field(tr("SNI (server name)"), tls.string("serverName"), vm::setTlsServerName)
                            Field(tr("Certificate file"), cert.string("certificateFile"), vm::setTlsCertFile)
                            Field(tr("Key file"), cert.string("keyFile"), vm::setTlsKeyFile)
                        }
                        "reality" -> {
                            val r = state.stream.child("realitySettings")
                            val rs = r.child("settings")
                            Field(tr("Dest (target)"), r.string("dest"), vm::setRealityDest)
                            Field(tr("Server names (comma-separated)"), r.strings("serverNames").joinToString(", "), vm::setRealityServerNames)
                            Field(tr("Short IDs (comma-separated)"), r.strings("shortIds").joinToString(", "), vm::setRealityShortIds)
                            LabeledDropdown(tr("Fingerprint"), rs.string("fingerprint").ifBlank { "chrome" }, FINGERPRINTS, true, vm::setRealityFingerprint)
                            Field(tr("Public key"), rs.string("publicKey"), vm::setRealityPublicKey)
                            Field(tr("Private key"), r.string("privateKey"), vm::setRealityPrivateKey)
                        }
                    }
                }

                // Raw streamSettings escape hatch for advanced TLS/REALITY/sockopt/XHTTP
                // fields not exposed above (Verify Peer Cert By Name, Limit Fallback,
                // Session ID Table/Length, Real client IP, FinalMask, …).
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showStreamAdvanced = !showStreamAdvanced },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(tr("Advanced: stream settings (JSON)"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(if (showStreamAdvanced) tr("Hide") else tr("Show"), color = MaterialTheme.colorScheme.primary)
                }
                if (showStreamAdvanced) {
                    var streamText by remember(showStreamAdvanced) {
                        mutableStateOf(keygenJson.encodeToString(JsonElement.serializer(), state.stream))
                    }
                    var streamErr by remember(showStreamAdvanced) { mutableStateOf<String?>(null) }
                    FormTextField(
                        value = streamText,
                        onValueChange = { txt ->
                            streamText = txt
                            runCatching { keygenJson.parseToJsonElement(txt).asObject() }
                                .onSuccess { streamErr = null; vm.setEditorStreamRaw(it) }
                                .onFailure { streamErr = invalidJsonMsg }
                        },
                        label = "streamSettings",
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        inputModifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    )
                    streamErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }

                HorizontalDivider()
            }

            if (InboundCapabilities.hasSniffing(state.protocol)) {
                // ---- Sniffing ----
                SectionTitle(tr("Sniffing"))
                SwitchRow(tr("Enabled"), state.sniffing.bool("enabled"), vm::setSniffEnabled)
                val dest = state.sniffing.strings("destOverride")
                SNIFF_TARGETS.forEach { target ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { vm.toggleDestOverride(target) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = target in dest, onCheckedChange = { vm.toggleDestOverride(target) })
                        Text(target, style = MaterialTheme.typography.bodyLarge)
                    }
                }

                HorizontalDivider()
            }

            if (state.protocol == "vless") {
                OutlinedButton(
                    onClick = { showVlessKeygen = true; vm.loadVlessKeys() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(tr("Generate VLESS encryption key")) }
            }

            // ---- Advanced (protocol settings, clients excluded) ----
            Row(
                modifier = Modifier.fillMaxWidth().clickable { showAdvanced = !showAdvanced },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Advanced: protocol settings (JSON)"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text(if (showAdvanced) tr("Hide") else tr("Show"), color = MaterialTheme.colorScheme.primary)
            }
            if (showAdvanced) {
                Text(
                    tr("Clients are managed on the Clients tab and are kept as-is."),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FormTextField(
                    value = state.displayedSettingsText,
                    onValueChange = vm::setEditorSettings,
                    label = "settings",
                    inputModifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                )
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    if (confirmSave) {
        ConfirmDialog(
            title = if (state.isNew) tr("Create inbound?") else tr("Save changes?"),
            text = if (state.isNew) "Create this inbound on port ${state.port}?"
            else tr("Apply changes to this inbound?"),
            confirmLabel = if (state.isNew) tr("Create") else tr("Save"),
            onConfirm = vm::saveEditor,
            onDismiss = { confirmSave = false },
        )
    }

    if (showVlessKeygen) {
        VlessKeygenDialog(
            keys = state.vlessKeys,
            loading = state.vlessKeysLoading,
            error = state.vlessKeysError,
            onInsertDecryption = { dec ->
                val parsed = runCatching { keygenJson.parseToJsonElement(state.settingsText).asObject() }
                    .getOrNull() ?: JsonObject(emptyMap())
                vm.setEditorSettings(keygenJson.encodeToString(JsonElement.serializer(), parsed.putString("decryption", dec)))
                showVlessKeygen = false
                vm.clearVlessKeys()
            },
            onDismiss = { showVlessKeygen = false; vm.clearVlessKeys() },
        )
    }

    if (showDatePicker) {
        net.yukh.xui.ui.components.LocalizedCalendar {
            val pickerState = androidx.compose.material3.rememberDatePickerState(
                initialSelectedDateMillis = state.expiryTime.takeIf { it > 0 },
            )
            androidx.compose.material3.DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        pickerState.selectedDateMillis?.let(vm::setEditorExpiry)
                        showDatePicker = false
                    }) { Text(tr("OK")) }
                },
                dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text(tr("Cancel")) } },
            ) { androidx.compose.material3.DatePicker(state = pickerState) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Delete inbound?")) },
            text = { Text(tr("This removes the inbound and all its clients. This can't be undone.")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteInbound(state.id)
                }) { Text(tr("Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Cancel")) } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    numeric: Boolean = false,
    isError: Boolean = false,
) {
    FormTextField(
        value = value,
        onValueChange = onChange,
        label = label,
        hint = placeholder,
        singleLine = true,
        isError = isError,
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Structured fields for the protocols whose settings JSON the panel form exposes as fields. */
@Composable
private fun ProtocolSettingsFields(state: InboundEditorState, vm: InboundsViewModel) {
    val settings = state.settingsObject ?: return
    when (state.protocol) {
        "shadowsocks" -> {
            val method = settings.string("method").ifBlank { InboundTemplates.SS_DEFAULT_METHOD }
            LabeledDropdown(tr("Method"), method, InboundTemplates.SS_INBOUND_METHODS, true, vm::setSsMethod)
            if (InboundTemplates.isSs2022(method)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FormTextField(
                        value = settings.string("password"),
                        onValueChange = vm::setSsPassword,
                        label = tr("Password"),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = vm::regenerateSsPassword) {
                        Icon(Icons.Outlined.Refresh, contentDescription = tr("Regenerate"))
                    }
                }
            }
        }
        "mtproto" -> {
            Field(
                tr("Max pending handshakes per IP"),
                settings.int("pendingHandshakesMaxPerIp")?.toString().orEmpty(),
                vm::setMtgPendingHandshakesMaxPerIp,
                placeholder = "0", numeric = true,
            )
            Text(
                tr("Close new connections from an IP that already has this many unfinished handshakes. Clients behind a shared IP (carrier NAT) share the limit. 0 disables it. Needs mtg-multi 1.16.0 or newer (panel 3.10.2)."),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        "masque" -> {
            // Local text keeps a half-typed separator from being parsed away while typing.
            var pool by remember { mutableStateOf(settings.strings("address").joinToString(", ")) }
            FormTextField(
                value = pool,
                onValueChange = { pool = it; vm.setMasqueAddressPool(parseCsv(it)) },
                label = tr("Address pool"),
                supportingText = { Text(tr("Tunnel addresses are leased from these prefixes — at most one IPv4 and one IPv6.")) },
                isError = parseCsv(pool).isEmpty(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            val mtu = settings.int("mtu")
            Field(
                tr("MTU"), mtu?.toString().orEmpty(), vm::setMasqueMtu,
                placeholder = "1280", numeric = true,
                isError = mtu != null && mtu !in MASQUE_MTU_RANGE,
            )
            Text(
                tr("MASQUE clients sign in with email and password. They get the connection from the JSON subscription: MASQUE has no share link."),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabeledDropdown(
    label: String,
    value: String,
    options: List<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it },
    ) {
        FormTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = label,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            inputModifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            options.forEach { opt ->
                DropdownMenuItem(text = { Text(opt) }, onClick = { onSelect(opt); expanded = false })
            }
        }
    }
}

@Composable
private fun VlessKeygenDialog(
    keys: List<VlessEncAuth>?,
    loading: Boolean,
    error: String?,
    onInsertDecryption: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(keys) { mutableStateOf(keys?.firstOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("VLESS encryption key")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                    error != null -> Text(error, color = MaterialTheme.colorScheme.error)
                    keys.isNullOrEmpty() -> Text(tr("No keys returned."))
                    else -> {
                        LabeledDropdown(tr("Key generation"), selected?.label ?: "", keys.map { it.label }, true) { lbl ->
                            selected = keys.firstOrNull { it.label == lbl }
                        }
                        selected?.let { a ->
                            KeyField(tr("Decryption"), a.decryption)
                            KeyField(tr("Encryption"), a.encryption)
                            Text(
                                tr("Decryption goes on this inbound; encryption goes to the clients."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val sel = selected
            TextButton(onClick = { sel?.let { onInsertDecryption(it.decryption) } }, enabled = sel != null) {
                Text(tr("Insert decryption"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}

@Composable
private fun KeyField(label: String, value: String) {
    val context = LocalContext.current
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(label, value))
            }) { Icon(Icons.Outlined.ContentCopy, contentDescription = tr("Copy"), modifier = Modifier.size(18.dp)) }
        }
        SelectionContainer {
            Text(value, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}
