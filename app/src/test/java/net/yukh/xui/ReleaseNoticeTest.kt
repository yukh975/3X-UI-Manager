package net.yukh.xui

import net.yukh.xui.update.*
import org.junit.Assert.*
import org.junit.Test

class ReleaseNoticeTest {
    private val valid = """{"versionName":"26.12.26.137","versionCode":1000137,"channel":"alpha"}"""

    @Test fun compareActualPlayCodeAcrossChannels() {
        val alpha = checkNotNull(decodeNotice(valid))
        assertEquals(alpha, alpha.newerThan(1000136))
        assertNull(alpha.newerThan(1000137))
        assertNull(alpha.newerThan(1000138))
        assertEquals("production", decodeNotice(valid.replace("alpha", "production"))?.channel)
    }

    @Test fun streamsAreStrictlySeparate() {
        assertEquals("version.json", NoticeSource.PUBLIC.path)
        assertEquals("version-internal.json", NoticeSource.INTERNAL.path)
        val internal = valid.replace("alpha", "internal")
        assertNull(decodeNotice(internal))
        assertNull(decodeNotice(valid, NoticeSource.INTERNAL))
        assertNull(decodeNotice(valid.replace("alpha", "production"), NoticeSource.INTERNAL))
        assertEquals("internal", decodeNotice(internal, NoticeSource.INTERNAL)?.channel)
        assertNull(decodeNotice(internal.replace(".137", ".139"), NoticeSource.INTERNAL))
    }

    @Test fun playDatesMayOmitLeadingZeros() {
        for (date in listOf("27.1.2", "27.01.02", "27.12.3", "27.1.23")) {
            assertEquals("$date.137", decodeNotice(valid.replace("26.12.26", date))?.versionName)
        }
        assertNull(decodeNotice(valid.replace("26.12.26", "27.2.29")))
    }

    @Test fun rejectUnpublishedOrInconsistentResponses() {
        for (body in listOf("", "<html>", "{}", valid.repeat(20), valid.dropLast(1),
            valid.replace("alpha", "internal"), valid.replace(".137", ".138"),
            valid.replace("26.12.26", "26.02.31"), valid.replace(".137", ".9999999999"),
            valid.dropLast(1) + ""","url":"https://example.org/file.apk"}""")) {
            assertNull(decodeNotice(body))
        }
    }

    @Test fun dailyCheckAndClockCorrection() {
        assertTrue(checkDue(100, 0))
        assertFalse(checkDue(100 + NOTICE_DAY - 1, 100))
        assertTrue(checkDue(100 + NOTICE_DAY, 100))
        assertTrue(checkDue(100, 200))
    }

    @Test fun sizeIsOptionalAndMustBePositive() {
        fun sized(bytes: Long) = decodeNotice(valid.dropLast(1) + ""","sizeBytes":$bytes}""")
        assertNull(decodeNotice(valid)?.sizeBytes)
        assertNull(sized(0))
        assertNull(sized(-10))
        assertEquals(1024L, sized(1024)?.sizeBytes)
    }

    @Test fun deadlineDoesNotWaitForBlockedRead() {
        val latch = java.util.concurrent.CountDownLatch(1)
        try {
            val start = System.nanoTime()
            val failure = runCatching {
                kotlinx.coroutines.runBlocking {
                    timedRead(80) { latch.await(5, java.util.concurrent.TimeUnit.SECONDS); valid }
                }
            }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertTrue(System.nanoTime() - start < 3_000_000_000L)
        } finally { latch.countDown() }
    }

}
