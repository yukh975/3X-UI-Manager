package net.yukh.xui.ui.screen.clients

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import net.yukh.xui.data.api.dto.WireGuardDevicePatch
import net.yukh.xui.i18n.tr

@Composable
internal fun WireGuardDevicesDialog(state: ClientsUiState, vm: ClientsViewModel) {
    var edit by remember { mutableStateOf<DeviceEdit?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var subscription by remember { mutableStateOf<String?>(null) }
    val snapshot = state.wireGuardDevices
    val devices = snapshot?.inbounds.orEmpty().flatMap { it.devices }.distinctBy { it.id }
    val busy = state.wireGuardBusy

    AlertDialog(
        onDismissRequest = vm::closeWireGuardDevices,
        title = { Text(tr("WireGuard devices")) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (busy) CircularProgressIndicator()
                state.wireGuardError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = vm::refreshWireGuardDevices, enabled = !busy) { Text(tr("Retry")) }
                }
                if (snapshot != null) {
                    Text("${tr("Device limit")}: ${devices.size} / ${snapshot.limit}")
                    Row {
                        TextButton(
                            enabled = !busy && devices.isNotEmpty() && devices.size < snapshot.limit,
                            onClick = { edit = DeviceEdit("Add device", "") { vm.addWireGuardDevice(it) } },
                        ) { Text(tr("Add device")) }
                        TextButton(
                            enabled = !busy && devices.isNotEmpty(),
                            onClick = {
                                edit = DeviceEdit("Device limit", snapshot.limit.toString(), numeric = true) {
                                    vm.setWireGuardDeviceLimit(it.toInt())
                                }
                            },
                        ) { Text(tr("Edit limit")) }
                    }
                    for (device in devices) {
                        HorizontalDivider()
                        val primary = device.id == "primary"
                        Text(
                            if (primary) tr("Primary device") else device.name,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(tr(if (device.enable) "Enabled" else "Disabled"))
                        snapshot.inbounds.forEach { inbound ->
                            val addresses = inbound.devices.firstOrNull { it.id == device.id }?.allowedIPs.orEmpty()
                            if (addresses.isNotEmpty()) Text("#${inbound.inboundId} · ${addresses.joinToString()}")
                        }
                        if (!primary) {
                            Row {
                                TextButton(enabled = !busy, onClick = {
                                    edit = DeviceEdit("Rename", device.name) {
                                        vm.updateWireGuardDevice(device.id, WireGuardDevicePatch(name = it))
                                    }
                                }) { Text(tr("Rename")) }
                                TextButton(enabled = !busy, onClick = {
                                    vm.updateWireGuardDevice(device.id, WireGuardDevicePatch(enable = !device.enable))
                                }) { Text(tr(if (device.enable) "Disable device" else "Enable device")) }
                                TextButton(enabled = !busy, onClick = { deleteId = device.id }) {
                                    Text(tr("Remove"))
                                }
                            }
                        }
                        val base = state.selectedSubUrl
                        if (device.enable && !base.isNullOrBlank()) {
                            TextButton(enabled = !busy, onClick = {
                                subscription = Uri.parse(base).buildUpon()
                                    .appendQueryParameter("wgDevice", device.id).build().toString()
                            }) { Text(tr("Device subscription")) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = vm::closeWireGuardDevices) { Text(tr("Close")) }
        },
    )
    edit?.let { prompt ->
        var input by remember(prompt) { mutableStateOf(prompt.initial) }
        val value = input.trim()
        val valid = if (prompt.numeric) {
            value.toIntOrNull()?.let { it in devices.size.coerceAtLeast(1)..32 } == true
        } else {
            value.isNotEmpty() && value.codePointCount(0, value.length) <= 64
        }
        AlertDialog(
            onDismissRequest = { edit = null },
            title = { Text(tr(prompt.title)) },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filterNot { char -> char == '\r' || char == '\n' } },
                    singleLine = true,
                    label = { Text(tr(if (prompt.numeric) "Device limit" else "Device name")) },
                )
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = { edit = null; prompt.save(value) }) {
                    Text(tr("Save"))
                }
            },
            dismissButton = { TextButton(onClick = { edit = null }) { Text(tr("Cancel")) } },
        )
    }
    deleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(tr("Remove WireGuard device?")) },
            confirmButton = {
                TextButton(onClick = { deleteId = null; vm.deleteWireGuardDevice(id) }) { Text(tr("Remove")) }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text(tr("Cancel")) } },
        )
    }
    subscription?.let { url ->
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { subscription = null },
            title = { Text(tr("Device subscription")) },
            text = { QrAndLink(url, context) },
            confirmButton = { TextButton(onClick = { subscription = null }) { Text(tr("Close")) } },
        )
    }
}

private data class DeviceEdit(
    val title: String,
    val initial: String,
    val numeric: Boolean = false,
    val save: (String) -> Unit,
)
