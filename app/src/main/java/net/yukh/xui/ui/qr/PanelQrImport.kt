package net.yukh.xui.ui.qr

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import net.yukh.xui.BuildConfig
import net.yukh.xui.i18n.tr

@Composable
internal fun PanelQrImport(onImport: (PanelQr) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<PanelQr?>(null) }
    fun accept(text: String?) {
        scanning = false
        val value = text?.let(PanelQr::parse)
        when {
            value == null -> error = "Invalid panel QR code or file."
            BuildConfig.GOOGLE_PLAY && !value.url.startsWith("https://") -> error = "HTTPS is required"
            else -> preview = value
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) scanning = true else error = "Camera unavailable. Open a QR image instead."
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            val text = withContext(Dispatchers.IO) { runCatching { readPanelFile(context, uri) }.getOrNull() }
            reading = false
            accept(text)
        }
    }
    OutlinedButton(onClick = { menu = true; error = null }, enabled = !reading, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.QrCodeScanner, null)
        Spacer(Modifier.width(8.dp))
        Text(tr("Connect by QR code"))
    }
    error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
    if (menu || scanning) {
        val close = { menu = false; scanning = false }
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = close,
            title = { Text(tr("Connect by QR code")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (scanning) {
                        Text(tr("Point the camera at the panel QR code."))
                        CameraPreview(::accept) {
                            scanning = false
                            error = "Camera unavailable. Open a QR image instead."
                        }
                    } else {
                        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                            Button(onClick = {
                                menu = false
                                permission.launch(Manifest.permission.CAMERA)
                            }, modifier = Modifier.fillMaxWidth()) { Text(tr("Scan QR code")) }
                        }
                        OutlinedButton(onClick = {
                            menu = false
                            try {
                                file.launch(arrayOf("image/*", "application/json", "text/plain"))
                            } catch (_: android.content.ActivityNotFoundException) {
                                error = "File picker unavailable."
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(tr("Open QR image or JSON")) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text(tr("Cancel")) } },
        )
    }
    preview?.let { qr ->
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { preview = null },
            title = { Text(tr("Check the panel address")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(qr.url); Text(tr("Only continue if you trust this panel.")) } },
            confirmButton = {
                TextButton(onClick = { preview = null; onImport(qr) }) { Text(tr("Fill in details")) }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text(tr("Cancel")) } },
        )
    }
}

@Composable
private fun CameraPreview(result: (String) -> Unit, unavailable: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember(context) { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val receive by rememberUpdatedState(result)
    val fail by rememberUpdatedState(unavailable)
    AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
    DisposableEffect(view, owner) {
        val worker = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(context)
        val finished = AtomicBoolean()
        val camera = runCatching { LifecycleCameraController(context) }.getOrNull()
        if (camera == null) fail() else {
            val ready = camera.initializationFuture
            ready.addListener({
                if (!finished.get()) try {
                    ready.get()
                    camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                    if (!camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                        camera.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                    }
                    camera.setImageAnalysisAnalyzer(worker) { image ->
                        try {
                            if (!finished.get()) decodeFrame(image)?.let { value ->
                                main.execute { if (finished.compareAndSet(false, true)) receive(value) }
                            }
                        } finally { image.close() }
                    }
                    view.controller = camera
                    camera.bindToLifecycle(owner)
                } catch (_: Exception) {
                    if (finished.compareAndSet(false, true)) fail()
                }
            }, main)
        }
        onDispose {
            finished.set(true)
            camera?.clearImageAnalysisAnalyzer()
            view.controller = null
            camera?.unbind()
            worker.shutdown()
        }
    }
}

private fun decodeFrame(image: ImageProxy): String? {
    val y = image.planes.firstOrNull() ?: return null
    val w = image.width
    val h = image.height
    if (y.pixelStride != 1 || w * h !in 1..8_000_000) return null
    val buf = y.buffer.duplicate()
    val offset = buf.position()
    if (buf.remaining() < (h - 1) * y.rowStride + w) return null
    val data = ByteArray(w * h)
    for (row in 0 until h) {
        buf.position(offset + row * y.rowStride)
        buf.get(data, row * w, w)
    }
    return decodePanelImage(PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false))
}

internal fun decodePanelImage(source: LuminanceSource): String? = try {
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
} catch (_: ReaderException) { null }

private fun readPanelFile(context: Context, uri: Uri): String? {
    if (uri.scheme != "content") return null
    val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        val output = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = stream.read(chunk)
            if (n <= 0) break
            if (output.size() + n > 8 * 1024 * 1024) return null
            output.write(chunk, 0, n)
        }
        output.toByteArray()
    } ?: return null
    if (bytes.size <= 4096 && bytes.decodeToString().trimStart().startsWith("{")) return bytes.decodeToString()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outWidth !in 1..16384 || opts.outHeight !in 1..16384) return null
    opts.inJustDecodeBounds = false
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 1600) {
        opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
    }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
    return try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        decodePanelImage(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
    } finally { bitmap.recycle() }
}
