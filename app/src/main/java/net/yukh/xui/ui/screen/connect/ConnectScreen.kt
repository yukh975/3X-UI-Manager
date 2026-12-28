package net.yukh.xui.ui.screen.connect

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.TextButton
import net.yukh.xui.ui.qr.PanelQrImport
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import net.yukh.xui.ui.components.isTelevision
import net.yukh.xui.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.i18n.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    onConnected: () -> Unit,
    addMode: Boolean = false,
    onClose: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    vm: ConnectViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    if (!locked) state.request?.let { prompt ->
        TrustDialog(prompt, { vm.submit(onConnected, prompt) }, vm::dismissRequest)
    }
    val editing = state.editingId != null
    val tv = isTelevision()
    val first = remember { FocusRequester() }
    val hasDemo = BuildConfig.GOOGLE_PLAY && !editing && !addMode
    if (tv) LaunchedEffect(Unit) { first.requestFocus() }
    var tokenVisible by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(tr(when {
                        editing -> "Edit panel"
                        addMode -> "Add panel"
                        else -> "Connect to panel"
                    }))
                },
                navigationIcon = {
                    if (onClose != null) {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr("Close"))
                        }
                    }
                },
                actions = {
                    // Settings are otherwise only in the signed-in ⋮ menu; expose
                    // them here so language / version / updates are reachable before
                    // the first sign-in (initial Connect screen only, not add-panel).
                    if (onSettings != null) {
                        IconButton(onClick = onSettings) {
                            net.yukh.xui.ui.screen.settings.UpdateIcon(Icons.Outlined.Settings, tr("Settings"))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                tr("Sign in with an API token. Requires panel v3.3.0 or newer."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (BuildConfig.GOOGLE_PLAY) {
                if (!editing && !addMode) {
                    OutlinedButton(
                        onClick = { vm.openDemo(onConnected) },
                        enabled = !state.submitting,
                        modifier = Modifier.fillMaxWidth().focusRequester(first),
                    ) { Text(tr("Explore demo (read only)")) }
                }
                Text(tr("Use HTTPS with a trusted certificate."), style = MaterialTheme.typography.bodyMedium)
            }
            if (!locked && !state.submitting && !state.keepToken && state.request == null) {
                PanelQrImport { qr ->
                    tokenVisible = false
                    vm.importQr(qr)
                }
            }
            FormTextField(
                value = state.url,
                onValueChange = vm::setUrl,
                label = tr("Panel URL"),
                hideHintOnFocus = true,
                hint = "https://panel.example.com:2053/",
                singleLine = true,
                modifier = Modifier.fillMaxWidth().then(if (hasDemo) Modifier else Modifier.focusRequester(first)),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                supportingText = { Text(tr("Include the webBasePath if your admin set one")) },
            )

            FormTextField(
                value = state.name,
                onValueChange = vm::setName,
                label = tr("Name (optional)"),
                hideHintOnFocus = true,
                hint = ConnectionProfile.hostLabel(ConnectionProfile.normalizeUrl(state.url)),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(tr("Shown in the panel switcher instead of the host.")) },
            )

            if (state.keepToken) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("API token"), style = MaterialTheme.typography.labelLarge)
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Text("••••••••", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { tokenVisible = false; vm.replaceToken(true) },
                            enabled = !state.submitting) { Text(tr("Change token")) }
                    }
                }
            } else {
                FormTextField(
                    value = state.token,
                    onValueChange = vm::setToken,
                    label = tr("API token"),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    supportingText = {
                        Text(
                            tr(
                                "Where to get it: open the panel in a browser, go to " +
                                    "Settings → Security → API Token, add a token, then copy " +
                                    "it here. (3x-ui tokens are full admin — keep it private.)",
                            ),
                        )
                    },
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                imageVector = if (tokenVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (tokenVisible) tr("Hide token") else tr("Show token"),
                            )
                        }
                    },
                )

                if (state.sameDestination) {
                    TextButton(onClick = { tokenVisible = false; vm.replaceToken(false) },
                        enabled = !state.submitting) { Text(tr("Keep current token")) }
                } else if (state.savedUrl != null) {
                    Text(tr("Enter a token for the new panel address."))
                }
            }

            if (BuildConfig.GOOGLE_PLAY) {
                TrustSwitch("Trust user-installed CAs", "Also trust Android user certificates for this panel only.",
                    state.trustUserCa, vm::setTrustUserCa)
            } else if (ConnectionProfile.normalizeUrl(state.url).startsWith("http://", ignoreCase = true)) {
                Text(tr("HTTP sends the admin token without encryption."), color = MaterialTheme.colorScheme.error)
            } else {
                TrustSwitch("Trust a specific certificate", "Verify the SHA-256 fingerprint for a self-signed panel.",
                    state.allowInsecureTls, vm::setAllowInsecureTls)
                if (state.allowInsecureTls) {
                    state.pin?.let { Text("SHA-256\n$it", style = MaterialTheme.typography.bodySmall) }
                } else {
                    TrustSwitch("Trust user-installed CAs", "Also trust Android user certificates for this panel only.",
                        state.trustUserCa, vm::setTrustUserCa)
                }
            }

            FormTextField(
                value = state.subBaseUrl,
                onValueChange = vm::setSubBaseUrl,
                label = tr("Subscription base URL (optional)"),
                hideHintOnFocus = true,
                hint = "https://panel.example.com:2096/sub/",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                supportingText = {
                    Text(
                        tr(
                            "Optional. The app reads the subscription base from the panel " +
                                "automatically. Set it here only for a reverse proxy whose " +
                                "public URL differs — e.g. https://host:2096/sub/.",
                        ),
                    )
                },
            )

            HorizontalDivider()

            Button(
                onClick = { vm.submit(onConnected) },
                enabled = state.canSubmit,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text("  " + tr(if (editing) "Saving…" else "Connecting…"))
                } else {
                    Text(tr(if (editing) "Save" else "Connect"))
                }
            }

            state.error?.let {
                Text(
                    text = tr(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
}

@Composable
private fun TrustSwitch(label: String, note: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr(label), style = MaterialTheme.typography.bodyLarge)
            Text(tr(note), style = MaterialTheme.typography.bodySmall)
        }
        val description = tr(label)
        Switch(
            checked = checked,
            onCheckedChange = toggle,
            modifier = Modifier.semantics { contentDescription = description },
        )
    }
}
