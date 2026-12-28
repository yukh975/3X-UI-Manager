package net.yukh.xui.data.api

import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Offline example for anyone without a panel. Never forward a request to the network. */
internal object DemoPanel : Interceptor {
    const val URL = "https://demo.invalid/"
    private const val GB = 1073741824L
    private val names = listOf("atlas", "birch", "cedar", "delta", "ember", "fjord", "grove", "harbor")
    private val regions = listOf("Helsinki", "Berlin", "Lisbon", "Osaka")
    private val status = """
        {"cpu":23.6,"cpuCores":4,"logicalPro":8,"mem":{"current":3019898880,"total":8589934592},
         "disk":{"current":39513699123,"total":107374182400},"xray":{"state":"running","version":"26.9.11"},
         "panelVersion":"3.10.0","uptime":1056780,"loads":[0.42,0.36,0.28],"tcpCount":126,"udpCount":48,
         "netIO":{"up":1536000,"down":3920000},"publicIP":{"ipv4":"192.0.2.10"}}
    """.trimIndent()

    private fun inbound(i: Int): String {
        val protocol = listOf("vless", "trojan", "vmess", "shadowsocks")[i]
        val clients = names.drop(i * 2).take(2).joinToString { """{"email":"$it"}""" }
        return """{"id":${i+1},"remark":"${regions[i]}","enable":true,"protocol":"$protocol",
            "port":${listOf(443,8443,2083,9443)[i]},"tag":"in-${i+1}","trafficReset":"monthly",
            "up":${(i+2)*GB},"down":${(26-i*5)*GB},"total":${100*GB},"clientStats":[$clients]}"""
    }

    private fun data(path: String): String? = when {
        path == "server/status" -> status
        path == "server/getPanelUpdateInfo" -> """{"currentVersion":"3.10.0","latestVersion":"3.10.0"}"""
        path.startsWith("server/history/") -> {
            val end = System.currentTimeMillis() / 1000
            (0..60).joinToString(prefix = "[", postfix = "]") {
                """{"t":${end - (60-it)*60},"v":${20 + 8*kotlin.math.sin(it/3.0) + it%7}}"""
            }
        }
        path == "clients/list" -> names.mapIndexed { i, name ->
            """{"id":${i+1},"email":"$name","subId":"demo-$name","enable":true,
                "inboundIds":[${i/2+1}],"group":"${if (i<4) "Team" else "Lab"}",
                "traffic":{"up":${GB*(i+1)},"down":${GB*(12-i)},"total":${GB*(20+10*i)}}}"""
        }.joinToString(prefix = "[", postfix = "]")
        path == "clients/onlines" -> """["atlas","cedar","delta","grove"]"""
        path == "clients/onlinesByGuid" -> """{"main":["atlas","cedar"],"node1":["delta"],"node2":["grove"]}"""
        path == "clients/groups" -> """[{"name":"Team","clientCount":4},{"name":"Lab","clientCount":4}]"""
        path.startsWith("clients/links/") -> """["vless://00000000-0000-4000-8000-000000000001@demo.invalid:443#Demo"]"""
        path.startsWith("clients/usageHistory/") -> "{}"
        path.startsWith("clients/ips/") || path.startsWith("clients/hwids/") -> "[]"
        path == "inbounds/list" -> regions.indices.joinToString(prefix = "[", postfix = "]") { inbound(it) }
        path.startsWith("inbounds/get/") -> path.substringAfterLast('/').toIntOrNull()?.takeIf { it in 1..4 }?.let { inbound(it-1) }
        path == "nodes/list" -> (1..3).joinToString(prefix = "[", postfix = "]") {
            """{"id":$it,"guid":"node$it","name":"${regions[it]}","address":"node$it.invalid","port":443,
                "status":"online","latencyMs":${it*23},"cpuPct":${12+it*4},"memPct":${28+it*7},
                "uptimeSecs":${it*192340},"xrayVersion":"26.9.11","panelVersion":"3.10.0","clientCount":2,"inboundCount":1}"""
        }
        path == "setting/all" -> """{"subEnable":true,"subURI":"https://demo.invalid/sub/"}"""
        path == "setting/apiTokens" || path == "xray/outbound-subs" -> "[]"
        path == "xray/" -> JsonPrimitive("""{"xraySetting":{"outbounds":[{"tag":"direct","protocol":"freedom"},{"tag":"block","protocol":"blackhole"}],"routing":{"rules":[]},"dns":{"servers":["localhost"]}}}""").toString()
        else -> null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath.removePrefix("/panel/api/")
        val result = data(path)
        val body = when {
            request.url.encodedPath.startsWith("/sub/") -> """{"enabled":true,"used":"13 GB"}"""
            result != null -> """{"success":true,"obj":$result}"""
            else -> """{"success":false,"msg":"The demo panel is read only."}"""
        }
        // The database download endpoint expects a binary response, not an API envelope.
        return Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
            .code(if (path == "server/getDb") 403 else 200).message("Demo")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }
}
