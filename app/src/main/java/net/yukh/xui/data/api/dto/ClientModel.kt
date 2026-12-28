package net.yukh.xui.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Mirrors the panel's `model.Client` — the body shape for client create
 * (wrapped in [ClientCreatePayload]) and update (sent directly).
 *
 * Leave [id]/[password]/[auth]/[subId] empty on create: the panel fills
 * them per the target inbound's protocol (fillProtocolDefaults in
 * web/service/client.go). [totalGB] is in BYTES despite the name — the panel
 * compares it directly against byte counters.
 */
@Serializable
data class ClientModel(
    val id: String = "",
    val email: String = "",
    val password: String = "",
    val auth: String = "",
    val secret: String = "",
    val adTag: String = "",
    val privateKey: String = "",
    val publicKey: String = "",
    val preSharedKey: String = "",
    val allowedIPs: List<String> = emptyList(),
    // Null leaves it out of the payload: panel v3.8.0 reads a missing value as "keep
    // what is stored" but writes an explicit 0 into every client, tunnel or not.
    @Serializable(with = KeepAliveSerializer::class)
    val keepAlive: String? = null,
    val security: String = "auto",
    val flow: String = "",
    val limitIp: Int = 0,
    val totalGB: Long = 0,
    val expiryTime: Long = 0,
    val enable: Boolean = true,
    val tgId: Long = 0,
    val subId: String = "",
    val group: String = "",
    val comment: String = "",
    val reset: Int = 0,
    val resetDay: Int = 0,
    val resetMax: Int = 0,
    val resetWeekday: Int = 0,
    // Null leaves it out (explicitNulls = false); the panel then clears the reverse tag.
    val reverse: JsonObject? = null,
    val trafficReset: String = "never",
    val trafficResetDay: Int = 1,
    val limitHwid: Int = 0,
    val wgDeviceLimit: Int? = null,
    val clientHostRuleIds: List<Int>? = null,
    val forwardedPorts: String = "",
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class ClientCreatePayload(
    val client: ClientModel,
    val inboundIds: List<Int>,
)
