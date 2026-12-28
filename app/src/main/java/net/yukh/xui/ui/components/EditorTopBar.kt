package net.yukh.xui.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import net.yukh.xui.i18n.tr

/** Keep the translated Save action visible without cutting words out of the title. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorTopBar(
    title: String,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val typography = MaterialTheme.typography
        val saveWidth = measurer.measure(tr("Save"), typography.labelLarge).size.width
        val available = with(LocalDensity.current) {
            // Back button, title spacing, and the text button's padding and minimum width.
            (maxWidth - 72.dp).roundToPx() - maxOf(64.dp.roundToPx(), saveWidth + 32.dp.roundToPx())
        }
        val style = when {
            measurer.measure(title, typography.titleLarge).size.width <= available -> typography.titleLarge
            measurer.measure(title, typography.titleMedium).size.width <= available -> typography.titleMedium
            else -> null
        }
        Column {
            TopAppBar(
                title = { if (style != null) Text(title, style = style) },
                navigationIcon = navigationIcon,
                actions = actions,
            )
            if (style == null) {
                Text(
                    title,
                    style = typography.titleMedium,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
        }
    }
}
