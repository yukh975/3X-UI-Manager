package net.yukh.xui.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

@Composable
internal fun isTelevision(): Boolean =
    LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION

/** A high-contrast D-pad cursor. Track the actual focused child, including after scrolling. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.tvCursor(): Modifier {
    if (!isTelevision()) return this
    var host by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var rect by remember { mutableStateOf<Rect?>(null) }
    return onGloballyPositioned { host = it }
        .onFocusedBoundsChanged { child ->
            val parent = host
            rect = if (parent?.isAttached == true && child?.isAttached == true) {
                parent.localBoundingBoxOf(child, clipBounds = false)
            } else null
        }
        .drawWithContent {
            drawContent()
            val bounds = rect ?: return@drawWithContent
            if (bounds.isEmpty) return@drawWithContent
            val radius = CornerRadius(10.dp.toPx())
            drawRoundRect(Color(0xff152454), bounds.topLeft, bounds.size, radius, style = Stroke(5.dp.toPx()))
            drawRoundRect(Color(0xff55edff), bounds.topLeft, bounds.size, radius, style = Stroke(2.dp.toPx()))
        }
}
