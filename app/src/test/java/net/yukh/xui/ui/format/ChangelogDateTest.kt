package net.yukh.xui.ui.format

import net.yukh.xui.i18n.LANG_EN
import net.yukh.xui.i18n.LANG_RU
import net.yukh.xui.i18n.LANG_ZH
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogDateTest {
    @Test fun usesAppLanguageAndPadsRussianDayAndMonth() {
        val date = "2026-03-07"
        assertEquals("07.03.2026", formatChangelogDate(date, LANG_RU))
        assertEquals("Mar 7, 2026", formatChangelogDate(date, LANG_EN))
        assertEquals("2026年3月7日", formatChangelogDate(date, LANG_ZH))
    }

    @Test fun preservesCalendarDayAndYear() {
        assertEquals("27.12.2026", formatChangelogDate("2026-12-27", LANG_RU))
        assertEquals("29.02.2024", formatChangelogDate("2024-02-29", LANG_RU))
        assertEquals("01.01.2027", formatChangelogDate("2027-01-01", LANG_RU))
    }

    @Test fun keepsMissingInvalidAndAlreadyFormattedDates() {
        for (value in listOf("", "2026-02-29", "27.12.2026", "2026-12-27 (beta)")) {
            assertEquals(value, formatChangelogDate(value, LANG_RU))
        }
    }

    @Test fun displayOnlyLogTimestamp() {
        assertEquals("27.12.2026 12:13:14.123Z", formatLogDate("2026-12-27T12:13:14.123Z", LANG_RU))
        assertEquals("[Mar 2, 2026 08:15] test", formatLogDate("[2026/03/02 08:15] test", LANG_EN))
        assertEquals("2026年3月2日 08:15", formatLogDate("2026-03-02 08:15", LANG_ZH))
        for (line in listOf("17:32:08", "2026-02-30 00:00", "name 2026-03-04", "2026-03-04.example.org")) {
            assertEquals(line, formatLogDate(line, LANG_RU))
        }
    }

    @Test fun panelAndPhoneRepresentTheSameInstant() {
        val instant = 1_735_689_600_000L
        assertEquals("31.12.2024 16:00", instant.formatDateTimeInZone("America/Los_Angeles", LANG_RU))
        assertEquals("Jan 1, 2025 03:00", instant.formatDateTimeInZone("Europe/Moscow", LANG_EN))
        assertEquals("2025年1月1日 08:00", instant.formatDateTimeInZone("Asia/Shanghai", LANG_ZH))
        assertEquals(null, instant.formatDateTimeInZone("Local", LANG_RU))
        assertEquals("", 0L.formatDayMonth(LANG_RU))
    }
}
