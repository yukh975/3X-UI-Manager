package net.yukh.xui.ui.components

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import net.yukh.xui.i18n.LANG_RU
import net.yukh.xui.i18n.LANG_ZH
import net.yukh.xui.i18n.LocalAppLanguage

/** Give Material's calendar the selected language without changing the device locale. */
@Composable
internal fun LocalizedCalendar(content: @Composable () -> Unit) {
    val lang = LocalAppLanguage.current
    val base = LocalContext.current
    val config = LocalConfiguration.current
    val local = remember(base, config, lang) {
        val locale = when (lang) {
            LANG_RU -> Locale.forLanguageTag("ru-RU")
            LANG_ZH -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.US
        }
        base.createConfigurationContext(Configuration(config).apply { setLocale(locale) })
    }
    CompositionLocalProvider(
        LocalConfiguration provides local.resources.configuration,
        LocalContext provides local,
        content = content,
    )
}
