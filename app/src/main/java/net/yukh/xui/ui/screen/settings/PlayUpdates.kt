package net.yukh.xui.ui.screen.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.isTelevision
import net.yukh.xui.update.*
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal const val PLAY_URL = "https://play.google.com/store/apps/details?id=net.yukh.manager3xui"

private fun openListing(context: Context): Boolean {
    for (target in listOf("com.android.vending", null)) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_URL)).setPackage(target)
        try {
            if (target == null) {
                intent.addCategory(Intent.CATEGORY_BROWSABLE)
                // Android TV 14 can claim HTTPS links with a no-op BrowserStub.
                // Do not treat this as a successful launch. Unknown handlers still get a try.
                if (intent.resolveActivity(context.packageManager)?.packageName ==
                    "com.android.tv.frameworkpackagestubs") return false
            }
            context.startActivity(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Try the normal HTTPS handler next.
        } catch (_: SecurityException) {
            // Managed devices can disable an installed handler.
        }
    }
    return false
}

@Composable
internal fun UpdateIcon(icon: ImageVector, description: String? = null) {
    val update = LocalReleaseNotices.current?.available?.collectAsStateWithLifecycle()?.value
    if (update == null) {
        Icon(icon, description)
    } else {
        val alpha by rememberInfiniteTransition(label = "update").animateFloat(
            .55f, 1f, infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulse",
        )
        Icon(icon, listOfNotNull(description, tr("Update available")).joinToString(", "),
            tint = Color(0xff28ad60).copy(alpha = alpha))
    }
}

@Composable
internal fun InstalledPlayVersion(version: String, notices: ReleaseNotices) {
    val source by notices.source.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Version") + " " + version, Modifier.weight(1f, false))
        if (source == NoticeSource.INTERNAL) Text("INTERNAL", color = MaterialTheme.colorScheme.primary)
    }
}

private enum class Picker { SOURCE, PERIOD }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayUpdateControls(notices: ReleaseNotices) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val tv = isTelevision()
    val scope = rememberCoroutineScope()
    val last by notices.lastSuccess.collectAsStateWithLifecycle()
    val period by notices.frequency.collectAsStateWithLifecycle()
    val source by notices.source.collectAsStateWithLifecycle()
    val notice by notices.available.collectAsStateWithLifecycle()
    val check = remember { FocusRequester() }
    val store = remember { FocusRequester() }
    val interval = remember { FocusRequester() }
    var picker by remember { mutableStateOf<Picker?>(null) }
    var openingKey by remember { mutableStateOf<Key?>(null) }
    var qr by rememberSaveable { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var feedback by remember(source) { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    var storeSelected by rememberSaveable { mutableStateOf(notice != null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val missing = storeSelected && notice == null
    val preferred by rememberUpdatedState(if (storeSelected && !missing) store else check)
    LaunchedEffect(lifecycle, qr, missing) {
        if (missing) storeSelected = false
        if (tv && !qr) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withFrameNanos { }
            preferred.requestFocus()
        }
    }
    LaunchedEffect(attempt, feedback) {
        if (feedback.isNotEmpty()) {
            delay(3000)
            feedback = ""
        }
    }
    val periods = listOf(tr("Every hour"), tr("Every day"), tr("Every week"), tr("Manually"))
    val periodLabel = tr("Check frequency")
    Text(if (last == 0L) tr("No successful checks yet") else tr("Last successful check") + " " +
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT,
            Locale.forLanguageTag(language)).format(Date(last)), style = MaterialTheme.typography.bodySmall)
    notice?.let { release ->
        val size = release.sizeBytes?.let { " · " + Formatter.formatFileSize(context, it) }.orEmpty()
        if (feedback != "New version available") {
            Text(tr("Update available") + " " + release.versionName + size, color = MaterialTheme.colorScheme.primary)
        }
        if (release.channel != "production") {
            Text(if (release.channel == "internal") tr("Only for internal testers in Google Play.")
                else tr("Only for alpha testers in Google Play."), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (feedback.isNotEmpty()) {
        Text(tr(feedback) + if (feedback == "New version available") " " + notice?.versionName.orEmpty() else "",
            style = MaterialTheme.typography.bodyMedium)
    }
    val click: () -> Unit = {
        if (!checking) {
            storeSelected = false
            checking = true
            feedback = ""
            attempt++
            scope.launch {
                try {
                    feedback = when (notices.checkNow()) {
                        NoticeCheck.CURRENT -> "You already have the latest version."
                        NoticeCheck.AVAILABLE -> "New version available"
                        NoticeCheck.FAILED -> "Update check failed"
                        NoticeCheck.OFFLINE -> "No internet connection"
                    }
                } finally { checking = false }
            }
        }
    }
    val hold: (Key?) -> Unit = {
        if (!checking) {
            openingKey = it
            storeSelected = false
            picker = Picker.SOURCE
        }
    }
    // Keep the same focusable node during a request, including on D-pad devices.
    val color = MaterialTheme.colorScheme.primary.copy(alpha = if (checking) .55f else 1f)
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(check)
        .holdOk(hold, click).clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
        .semantics { if (checking) disabled() }
        .combinedClickable(role = Role.Button, onLongClick = { hold(null) }, onClick = click)
        .padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(if (checking) tr("Checking for updates…") else tr("Check for updates"),
            color = color, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
    if (notice != null) {
        Button(onClick = {
            storeSelected = true
            if (!openListing(context)) {
                if (tv) qr = true else {
                    attempt++
                    feedback = "Could not open the app page"
                }
            }
        }, modifier = Modifier.fillMaxWidth().focusRequester(store)) { Text(tr("Open in Google Play")) }
    }
    OutlinedButton(onClick = { picker = Picker.PERIOD },
        modifier = Modifier.fillMaxWidth().focusRequester(interval)) {
        Text(periodLabel + " · " + periods[ReleaseNotices.periods.indexOf(period)], textAlign = TextAlign.Center)
    }
    picker?.let { kind ->
        val channels = kind == Picker.SOURCE
        val options = if (channels) listOf(tr("Public (Alpha and Production)"), "INTERNAL") else periods
        val selected = if (channels) source.ordinal else ReleaseNotices.periods.indexOf(period)
        val initial = remember { FocusRequester() }
        val dismiss = {
            picker = null
            // The dialog still owns the window until the next composition.
            if (tv) scope.launch {
                withFrameNanos { }
                (if (channels) check else interval).requestFocus()
            }
            Unit
        }
        AlertDialog(onDismissRequest = dismiss,
            title = { Text(if (channels) tr("Update source") else periodLabel) },
            text = {
                LaunchedEffect(Unit) { withFrameNanos { }; initial.requestFocus() }
                Column(Modifier.verticalScroll(rememberScrollState()).onPreviewKeyEvent { event ->
                    if (openingKey != event.key) return@onPreviewKeyEvent false
                    val fresh = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                    if (fresh || event.type == KeyEventType.KeyUp) openingKey = null
                    !fresh
                }) {
                    if (channels) Text(tr("This device only. Access in Google Play stays the same."))
                    options.forEachIndexed { index, text ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .then(if (index == selected) Modifier.focusRequester(initial) else Modifier)
                            .clickable {
                                if (channels) notices.setSource(NoticeSource.entries[index])
                                else notices.setPeriod(ReleaseNotices.periods[index])
                                dismiss()
                            }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(index == selected, onClick = null)
                            Text(text, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = dismiss) { Text(tr("Close")) } })
    }
    if (qr) PlayListingQr { qr = false }
}

// Some remotes never send a long-press event. Time the hold even without key repeats.
@Composable
private fun Modifier.holdOk(onHold: (Key?) -> Unit, click: () -> Unit): Modifier {
    val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
    var pressed by remember { mutableStateOf<Key?>(null) }
    val hold by rememberUpdatedState(onHold)
    LaunchedEffect(pressed) {
        val key = pressed ?: return@LaunchedEffect
        delay(timeout)
        if (pressed == key) {
            pressed = null
            hold(key)
        }
    }
    return onFocusChanged { if (!it.hasFocus) pressed = null }.onPreviewKeyEvent { event ->
        val key = event.key
        if (key != Key.DirectionCenter && key != Key.Enter && key != Key.NumPadEnter) {
            return@onPreviewKeyEvent false
        }
        val native = event.nativeKeyEvent
        if (event.type == KeyEventType.KeyDown && native.repeatCount == 0) pressed = key
        if (event.type == KeyEventType.KeyDown && native.isLongPress && pressed == key) {
            pressed = null
            hold(key)
        }
        if (event.type == KeyEventType.KeyUp && pressed == key) {
            pressed = null
            if (!native.isCanceled) {
                if (native.eventTime - native.downTime >= timeout) hold(null) else click()
            }
        }
        true
    }
}
