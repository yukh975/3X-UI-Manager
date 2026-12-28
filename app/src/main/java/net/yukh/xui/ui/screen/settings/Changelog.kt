package net.yukh.xui.ui.screen.settings

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.yukh.xui.BuildConfig
import net.yukh.xui.update.ReleaseNotice
import net.yukh.xui.update.readReleaseNotes
import net.yukh.xui.i18n.LANG_RU
import net.yukh.xui.i18n.LANG_ZH

/**
 * One released version as shown on the in-app changelog page: its number, its
 * date, and the "Added"/"Fixed"/… groups underneath.
 */
data class ChangelogRelease(
    val version: String,
    val date: String,
    val groups: List<ChangelogGroup>,
)

data class ChangelogGroup(val title: String, val items: List<String>)

/**
 * The app's own CHANGELOG, bundled into the APK at build time (see the
 * `copyChangelogs` task in app/build.gradle.kts) rather than fetched: the page
 * has to work offline, and the F-Droid build must never contact our
 * infrastructure. It therefore documents exactly the installed version and
 * everything before it — which is what a history page should show.
 */
object Changelog {

    // As in Twinbox, unpublished internal notes never come from the public website.
    internal fun newsVersion(installed: String, notice: ReleaseNotice?): String =
        notice?.takeIf { it.channel == "alpha" || it.channel == "production" }?.versionName
            ?: installed.removeSuffix("-debug")

    internal fun matchingEntry(text: String, version: String): ChangelogRelease? =
        parse(text).singleOrNull { it.version == version }

    internal suspend fun entries(context: Context, lang: String, version: String?): List<ChangelogRelease> =
        withContext(Dispatchers.IO) {
            val bundled = load(context, lang)
            if (version == null) return@withContext bundled
            val local = bundled.filter { it.version == version }
            if (local.isNotEmpty() || !BuildConfig.GOOGLE_PLAY ||
                version == BuildConfig.VERSION_NAME.removeSuffix("-debug")) return@withContext local

            val cache = context.getSharedPreferences("play_release_notes", Context.MODE_PRIVATE)
            val saved = cache.getString(lang, null)?.let { matchingEntry(it, version) }
            if (saved != null) return@withContext listOf(saved)
            val text = try {
                readReleaseNotes(version, lang)
            } catch (_: IOException) {
                return@withContext emptyList()
            } catch (_: SecurityException) {
                return@withContext emptyList()
            }
            val entry = matchingEntry(text, version) ?: return@withContext emptyList()
            cache.edit().putString(lang, text).apply()
            listOf(entry)
        }

    /** Parsed releases, newest first. Empty if the asset is missing/unreadable. */
    fun load(context: Context, lang: String): List<ChangelogRelease> {
        val asset = if (lang == LANG_RU) "changelog-ru.md" else "changelog-en.md"
        val text = runCatching {
            context.assets.open(asset).bufferedReader().use { it.readText() }
        }.getOrElse { return emptyList() }
        val releases = parse(text)
        if (lang != LANG_ZH) return releases
        val chinese = context.assets.open("changelog-zh.md").bufferedReader().use { parse(it.readText()) }
            .associateBy { it.version }
        return releases.map { chinese[it.version] ?: it }
    }

    /**
     * Parse the Keep-a-Changelog markdown we author: `## [1.2.3] — 2026-01-01`
     * headings, `### Added` groups, `- ` bullets. The file's own preamble (title,
     * format note, language switch link) sits before the first `## [` and is
     * skipped. Inline `**bold**` is left in place for the renderer to style.
     */
    internal fun parse(md: String): List<ChangelogRelease> {
        val releases = mutableListOf<ChangelogRelease>()
        var version: String? = null
        var date = ""
        var groups = mutableListOf<ChangelogGroup>()
        var groupTitle: String? = null
        var items = mutableListOf<String>()

        fun flushGroup() {
            val t = groupTitle
            if (t != null && items.isNotEmpty()) groups.add(ChangelogGroup(t, items.toList()))
            groupTitle = null
            items = mutableListOf()
        }
        fun flushRelease() {
            flushGroup()
            val v = version
            if (v != null && groups.isNotEmpty()) releases.add(ChangelogRelease(v, date, groups.toList()))
            version = null
            date = ""
            groups = mutableListOf()
        }

        for (raw in md.lineSequence()) {
            val line = raw.trimEnd()
            when {
                line.startsWith("## ") -> {
                    flushRelease()
                    // "## [0.10.2] — 2026-08-08"  (the dash may be em- or hyphen)
                    val head = line.removePrefix("## ").trim()
                    val v = Regex("""\[([^\]]+)]""").find(head)?.groupValues?.get(1)
                    if (v != null) {
                        version = v
                        date = head.substringAfter("]").trim().trimStart('—', '-', '–').trim()
                    }
                }
                line.startsWith("### ") -> {
                    if (version != null) {
                        flushGroup()
                        groupTitle = line.removePrefix("### ").trim()
                    }
                }
                line.startsWith("- ") -> {
                    if (version != null) items.add(line.removePrefix("- ").trim())
                }
                line.isBlank() -> Unit
                else -> {
                    // A wrapped continuation of the previous bullet.
                    if (version != null && items.isNotEmpty()) {
                        items[items.lastIndex] = items.last() + " " + line.trim()
                    }
                }
            }
        }
        flushRelease()
        return releases
    }
}
