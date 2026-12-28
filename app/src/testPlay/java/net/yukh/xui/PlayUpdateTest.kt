package net.yukh.xui

import android.content.SharedPreferences
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import net.yukh.xui.ui.screen.settings.PLAY_URL
import net.yukh.xui.ui.screen.settings.WakeKeys
import net.yukh.xui.update.*
import org.junit.Assert.*
import org.junit.Test

class PlayUpdateTest {
    private val data = mutableMapOf<String, Any?>()
    private inline fun <reified T> fake(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private val prefs: SharedPreferences = fake { method, args ->
        when (method) {
            "edit" -> {
                lateinit var editor: SharedPreferences.Editor
                editor = fake { operation, values ->
                    when (operation) {
                        "remove" -> data.remove(values[0])
                        "apply" -> Unit
                        else -> data[values[0] as String] = values[1]
                    }
                    editor
                }
                editor
            }
            else -> data[args[0]] ?: args[1]
        }
    }

    private fun body(offset: Int = 1, channel: String = "alpha"): String {
        val code = BuildConfig.VERSION_CODE + offset
        return """{"versionName":"27.1.1.${code - 1_000_000}","versionCode":$code,"channel":"$channel"}"""
    }

    @Test fun packageAndCacheSurviveRestartAndOfflineButNotInstallation() = runBlocking {
        assertEquals("https://play.google.com/store/apps/details?id=" +
            BuildConfig.APPLICATION_ID.removeSuffix(".debug"), PLAY_URL)
        var raw = body()
        val first = ReleaseNotices(prefs, { true }, { raw })
        assertEquals(NoticeCheck.AVAILABLE, first.checkNow())
        val previous = first.available.value
        raw = "<html>"
        assertEquals(NoticeCheck.FAILED, first.checkNow())
        assertEquals(previous, first.available.value)
        val offline = ReleaseNotices(prefs, { false }, { error("offline") })
        assertEquals(NoticeCheck.OFFLINE, offline.checkNow())
        assertEquals(previous, offline.available.value)
        assertEquals(true, data["retry"])
        val failed = ReleaseNotices(prefs, { true }, { throw IOException() })
        assertEquals(NoticeCheck.FAILED, failed.checkNow())
        assertEquals(previous, failed.available.value)
        data["published"] = body(0)
        assertNull(ReleaseNotices(prefs, { false }).available.value)
    }

    @Test fun manualBypassesIntervalAndErrorsAndRespectsChannel() = runBlocking {
        var requests = 0
        val service = ReleaseNotices(prefs, { true }, {
            requests++
            if (it == NoticeSource.INTERNAL) body(3, "internal") else body(0)
        })
        assertEquals(NOTICE_DAY, service.frequency.value)
        service.refresh()
        service.refresh()
        assertEquals(1, requests)
        assertEquals(NoticeCheck.CURRENT, service.checkNow())
        service.setPeriod(0)
        service.setSource(NoticeSource.INTERNAL)
        service.refresh()
        assertEquals(2, requests)
        assertEquals(0L, service.lastSuccess.value)
        assertEquals(NoticeCheck.AVAILABLE, service.checkNow())
        val restart = ReleaseNotices(prefs, { true })
        assertEquals(NoticeSource.INTERNAL, restart.source.value)
        assertEquals(0L, restart.frequency.value)
        assertEquals("internal", restart.available.value?.channel)
        restart.setSource(NoticeSource.PUBLIC)
        assertNull(restart.available.value)
        assertNull(data["published"])
    }

    @Test fun lateAutomaticResponseCannotOverwriteNewerManualResult() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val service = ReleaseNotices(prefs, { true }, {
            if (started.count > 0) {
                started.countDown()
                release.await(4, TimeUnit.SECONDS)
                body(0)
            } else body(2)
        })
        val background = async(Dispatchers.Default) { service.refresh() }
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertEquals(NoticeCheck.AVAILABLE, service.checkNow())
        } finally { release.countDown() }
        background.await()
        assertEquals(BuildConfig.VERSION_CODE + 2, service.available.value?.versionCode)
    }

    @Test fun remoteWakeDoesNotDismissListing() {
        val wake = WakeKeys()
        wake.start()
        assertTrue(wake.consume(50, true))
        wake.stop(55)
        assertTrue(wake.consume(50, false))
        assertTrue(wake.consume(56, false))
        assertFalse(wake.consume(57, true))
        assertFalse(wake.consume(57, false))
    }
}
