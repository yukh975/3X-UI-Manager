package net.yukh.xui.ui.screen.paneladmin

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import net.yukh.xui.ui.qr.PanelQr
import net.yukh.xui.ui.qr.qrImageBitmap
import net.yukh.xui.ui.format.formatDate
import net.yukh.xui.i18n.LocalAppLanguage
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.api.dto.ApiToken
import androidx.compose.material3.RadioButton
import net.yukh.xui.data.api.dto.ApiTokenScope
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.SectionTitle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelAdminScreen(onClose: () -> Unit, vm: PanelAdminViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.loadTokens(); vm.loadSubscription() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() } }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); vm.dismissError() } }

    var advanced by remember { mutableStateOf(false) }
    var credentialsChanged by remember { mutableStateOf(false) }
    var tokenChanges by remember { mutableStateOf(emptySet<PanelBot>()) }
    val dirty = vm.dirty(state) || credentialsChanged || tokenChanges.isNotEmpty()
    val close = net.yukh.xui.ui.components.discardGuard(dirty, onClose)
    if (advanced) {
        PanelTools(vm.repo) { advanced = false; vm.loadSubscription() }
        return
    }
    var showRestart by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ApiToken?>(null) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(tr("Panel admin"), style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close")) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) { Snackbar { Text(it.visuals.message) } } },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton({ advanced = true }, enabled = !dirty && !state.busy) {
                Text(tr("Subscriptions, hosts and alerts"))
            }
            // ---- Admin account ----
            SectionTitle(tr("Admin account"))
            CredentialsCard(onDirty = { credentialsChanged = it }, busy = state.busy, onChange = vm::changeCredentials)

            // ---- API tokens ----
            SectionTitle(tr("API tokens"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    when {
                        state.tokensLoading -> Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        }
                        state.tokensUnsupported -> Text(
                            tr("Your panel version doesn't support this yet. Update the panel to the latest version to use it."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                        )
                        state.tokens.isEmpty() -> Text(
                            tr("No API tokens yet."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                        else -> state.tokens.forEachIndexed { i, t ->
                            if (i > 0) HorizontalDivider()
                            TokenRow(
                                token = t,
                                onToggle = { vm.setTokenEnabled(t.id, it, t.scope) },
                                onDelete = { deleteTarget = t },
                            )
                        }
                    }
                }
            }
            OutlinedButton(onClick = { showCreate = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Create token"))
            }

            // ---- Panel ----
            // ---- Subscription ----
            SectionTitle(tr("Subscription"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Announcement shown as a banner on the subscription info page. Leave empty for none."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FormTextField(
                        value = state.subAnnounce,
                        onValueChange = vm::setSubAnnounce,
                        label = tr("Announcement"),
                        enabled = state.subLoaded && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = vm::saveSubAnnounce, enabled = state.subLoaded && !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Save"))
                    }
                }
            }

            // ---- Email (SMTP) ----
            SectionTitle(tr("Email (SMTP)"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Address shown in the From header of panel emails. Leave empty to use the SMTP username."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FormTextField(
                        value = state.smtpFrom,
                        onValueChange = vm::setSmtpFrom,
                        label = tr("From address"),
                        hint = "panel@example.com",
                        singleLine = true,
                        enabled = state.subLoaded && !state.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormTextField(
                        value = state.smtpFromName,
                        onValueChange = vm::setSmtpFromName,
                        label = tr("Sender name"),
                        singleLine = true,
                        enabled = state.subLoaded && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = vm::saveEmail, enabled = state.subLoaded && !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Save"))
                    }
                }
            }

            // ---- Notifications ----
            // ---- Security (panel v3.7.0) ----
            SectionTitle(tr("Security"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("Addresses the IP limit never counts and never bans, so a shared office or campus address can't use up a client's limit. Comma-separated, IP or CIDR."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FormTextField(
                        value = state.ipLimitAllowlist,
                        onValueChange = vm::setIpLimitAllowlist,
                        label = tr("IP limit allowlist"),
                        hint = "203.0.113.7, 198.51.100.0/24",
                        enabled = state.subLoaded && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = vm::saveIpLimitAllowlist,
                        enabled = state.subLoaded && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("Save")) }
                }
            }

            SectionTitle(tr("Notifications"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Consecutive failed probes before an \"outbound down\" alert fires. 1 = alert on the first failure."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FormTextField(
                        value = state.outboundDownThreshold,
                        onValueChange = vm::setOutboundDownThreshold,
                        label = tr("Outbound-down threshold"),
                        singleLine = true,
                        enabled = state.subLoaded && !state.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = vm::saveNotifications, enabled = state.subLoaded && !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Save"))
                    }
                }
            }

            // ---- Hosts (the panel's own web host) ----
            HostsCard(
                hosts = state.hosts,
                loaded = state.subLoaded,
                busy = state.busy,
                onChange = vm::setHosts,
                onSave = vm::saveHosts,
            )

            // ---- Telegram bot ----
            BotCard(
                onDirty = { key, changed -> tokenChanges = if (changed) tokenChanges + key else tokenChanges - key },
                bot = PanelBot.Telegram,
                title = tr("Telegram bot"),
                settings = state.telegram,
                loaded = state.subLoaded,
                busy = state.busy,
                onChange = { vm.setBot(PanelBot.Telegram, it) },
                onSave = { replacement, clear, onSaved -> vm.saveBot(PanelBot.Telegram, replacement, clear, onSaved) },
            )

            // ---- Discord bot ----
            BotCard(
                onDirty = { key, changed -> tokenChanges = if (changed) tokenChanges + key else tokenChanges - key },
                bot = PanelBot.Discord,
                title = tr("Discord bot"),
                settings = state.discord,
                loaded = state.subLoaded,
                busy = state.busy,
                onChange = { vm.setBot(PanelBot.Discord, it) },
                onSave = { replacement, clear, onSaved -> vm.saveBot(PanelBot.Discord, replacement, clear, onSaved) },
            )

            // ---- Panel ----
            SectionTitle(tr("Panel"))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Restart the panel service. The app's connection drops for a few seconds while it comes back."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { showRestart = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Restart panel"))
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateTokenDialog(
            onConfirm = { name, scope, expiresAt ->
                showCreate = false
                vm.createToken(name, scope, expiresAt)
            },
            onDismiss = { showCreate = false },
        )
    }

    state.newToken?.let { tok ->
        DisposableEffect(tok) { onDispose { vm.dismissNewToken() } }
        NewTokenDialog(tok, state.issuedFor, onDismiss = vm::dismissNewToken)
    }

    deleteTarget?.let { t ->
        ConfirmDialog(
            title = tr("Delete token?"),
            body = tr("Apps using") + " \"${t.name}\" " + tr("will stop working. This can't be undone."),
            confirmLabel = tr("Delete"),
            onConfirm = { deleteTarget = null; vm.deleteToken(t.id, t.scope) },
            onDismiss = { deleteTarget = null },
        )
    }

    if (showRestart) {
        ConfirmDialog(
            title = tr("Restart panel?"),
            body = tr("The panel service restarts and the app reconnects in a few seconds.") + "\n\n" +
                tr("If the app reaches the panel through it, the connection will drop — reconnect manually."),
            confirmLabel = tr("Restart"),
            onConfirm = { showRestart = false; vm.restartPanel() },
            onDismiss = { showRestart = false },
        )
    }
}

@Composable
private fun HostsCard(
    hosts: PanelHostsSettings,
    loaded: Boolean,
    busy: Boolean,
    onChange: (PanelHostsSettings) -> Unit,
    onSave: () -> Unit,
) {
    val editable = loaded && !busy
    SectionTitle(tr("Hosts"))
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!loaded) {
                Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                }
                return@Column
            }
            Text(
                tr("The panel's own host settings. Changing the listen IP, domain or port may require reconnecting the app."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FormTextField(
                value = hosts.listen, onValueChange = { onChange(hosts.copy(listen = it)) },
                label = tr("Listen IP"), singleLine = true, enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = hosts.domain, onValueChange = { onChange(hosts.copy(domain = it)) },
                label = tr("Domain"), singleLine = true, enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = hosts.port, onValueChange = { onChange(hosts.copy(port = it.filter(Char::isDigit).take(5))) },
                label = tr("Port"), singleLine = true, enabled = editable,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = onSave, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Save"))
            }
        }
    }
}

@Composable
private fun BotCard(
    onDirty: (PanelBot, Boolean) -> Unit,
    bot: PanelBot,
    title: String,
    settings: PanelBotSettings,
    loaded: Boolean,
    busy: Boolean,
    onChange: (PanelBotSettings) -> Unit,
    onSave: (String, Boolean, () -> Unit) -> Unit,
) {
    var tokenText by remember { mutableStateOf("") }
    var clearArmed by remember { mutableStateOf(false) }
    LaunchedEffect(tokenText,clearArmed) { onDirty(bot,tokenText.isNotEmpty() || clearArmed) }
    val editable = loaded && !busy

    SectionTitle(title)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!loaded) {
                Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                }
                return@Column
            }
            if (!settings.supported) {
                Text(
                    tr("Your panel version doesn't support this yet. Update the panel to the latest version to use it."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Enable bot"), modifier = Modifier.weight(1f))
                Switch(checked = settings.enabled, onCheckedChange = { onChange(settings.copy(enabled = it)) }, enabled = editable)
            }
            Text(
                if (settings.tokenConfigured) tr("A token is configured. Leave empty to keep it, or paste a new one.")
                else tr("Paste the bot token from BotFather."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FormTextField(
                value = tokenText,
                onValueChange = { tokenText = it; if (it.isNotBlank()) clearArmed = false },
                label = tr("Bot token"),
                hint = if (settings.tokenConfigured) tr("Configured") else "",
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            if (settings.canClearToken && settings.tokenConfigured) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = clearArmed,
                        onCheckedChange = { clearArmed = it; if (it) tokenText = "" },
                        enabled = editable,
                    )
                    Text(tr("Clear the stored token"))
                }
            }
            FormTextField(
                value = settings.recipient, onValueChange = { onChange(settings.copy(recipient = it)) },
                label = if (bot == PanelBot.Telegram) tr("Chat ID") else tr("Channel ID"),
                singleLine = true, enabled = editable, modifier = Modifier.fillMaxWidth(),
            )
            if (bot == PanelBot.Telegram) {
                FormTextField(
                    value = settings.apiServer, onValueChange = { onChange(settings.copy(apiServer = it)) },
                    label = tr("API server (optional)"), hint = "https://api.example.com",
                    singleLine = true, enabled = editable, modifier = Modifier.fillMaxWidth(),
                )
                FormTextField(
                    value = settings.proxy, onValueChange = { onChange(settings.copy(proxy = it)) },
                    label = tr("Proxy (optional)"), singleLine = true, enabled = editable,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                FormTextField(
                    value = settings.adminIds, onValueChange = { onChange(settings.copy(adminIds = it)) },
                    label = tr("Admin IDs (optional)"), singleLine = true, enabled = editable,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FormTextField(
                value = settings.language, onValueChange = { onChange(settings.copy(language = it)) },
                label = tr("Bot language"), hint = "en-US",
                singleLine = true, enabled = editable, modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = settings.schedule, onValueChange = { onChange(settings.copy(schedule = it)) },
                label = tr("Report schedule"), hint = "@daily",
                singleLine = true, enabled = editable, modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(tr("Send backup on report"), modifier = Modifier.weight(1f))
                Switch(checked = settings.backup, onCheckedChange = { onChange(settings.copy(backup = it)) }, enabled = editable)
            }
            FormTextField(
                value = settings.cpu, onValueChange = { onChange(settings.copy(cpu = it.filter(Char::isDigit).take(3))) },
                label = tr("CPU alert threshold, %"), singleLine = true, enabled = editable,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = settings.memory, onValueChange = { onChange(settings.copy(memory = it.filter(Char::isDigit).take(3))) },
                label = tr("Memory alert threshold, %"), singleLine = true, enabled = editable,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            FormTextField(
                value = settings.events, onValueChange = { onChange(settings.copy(events = it)) },
                label = tr("Events (comma-separated)"), hint = "login.attempt,cpu.high",
                enabled = editable, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { onSave(tokenText, clearArmed) { tokenText = ""; clearArmed = false } },
                enabled = editable, modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Save")) }
        }
    }
}

@Composable
private fun CredentialsCard(onDirty: (Boolean) -> Unit, busy: Boolean, onChange: (String, String, String, String) -> Unit) {
    var oldU by remember { mutableStateOf("") }
    var oldP by remember { mutableStateOf("") }
    var newU by remember { mutableStateOf("") }
    var newP by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(oldU, oldP, newU, newP) { onDirty(listOf(oldU,oldP,newU,newP).any { it.isNotEmpty() }) }
    val valid = oldU.isNotBlank() && oldP.isNotBlank() && newU.isNotBlank() && newP.isNotBlank()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Change the panel login username and password. Enter the current ones to confirm."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Field(oldU, { oldU = it }, tr("Current username"))
            PasswordField(oldP, { oldP = it }, tr("Current password"))
            Field(newU, { newU = it }, tr("New username"))
            PasswordField(newP, { newP = it }, tr("New password"))
            Button(onClick = { confirm = true }, enabled = valid && !busy, modifier = Modifier.fillMaxWidth()) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(tr("Change credentials"))
            }
        }
    }
    if (confirm) {
        ConfirmDialog(
            title = tr("Change credentials?"),
            body = tr("The panel login changes immediately. Your API token keeps working, but other sessions are signed out."),
            confirmLabel = tr("Change"),
            onConfirm = { confirm = false; onChange(oldU, oldP, newU, newP) },
            onDismiss = { confirm = false },
        )
    }
}

@Composable
private fun TokenRow(token: ApiToken, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(token.name.ifBlank { "#${token.id}" }, style = MaterialTheme.typography.bodyLarge)
            val expired = token.expiresAt in 1..System.currentTimeMillis()
            val detail = listOfNotNull(
                tr(scopeLabel(token.scope)),
                token.expiresAt.takeIf { it > 0 }?.let {
                    (if (expired) tr("expired") else tr("until")) + " " + it.formatDate(LocalAppLanguage.current)
                },
            ).joinToString(" · ")
            Text(
                detail,
                style = MaterialTheme.typography.labelMedium,
                color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = token.enabled, onCheckedChange = onToggle)
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, contentDescription = tr("Delete"), tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun CreateTokenDialog(onConfirm: (String, String, Long) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var scope by remember { mutableStateOf(ApiTokenScope.ADMIN) }
    var days by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Create token")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, tr("Token name"))
                Text(tr("Scope"), style = MaterialTheme.typography.labelMedium)
                ApiTokenScope.ALL.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = scope == s, onClick = { scope = s })
                        Column {
                            Text(tr(scopeLabel(s)))
                            Text(
                                tr(scopeHelp(s)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Field(days, { days = it.filter(Char::isDigit).take(5) }, tr("Expires in, days (0 = never)"))
                Text(
                    tr("Scope and expiry need panel v3.7.0. An older panel ignores them and issues a full-access token."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val d = days.toLongOrNull() ?: 0
                    val expiresAt = if (d > 0) System.currentTimeMillis() + d * 86_400_000L else 0L
                    onConfirm(name, scope, expiresAt)
                },
                enabled = name.isNotBlank(),
            ) { Text(tr("Create")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

private fun scopeLabel(scope: String): String = when (scope) {
    ApiTokenScope.MONITOR -> "Monitor (read-only)"
    ApiTokenScope.NODE_SYNC -> "Node sync"
    ApiTokenScope.NODE_ADMIN -> "Node administrator"
    else -> "Admin (full access)"
}

private fun scopeHelp(scope: String): String = when (scope) {
    ApiTokenScope.MONITOR -> "Server status and metric history only."
    ApiTokenScope.NODE_SYNC -> "What a central panel needs: inbounds, clients, restart Xray."
    ApiTokenScope.NODE_ADMIN -> "Node sync plus starting panel updates. Needs panel v3.11.0."
    else -> "Everything the panel API can do."
}


@Composable
private fun NewTokenDialog(token: ApiToken, url: String, onDismiss: () -> Unit) {
    val qr = remember(token, url) { PanelQr.of(url, token.token) }
    var show by remember(token) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(tr("Token created")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Copy it now — it's shown only once and can't be retrieved later."),
                    style = MaterialTheme.typography.bodyMedium)
                Card {
                    Text(
                        token.token,
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (qr != null) {
                    OutlinedButton(onClick = { show = !show }) {
                        Text(tr(if (show) "Hide QR code" else "Show QR code"))
                    }
                    if (show) {
                        Text(tr("Anyone who scans this code gets the token's permissions."))
                        Text(qr.url)
                        val image = remember(qr) { runCatching { qrImageBitmap(qr.encode()) }.getOrNull() }
                        if (image == null) Text(tr("QR code unavailable."))
                        else Image(image, null, Modifier.align(Alignment.CenterHorizontally)
                            .size(256.dp).background(androidx.compose.ui.graphics.Color.White).padding(16.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { clipboard.setText(AnnotatedString(token.token)); onDismiss() }) { Text(tr("Copy & close")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Close")) } },
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel")) } },
    )
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String) {
    FormTextField(
        value = value, onValueChange = onChange, label = label, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    FormTextField(
        value = value, onValueChange = onChange, label = label, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}
