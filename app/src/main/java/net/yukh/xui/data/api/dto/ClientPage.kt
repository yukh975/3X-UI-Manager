package net.yukh.xui.data.api.dto

import kotlinx.serialization.Serializable

@Serializable
data class ClientPage(
    val items: List<Client> = emptyList(),
    val total: Int = 0,
    val filtered: Int = total,
    val groups: List<String> = emptyList(),
    val pageSize: Int = 100,
)
