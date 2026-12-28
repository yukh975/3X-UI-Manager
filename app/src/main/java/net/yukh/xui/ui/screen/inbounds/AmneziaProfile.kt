package net.yukh.xui.ui.screen.inbounds

import android.util.Base64
import java.security.SecureRandom
import kotlinx.serialization.json.JsonObject
import net.yukh.xui.data.json.putBool
import net.yukh.xui.data.json.putInt
import net.yukh.xui.data.json.putString

/** Change only generation-specific fields. Keep existing peers, addresses and server keys. */
internal fun generateAmneziaProfile(server: JsonObject, generation: String): JsonObject {
    require(generation in listOf("1.0", "2.0", "3.1"))
    val random = SecureRandom()
    fun pick(low: Int, high: Int) = low + random.nextInt(high - low + 1)
    val modern = generation == "3.1"
    val ranges = generation == "2.0"
    val s4 = if (generation == "1.0") 0 else pick(12, 27)
    // Transport packets in 2.0 have a 32-byte base and 16-byte payload alignment.
    fun padding(base: Int, low: Int, high: Int, excludedSize: Int = -1): Int {
        while (true) {
            val size = pick(low, high)
            if (base + size != excludedSize && (!ranges || (base + size - s4 - 32) % 16 != 0)) return size
        }
    }
    val s1 = padding(148, 15, 150)
    val s2 = padding(92, 15, 150, 148 + s1)
    val s3 = if (s4 == 0) 0 else padding(64, 12, 55, 92 + s2)
    val min = pick(20, 100)
    var result = server.putInt("jc", pick(3, 6)).putInt("jmin", min).putInt("jmax", min + pick(50, 250))
        .putInt("s1", s1).putInt("s2", s2).putInt("s3", s3).putInt("s4", s4)
        .putBool("randomTrailers", modern).putBool("disableCookies", modern)
    for (i in 1..4) {
        val start = pick(5, 499_990_000) + (i - 1) * 500_000_000
        val header = if (ranges) "$start-" + (start + pick(100, 5000)) else start.toString()
        result = result.putString("h$i", header)
    }
    for (i in 1..5) {
        result = result.putString("i$i", if (i == 1 && s4 > 0) "<r " + pick(32, 256) + ">" else "")
    }
    val key = if (modern) Base64.encodeToString(ByteArray(32).also(random::nextBytes), Base64.NO_WRAP) else ""
    val rekey = pick(100, 120)
    val rekeyMax = rekey + pick(10, 40)
    val reject = rekeyMax + pick(30, 60)
    val windows = mapOf(
        "contentPaddingAddition" to "12-40", "rekeyAfterTime" to "$rekey-$rekeyMax",
        "rekeyTimeout" to "4-7", "rejectAfterTime" to "$reject-" + (reject + pick(30, 90)),
        "keepaliveTimeout" to "9-14", "maxHandshakeAttempts" to "20-35",
    )
    for ((field, value) in windows) result = result.putString(field, if (modern) value else "")
    return result.putString("headerProtectionKey", key)
}
