package net.yukh.xui.ui.screen.xray

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.EditorTopBar
import net.yukh.xui.ui.components.PanelFeatureUnsupported
import net.yukh.xui.ui.components.ConfirmDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XrayConfigScreen(
    onClose: () -> Unit,
    vm: XrayConfigViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val close = net.yukh.xui.ui.components.discardGuard(state.dirty, onClose)
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmSave by remember { mutableStateOf(false) }
    val lang = LocalAppLanguage.current

    LaunchedEffect(Unit) { vm.load() }
    LaunchedEffect(state.savedMessage) {
        state.savedMessage?.let {
            snackbarHostState.showSnackbar(tr(lang, it))
            vm.dismissSavedMessage()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            EditorTopBar(
                title = tr("Xray config"),
                navigationIcon = {
                    IconButton(onClick = close) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                    }
                },
                actions = {
                    if (state.available) {
                        TextButton(onClick = { confirmSave = true }, enabled = !state.saving) {
                            if (state.saving) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(tr("Save"))
                            }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) { Snackbar { Text(it.visuals.message) } } },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                state.unsupported -> PanelFeatureUnsupported(tr("Xray config"))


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
                    // On v3.3.0 a token loads this fine; reaching here means the
                    // load genuinely failed (older panel, or a network error), so
                    // the message points at the login-session fallback.
                }

                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        tr("Full Xray config — outbounds, routing, DNS, etc. Same as the ") +
                            if (state.appliesOnSave) {
                                tr("panel's Xray Configuration page. The panel applies it on save — live where it can, restarting Xray only when a change needs it.")
                            } else {
                                tr("panel's Xray Configuration page. Save, then restart Xray to apply.")
                            },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FormTextField(
                        value = state.testUrl,
                        onValueChange = vm::setTestUrl,
                        label = tr("Outbound test URL"),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FormTextField(
                        value = state.configText,
                        onValueChange = vm::setConfigText,
                        label = tr("xray config (JSON)"),
                        inputModifier = Modifier.fillMaxWidth().heightIn(min = 360.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                    state.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    if (confirmSave) {
        ConfirmDialog(
            title = tr("Save Xray config?"),
            text = if (state.appliesOnSave) {
                tr("This replaces the panel's Xray configuration and applies it right away. A broken config can take Xray down.")
            } else {
                tr("This replaces the panel's Xray configuration. Restart Xray ") +
                    tr("afterwards to apply. A broken config can take Xray down.")
            },
            confirmLabel = tr("Save"),
            onConfirm = vm::save,
            onDismiss = { confirmSave = false },
            destructive = true,
        )
    }
}
