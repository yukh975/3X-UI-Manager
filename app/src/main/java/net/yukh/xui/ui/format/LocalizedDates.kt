package net.yukh.xui.ui.format

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import net.yukh.xui.i18n.LANG_RU
import net.yukh.xui.i18n.LANG_ZH

internal fun localizedDate(
    millis: Long,
    lang: String,
    withTime: Boolean = false,
    zone: TimeZone = TimeZone.getDefault(),
    short: Boolean = false,
    seconds: Boolean = false,
): String {
    val pattern = when (lang) {
        LANG_RU -> if (short) "dd.MM" else "dd.MM.yyyy"
        LANG_ZH -> if (short) "M月d日" else "yyyy年M月d日"
        else -> if (short) "MMM d" else "MMM d, yyyy"
    } + when {
        seconds -> " HH:mm:ss z"
        withTime -> " HH:mm"
        else -> ""
    }
    return SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(millis))
}

internal fun Long.formatTimestamp(lang: String): String = localizedDate(this, lang, seconds = true)

private val isoReleaseDate = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}""")

/** A release date is a calendar day, independent of the reader's time zone. */
internal fun formatChangelogDate(date: String, lang: String): String {
    if (!isoReleaseDate.matches(date)) return date
    val utc = TimeZone.getTimeZone("UTC")
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = utc
        isLenient = false
    }
    val day = parser.parse(date, ParsePosition(0)) ?: return date
    return localizedDate(day.time, lang, zone = utc)
}

// Format only leading timestamps. Keep the original log, time, offset and message intact.
private val logDate = Regex("""^(\s*\[?)([0-9]{4}(?:-[0-9]{2}-|/[0-9]{2}/)[0-9]{2})(?=$|[\s\]]|T[0-9]{2}:[0-9]{2})""")

internal fun formatLogDate(line: String, lang: String): String {
    val match = logDate.find(line) ?: return line
    val raw = match.groupValues[2].replace('/', '-')
    val formatted = formatChangelogDate(raw, lang)
    if (formatted == raw) return line
    val rest = line.substring(match.value.length)
    return match.groupValues[1] + formatted + if (rest.startsWith('T')) " " + rest.drop(1) else rest
}
