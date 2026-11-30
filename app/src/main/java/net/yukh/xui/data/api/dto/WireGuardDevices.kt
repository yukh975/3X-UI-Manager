package net.yukh.xui.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class WireGuardDevices(val limit: Int, val inbounds: List<WireGuardDeviceInbound>)

@Serializable
data class WireGuardDeviceInbound(val inboundId: Int, val devices: List<WireGuardDevice>)

@Serializable
data class WireGuardDevice(
    val id: String,
    val name: String,
    val enable: Boolean,
    val allowedIPs: List<String>? = null,
)

@Serializable
data class WireGuardDeviceName(val name: String)

@Serializable
data class WireGuardDeviceLimit(val limit: Int)

@Serializable
data class WireGuardDevicePatch(val name: String? = null, val enable: Boolean? = null)
