package net.yukh.xui.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ClientUsageHistory(
    val lifetimeUp: Long = 0,
    val lifetimeDown: Long = 0,
    val currentUp: Long = 0,
    val currentDown: Long = 0,
    val windows: List<ClientTrafficWindow> = emptyList(),
    val nodes: List<ClientNodeUsage> = emptyList(),
    val changes: List<ClientChange> = emptyList(),
)

@Serializable
data class ClientTrafficWindow(val at: Long, val up: Long, val down: Long, val reason: String)

@Serializable
data class ClientNodeUsage(val nodeId: Int, val nodeName: String, val up: Long, val down: Long)

@Serializable
data class ClientChange(
    val at: Long,
    val field: String,
    val oldValue: String = "",
    val newValue: String = "",
    val source: String = "",
)

@Serializable
data class ClientHwidBlock(val blocked: Boolean)
