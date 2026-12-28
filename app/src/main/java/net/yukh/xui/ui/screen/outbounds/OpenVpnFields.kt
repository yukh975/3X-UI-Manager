package net.yukh.xui.ui.screen.outbounds

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import net.yukh.xui.ui.components.FormTextField
import net.yukh.xui.data.api.dto.outboundTag
import net.yukh.xui.data.json.*
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.Field
import net.yukh.xui.ui.components.SwitchRow

private const val MAX_PROFILE_BYTES = 128 * 1024

@Composable
internal fun OpenVpnFields(
    vm: OutboundsViewModel,
    editing: EditingOutbound,
    enabled: Boolean,
    onChange: (JsonObject) -> Unit,
    onValidated: (JsonObject?) -> Unit,
) {
    val draft = editing.draft
    val settings = draft.child("settings")
    val tag = draft.outboundTag()
    val state by vm.state.collectAsStateWithLifecycle()
    val saved = state.outbounds.getOrNull(editing.index)
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var report by remember(settings) { mutableStateOf<JsonObject?>(null) }
    var diagnostic by remember(tag) { mutableStateOf("") }
    val notRunning = tr("No active session. Check saved settings and Xray status.")
    var status by remember(tag) { mutableStateOf("") }
    fun update(next: JsonObject) {
        onValidated(null)
        onChange(draft.put("settings", next))
        error = false
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = ByteArray(MAX_PROFILE_BYTES + 1)
                    val size = requireNotNull(resolver.openInputStream(uri)).use { stream ->
                        var count = 0
                        while (count < bytes.size) {
                            val read = stream.read(bytes, count, bytes.size - count)
                            if (read <= 0) break
                            count += read
                        }
                        count
                    }
                    require(size in 1..MAX_PROFILE_BYTES)
                    bytes.decodeToString(0, size, throwOnInvalidSequence = true)
                }.getOrNull()
            }
            if (text == null) error = true
            else if (vm.state.value.editing == editing) update(settings.putString("profile", text))
            busy = false
        }
    }
    Text(tr("OpenVPN (experimental)"))
    if (!enabled) {
        Text(tr("OpenVPN is disabled on this panel"))
        return
    }
    OutlinedButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) {
        Text(tr("Load .ovpn file"))
    }
    val profile = settings.string("profile")
    FormTextField(
        value = profile, enabled = !busy, modifier = Modifier.fillMaxWidth(), maxLines = 7,
        label = ".ovpn · UTF-8 · 128 KiB",
        onValueChange = { update(settings.putString("profile", it)) },
    )
    Field(tr("Username"), settings.string("username")) { update(settings.putString("username", it)) }
    FormTextField(
        value = settings.string("password"), label = tr("Password"),
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(), singleLine = true,
        onValueChange = { update(settings.putString("password", it)) },
    )
    Field("serverName", settings.string("serverName")) { update(settings.putString("serverName", it)) }
    SwitchRow(tr("Enabled"), !settings.bool("disabled")) { update(settings.putBool("disabled", !it)) }
    val validSize = profile.isNotBlank() && profile.encodeToByteArray().size <= MAX_PROFILE_BYTES &&
        listOf("username", "password", "serverName").all { settings.string(it).encodeToByteArray().size <= 255 }
    Button(enabled = !busy && validSize, onClick = {
        busy = true
        error = false
        onValidated(null)
        scope.launch {
            val result = vm.preflight(settings)
            if (vm.state.value.editing?.draft?.child("settings") == settings) {
                report = result.getOrNull()
                diagnostic = result.exceptionOrNull()?.message.orEmpty()
                error = result.isFailure
                if (report?.bool("validated") == true) onValidated(settings)
            }
            busy = false
        }
    }) { Text(tr("Check profile")) }
    report?.let { result ->
        Text(tr(if (result.bool("validated")) "Profile validated" else "Profile check failed"))
        val entries = result.array("entries").map { it.asObject() } + listOfNotNull(result["terminal"] as? JsonObject)
        for (entry in entries.distinct()) {
            Text(listOf("№" + entry.int("line"), entry.string("directive"), entry.string("capability"),
                entry.string("code")).filter { it.isNotBlank() }.joinToString(" · "))
        }
    }
    if (saved?.outboundTag() == tag && saved.string("protocol") == "openvpn") {
        fun refresh(reconnect: Boolean) {
            busy = true
            error = false
            scope.launch {
                val attempt = if (reconnect) vm.reconnect(tag) else null
                val result = vm.vpnStatus()
                val current = result.getOrNull()?.child(tag)
                diagnostic = (attempt?.exceptionOrNull() ?: result.exceptionOrNull())?.message.orEmpty()
                error = result.isFailure || attempt?.isFailure == true
                status = current?.string("state").orEmpty().ifBlank { if (error) "" else notRunning }
                current?.string("error")?.takeIf { it.isNotBlank() }?.let { diagnostic = it; error = true }
                busy = false
            }
        }
        TextButton(enabled = !busy, onClick = { refresh(false) }) { Text(tr("Status") + " " + status) }
        TextButton(enabled = !busy && saved == draft, onClick = { refresh(true) }) { Text(tr("Reconnect")) }
    }
    if (error) Text(tr("OpenVPN operation failed") + " " + diagnostic, color = MaterialTheme.colorScheme.error)
}
