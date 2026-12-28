package net.yukh.xui.ui.qr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The v1 proposal in MHSanaei/3x-ui#7885. Never deserialize a profile or trust flags. */
internal class PanelQr private constructor(val url: String, val token: String) {
    fun encode(): String = buildJsonObject {
        put("type", "3x-ui")
        put("version", 1)
        put("url", url)
        put("token", token)
    }.toString()

    companion object {
        private val tokenPattern = Regex("[A-Za-z0-9]{48}")
        private val address = Regex("""https?://(?:[A-Za-z0-9.-]+|\[[0-9a-fA-F:]+])(?::([0-9]{1,5}))?(/(?:[A-Za-z0-9._~!$&'()*+,=:/;-]|%[0-9a-fA-F]{2})*)?""")
        private val keys = setOf("type", "version", "url", "token")

        fun of(url: String, token: String): PanelQr? {
            if (url.length !in 8..1500 || !tokenPattern.matches(token)) return null
            val match = address.matchEntire(url) ?: return null
            val port = match.groups[1]?.value
            if (port != null && port.toInt() !in 1..65535) return null
            if (match.groupValues[2].replace("%2e", ".", ignoreCase = true)
                    .split('/').any { it == "." || it == ".." }) return null
            return PanelQr(if (url.endsWith('/')) url else "$url/", token)
        }

        fun parse(raw: String): PanelQr? {
            if (raw.length !in 1..4096 || raw.count { it == '{' } != 1 || raw.count { it == '[' } > 1) return null
            val text = raw.trim()
            if (!text.startsWith('{') || text.count { it == '"' } != 14 || '\\' in text) return null
            return runCatching {
                val obj = Json.parseToJsonElement(text).jsonObject
                if (obj.keys != keys || obj["type"] != JsonPrimitive("3x-ui") || obj["version"] != JsonPrimitive(1)) return null
                fun string(key: String) = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                of(string("url") ?: return null, string("token") ?: return null)
            }.getOrNull()
        }
    }
}
