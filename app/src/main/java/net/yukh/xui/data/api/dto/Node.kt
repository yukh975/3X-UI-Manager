package net.yukh.xui.data.api.dto

import kotlinx.serialization.Serializable

/**
 * A remote panel registered as a node. GET /panel/api/nodes/list returns a
 * flat array of these. The first block is user-editable; the rest are
 * read-only fields filled by the central panel's heartbeat.
 */
@Serializable
data class Node(
    val id: Int = 0,
    val name: String = "",
    val remark: String = "",
    val scheme: String = "https",
    val address: String = "",
    val port: Int = 0,
    val basePath: String = "/",
    val apiToken: String = "",
    val enable: Boolean = true,
    val allowPrivateAddress: Boolean = false,
    val tlsVerifyMode: String = "verify",
    val pinnedCertSha256: String = "",
    // Route the panel→node API connection through this Xray outbound tag
    // (empty = direct). Panel v3.4.0.
    val outboundTag: String = "",
    // "all" or "selected" (only inboundTags are synced); the update overwrites both.
    val inboundSyncMode: String = "all",
    val inboundTags: List<String> = emptyList(),
    // The node's stable panelGuid — used to attribute online clients to the
    // server that physically hosts them (panel v3.4.0). Empty on older panels.
    val guid: String = "",
    // ---- read-only heartbeat status ----
    val status: String = "",
    val latencyMs: Long = 0,
    val xrayVersion: String = "",
    val panelVersion: String = "",
    val cpuPct: Double = 0.0,
    val memPct: Double = 0.0,
    val uptimeSecs: Long = 0,
    val lastError: String = "",
    val inboundCount: Int = 0,
    val clientCount: Int = 0,
    val netUp: Long? = null,
    val netDown: Long? = null,
    val heartbeatAgeMillis: Long? = null,
    val unavailableMetrics: List<String> = emptyList(),
    val transitive: Boolean = false,
    val configDirty: Boolean? = null,
    val xrayState: String = "",
    val xrayError: String = "",
    val routingHash: String = "",
    val routingError: String = "",
    val onlineObservation: kotlinx.serialization.json.JsonObject? = null,
    val telemetry: kotlinx.serialization.json.JsonObject? = null,
) {
    val online: Boolean get() = status.equals("online", ignoreCase = true)

    fun toModel(): NodeModel = NodeModel(
        id = id,
        name = name,
        remark = remark,
        scheme = scheme,
        address = address,
        port = port,
        basePath = basePath,
        // The panel never returns a node's token, so an edit leaves the stored one alone.
        apiToken = apiToken.ifBlank { null },
        enable = enable,
        allowPrivateAddress = allowPrivateAddress,
        tlsVerifyMode = tlsVerifyMode,
        pinnedCertSha256 = pinnedCertSha256,
        inboundSyncMode = inboundSyncMode,
        inboundTags = inboundTags,
        outboundTag = outboundTag,
    )
}

/** Response of POST /panel/api/nodes/mtls/ca — this panel's CA cert (PEM). */
@Serializable
data class MtlsCaResponse(val caCert: String = "")

/** Body for POST /panel/api/nodes/mtls/trustCA — the CA whose client certs this
 *  panel trusts (when it acts as a node); empty disables it. Applied on restart. */
@Serializable
data class MtlsTrustCaRequest(val caCert: String)

/** Body for POST /panel/api/nodes/updatePanel — node ids to self-update.
 *  `dev=true` installs the rolling dev-latest build instead of the stable release. */
@Serializable
data class NodeIdsRequest(val ids: List<Int>, val dev: Boolean = false)

/** Editable subset sent to POST /nodes/add and /nodes/update/:id. */
@Serializable
data class NodeModel(
    val id: Int = 0,
    val name: String = "",
    val remark: String = "",
    val scheme: String = "https",
    val address: String = "",
    val port: Int = 443,
    val basePath: String = "/",
    /** Null on an edit keeps the node's stored token (the key is left out): panel 3.8.0
     *  reads a present empty string as a new, empty token. */
    val apiToken: String? = null,
    val enable: Boolean = true,
    val allowPrivateAddress: Boolean = false,
    val tlsVerifyMode: String = "verify",
    val pinnedCertSha256: String = "",
    val inboundSyncMode: String = "all",
    val inboundTags: List<String> = emptyList(),
    val outboundTag: String = "",
)

@Serializable
data class NodeOverview(
    val nodes: List<Node>,
    val fleet: kotlinx.serialization.json.JsonObject,
)
