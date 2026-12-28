package net.yukh.xui.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.GregorianCalendar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.yukh.xui.BuildConfig

/** The website announces a published version. Only Play decides account/device eligibility. */
@Serializable
data class ReleaseNotice(val versionName: String, val versionCode: Int, val channel: String, val sizeBytes: Long? = null)

internal const val NOTICE_DAY = 86_400_000L
private const val MAX_BYTES = 512

internal val LocalReleaseNotices = androidx.compose.runtime.staticCompositionLocalOf<ReleaseNotices?> { null }

internal enum class NoticeSource(val path: String) {
    PUBLIC("version.json"), INTERNAL("version-internal.json");

    fun accepts(channel: String) = when (this) {
        PUBLIC -> channel == "alpha" || channel == "production"
        INTERNAL -> channel == "internal"
    }
}

internal fun decodeNotice(raw: String, source: NoticeSource = NoticeSource.PUBLIC): ReleaseNotice? = try {
    require(raw.length <= MAX_BYTES)
    // This flat format contains no escapes, nested values or repeated fields.
    require(raw.count { it == '{' } == 1 && '[' !in raw && '\\' !in raw)
    val fields = Json.parseToJsonElement(raw).jsonObject
    require(raw.count { it == ':' } == fields.size)
    require(fields["versionCode"]?.jsonPrimitive?.isString == false)
    require("sizeBytes" !in fields || fields["sizeBytes"]?.jsonPrimitive?.isString == false)
    val notice = Json.decodeFromJsonElement(ReleaseNotice.serializer(), fields)
    require("sizeBytes" !in fields || notice.sizeBytes != null)
    require(notice.sizeBytes == null || notice.sizeBytes > 0)
    require(source.accepts(notice.channel))
    require(Regex("""[0-9]{2}\.[0-9]{1,2}\.[0-9]{1,2}\.[1-9][0-9]{0,9}""").matches(notice.versionName))
    val (yy, mm, dd, build) = notice.versionName.split('.').map { it.toInt() }
    GregorianCalendar(2000 + yy, mm - 1, dd).apply { isLenient = false }.timeInMillis
    // Same mapping as scripts/stamp-version.sh, independent of the calendar.
    require(build in 95..2_099_000_000 && notice.versionCode.toLong() == 1_000_000L + build)
    notice
} catch (_: IllegalArgumentException) {
    null
}

internal fun ReleaseNotice?.newerThan(installed: Int) = this?.takeIf { it.versionCode > installed }

internal fun checkDue(now: Long, previous: Long, interval: Long = NOTICE_DAY) =
    previous <= 0 || now < previous || now - previous >= interval

private class InvalidNotice : IOException()

// Bound total elapsed time, including DNS and servers that trickle data between read timeouts.
// The worker has no access to UI/cache state. A late response cannot change the result.
internal suspend fun timedRead(timeoutMs: Long = 10_000, read: () -> String): String =
    withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine<String> { continuation ->
            Dispatchers.IO.dispatch(EmptyCoroutineContext) {
                if (continuation.isActive) continuation.resumeWith(runCatching(read))
            }
        }
    } ?: throw IOException("Update server timeout")

internal suspend fun readReleaseNotes(version: String, language: String): String {
    require(BuildConfig.GOOGLE_PLAY)
    require(language in setOf("ru", "en", "zh"))
    require(Regex("""[0-9]{2}\.[0-9]{1,2}\.[0-9]{1,2}\.[0-9]{1,10}""").matches(version))
    return timedRead { readSite("releases/$language/$version.txt", 64 * 1024) }
}

private fun readSite(path: String, limit: Int): String {
    val connection = URL("https://yukh.net/3x-ui-manager/$path").openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 4000
        connection.readTimeout = 4000
        connection.setRequestProperty("Accept", if (path.endsWith(".json")) "application/json" else "text/plain")
        connection.setRequestProperty("Cache-Control", "no-cache")
        if (connection.responseCode != 200 || connection.contentLength > limit) throw InvalidNotice()
        return connection.inputStream.use { input ->
            val buffer = ByteArray(limit + 1)
            var count = 0
            while (count <= limit) {
                val read = input.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            if (count > limit) throw InvalidNotice()
            String(buffer, 0, count, Charsets.UTF_8)
        }
    } finally {
        connection.disconnect()
    }
}

enum class NoticeCheck { AVAILABLE, CURRENT, OFFLINE, FAILED }

/** No scheduler or install permissions. Refresh on foreground entry, including a TV waking up. */
class ReleaseNotices internal constructor(
    private val prefs: android.content.SharedPreferences,
    private val connected: () -> Boolean,
    private val fetch: (NoticeSource) -> String = { readSite(it.path, MAX_BYTES) },
    private val clock: () -> Long = System::currentTimeMillis,
    private val internetAvailable: () -> Boolean = connected,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("release_notice", Context.MODE_PRIVATE),
        { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null },
        // Some TVs cannot reach Android's validation server. Try our site first.
        internetAvailable = {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            manager?.getNetworkCapabilities(manager.activeNetwork)
                ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        },
    )

    private val selected = MutableStateFlow(
        if (prefs.getBoolean("internal", false)) NoticeSource.INTERNAL else NoticeSource.PUBLIC
    )
    internal val source = selected.asStateFlow()

    fun cached() = prefs.getString("published", null)?.let { decodeNotice(it, selected.value) }
        .newerThan(BuildConfig.VERSION_CODE)

    // This preference is local to the device. It does not enroll the user in a Play track.
    @Synchronized
    internal fun setSource(next: NoticeSource) {
        if (next == selected.value) return
        sequence++
        checkingManually = null
        automatic = null
        prefs.edit().putBoolean("internal", next == NoticeSource.INTERNAL)
            .remove("published").remove("checked").remove("failed").remove("retry").apply()
        current.value = null
        lastSuccess.value = 0L
        selected.value = next
    }

    private val current = MutableStateFlow(cached())
    val available = current.asStateFlow()

    val lastSuccess = MutableStateFlow(prefs.getLong("checked", 0L))
    val frequency = MutableStateFlow(prefs.getLong("period", NOTICE_DAY).takeIf { it in periods } ?: NOTICE_DAY)

    fun setPeriod(period: Long) {
        require(period in periods)
        prefs.edit().putLong("period", period).apply()
        frequency.value = period
    }

    companion object {
        val periods = listOf(NOTICE_DAY / 24, NOTICE_DAY, NOTICE_DAY * 7, 0L)
    }

    // Active only while the app is visible. An offline manual attempt also gets one retry.
    suspend fun monitor(context: Context) = coroutineScope {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        launch {
            callbackFlow {
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: android.net.Network) { trySend(Unit) }
                    override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) {
                        if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) trySend(Unit)
                    }
                }
                if (manager == null || runCatching { manager.registerDefaultNetworkCallback(callback) }.isFailure) {
                    close()
                    return@callbackFlow
                }
                awaitClose { runCatching { manager.unregisterNetworkCallback(callback) } }
            }.collect {
                if (prefs.getBoolean("retry", false)) {
                    delay(400)
                    if (prefs.getBoolean("retry", false) && connected()) request(false, retry = true)
                }
            }
        }
        combine(frequency, source) { period, _ -> period }.collectLatest { period ->
            if (period == 0L) return@collectLatest
            while (true) {
                refresh()
                val now = clock()
                val next = maxOf(lastSuccess.value + period, prefs.getLong("failed", 0L) + NOTICE_DAY / 24)
                delay((next - now).coerceIn(60_000L, period))
            }
        }
    }

    private fun due(): Boolean {
        val now = clock()
        return frequency.value != 0L && checkDue(now, lastSuccess.value, frequency.value) &&
            checkDue(now, prefs.getLong("failed", 0L), NOTICE_DAY / 24)
    }

    // A slow background response must not overwrite a more recent manual check.
    private var sequence = 0L
    private var checkingManually: Long? = null
    private var automatic: Long? = null

    suspend fun refresh(): ReleaseNotice? {
        request(manual = false)
        return available.value
    }

    suspend fun checkNow(): NoticeCheck = request(manual = true) ?: NoticeCheck.FAILED

    private suspend fun request(manual: Boolean, retry: Boolean = false): NoticeCheck? = withContext(Dispatchers.IO) {
        val (ticket, origin) = synchronized(this@ReleaseNotices) {
            if (checkingManually != null || (!manual && (automatic != null || (!retry && !due())))) return@withContext null
            if (retry && !prefs.getBoolean("retry", false)) return@withContext null
            val id = ++sequence
            if (manual) checkingManually = id else automatic = id
            id to selected.value
        }
        try {
            if (!connected()) {
                synchronized(this@ReleaseNotices) {
                    if (ticket == sequence) prefs.edit().putBoolean("retry", true).apply()
                }
                return@withContext NoticeCheck.OFFLINE
            }
            val raw = timedRead { fetch(origin) }
            ensureActive()
            val result = decodeNotice(raw, origin) ?: throw InvalidNotice()
            val newer = result.newerThan(BuildConfig.VERSION_CODE)
            synchronized(this@ReleaseNotices) {
                if (ticket != sequence) return@withContext null
                lastSuccess.value = clock()
                prefs.edit().putString("published", raw).putLong("checked", lastSuccess.value)
                    .remove("failed").remove("retry").apply()
                current.value = newer
            }
            if (newer == null) NoticeCheck.CURRENT else NoticeCheck.AVAILABLE
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: IOException) {
            ensureActive()
            synchronized(this@ReleaseNotices) {
                if (ticket == sequence) prefs.edit().putLong("failed", clock())
                    .putBoolean("retry", error !is InvalidNotice).apply()
            }
            // An HTTP or format error is an answer from the server, even on an unvalidated TV network.
            if (error is InvalidNotice || runCatching { internetAvailable() }.getOrDefault(true)) {
                NoticeCheck.FAILED
            } else {
                NoticeCheck.OFFLINE
            }
        } catch (_: SecurityException) {
            NoticeCheck.FAILED
        } finally {
            synchronized(this@ReleaseNotices) {
                if (checkingManually == ticket) checkingManually = null
                if (automatic == ticket) automatic = null
            }
        }
    }
}
