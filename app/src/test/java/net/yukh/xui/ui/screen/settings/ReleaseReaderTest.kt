package net.yukh.xui.ui.screen.settings

import java.io.File
import net.yukh.xui.BuildConfig
import net.yukh.xui.update.ReleaseNotice
import org.junit.Assert.*
import org.junit.Test

class ReleaseReaderTest {
    @Test fun exactVersionOnly() {
        val installed = "26.12.27.95"
        val next = ReleaseNotice("26.12.28.96", 1000096, "alpha")
        assertEquals(installed, Changelog.newsVersion("$installed-debug", null))
        assertEquals(installed, Changelog.newsVersion(installed, next.copy(channel = "internal")))
        assertEquals(next.versionName, Changelog.newsVersion(installed, next))
        assertEquals(next.versionName, Changelog.newsVersion(installed, next.copy(channel = "production")))
        val text = "## [26.12.28.96] — 2026-12-28\n### Changes\n- Works offline.\n"
        assertNull(Changelog.matchingEntry(text, "26.12.28.9"))
        assertNull(Changelog.matchingEntry(text + text, next.versionName))
        assertNull(Changelog.matchingEntry("<html>Error</html>", next.versionName))
        assertEquals(next.versionName, Changelog.matchingEntry(text, next.versionName)?.version)
    }

    @Test fun allThreeHistoriesStartWithThisBuild() {
        val version = BuildConfig.VERSION_NAME.removeSuffix("-debug")
        val files = listOf("CHANGELOG.md", "CHANGELOG.ru.md", "CHANGELOG.zh.md")
        for (name in files) {
            val file = File("../$name").takeIf { it.exists() } ?: File(name)
            val entries = Changelog.parse(file.readText())
            assertEquals(name, version, entries.first().version)
            assertEquals(name, 1, entries.count { it.version == version })
            assertEquals(name, entries.size, entries.distinctBy { it.version }.size)
        }
    }
}
