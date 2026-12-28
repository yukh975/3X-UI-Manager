package net.yukh.xui.ui.screen.settings

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.tvCursor

@Composable
internal fun PlayListingQr(close: () -> Unit) {
    val context = LocalContext.current
    val wake = remember { WakeKeys() }
    val focus = remember { FocusRequester() }
    var wakes by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_DREAMING_STARTED -> wake.start()
                    Intent.ACTION_DREAMING_STOPPED -> {
                        wake.stop(SystemClock.uptimeMillis())
                        wakes++
                    }
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Dialog(onDismissRequest = { if (!wake.dreaming) close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        LaunchedEffect(wakes) { withFrameNanos { }; focus.requestFocus() }
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp).tvCursor()
            .onPreviewKeyEvent {
                wake.consume(it.nativeKeyEvent.downTime,
                    it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0)
            }, verticalAlignment = Alignment.CenterVertically) {
            Code(PLAY_URL, Modifier.weight(1f).aspectRatio(1f))
            Column(Modifier.weight(1f).padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(tr("Scan with your phone to open the app in Google Play."),
                    color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
                Button(onClick = close, modifier = Modifier.focusRequester(focus)) { Text(tr("Close")) }
            }
        }
    }
}

@Composable
private fun Code(url: String, modifier: Modifier) {
    // Keep ZXing's four-module quiet zone, scale whole modules to exact device pixels.
    val bits = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
    Canvas(modifier.background(Color.White).testTag("about-qr")) {
        val step = (size.minDimension / bits.width).toInt().toFloat()
        val origin = ((size.minDimension - bits.width * step) / 2).toInt()
        for (x in 0 until bits.width) for (y in 0 until bits.height) {
            if (bits[x, y]) drawRect(Color.Black, Offset(origin + step * x, origin + step * y), Size(step, step))
        }
    }
}
