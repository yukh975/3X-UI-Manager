package net.yukh.xui.ui.screen.settings

import net.yukh.xui.i18n.LocalAppLanguage
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import net.yukh.xui.ui.components.tvCursor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.xui.ui.components.isTelevision
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import net.yukh.xui.BuildConfig
import net.yukh.xui.i18n.tr

/**
 * App info, its own history, and the author's other projects — split out of
 * Settings so neither screen is a grab bag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onClose: () -> Unit) {
    AboutLayer(onClose) { AboutContent(onClose) }
}

// A full-size Compose surface hides the screen below but still lets a D-pad
// select its controls. A separate focus window keeps each TV page modal.
@Composable
private fun AboutLayer(onClose: () -> Unit, content: @Composable () -> Unit) {
    if (!isTelevision()) {
        content()
        return
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 44.dp, vertical = 24.dp).tvCursor(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(Modifier.widthIn(max = 1100.dp).fillMaxSize()) { content() }
        }
    }
}

@Composable
private fun AboutContent(onClose: () -> Unit) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var showPrivacy by remember { mutableStateOf(false) }
    var showChangelog by rememberSaveable { mutableStateOf(false) }
    var news by rememberSaveable { mutableStateOf<String?>(null) }
    val newsButton = remember { FocusRequester() }
    val historyButton = remember { FocusRequester() }
    val tv = isTelevision()
    val appVersion = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }

    val notices = net.yukh.xui.update.LocalReleaseNotices.current
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(tr("About")) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                        }
                    },
                )
                if (notices != null) InstalledPlayVersion(appVersion, notices)
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("3X-UI Manager", style = MaterialTheme.typography.titleLarge)
                    if (notices == null) Text(
                        "${tr("Version")}: $appVersion",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val linkColor = MaterialTheme.colorScheme.primary
                    Text(
                        buildAnnotatedString {
                            append("© 2026 Yuriy Khachaturian (")
                            withLink(
                                LinkAnnotation.Url(
                                    "https://yukh.net",
                                    TextLinkStyles(SpanStyle(color = linkColor)),
                                ),
                            ) { append("yukh.net") }
                            append(")")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (BuildConfig.GOOGLE_PLAY) {
                        if (notices != null) PlayUpdateControls(notices)
                        val update = notices?.available?.collectAsStateWithLifecycle()?.value
                        OutlinedButton(
                            onClick = { news = Changelog.newsVersion(appVersion, update) },
                            modifier = Modifier.fillMaxWidth().focusRequester(newsButton),
                        ) { Text(tr("What's new")) }
                        OutlinedButton(onClick = { showPrivacy = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Privacy policy"))
                        }
                    } else if (!BuildConfig.IN_APP_UPDATER) {
                        Text(
                            tr("Installed from F-Droid — updates come through the F-Droid catalog."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { showChangelog = true },
                        modifier = Modifier.fillMaxWidth().focusRequester(historyButton)) {
                        Text(tr("Version history"))
                    }
                    OutlinedButton(
                        onClick = { uriHandler.openUri("https://github.com/yukh975/3X-UI-Manager") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  " + tr("Project on GitHub"))
                    }
                }
            }

            Text(tr("Our projects"), style = MaterialTheme.typography.titleMedium)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    ProjectRow(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        title = tr("3x-ui manual"),
                        subtitle = tr("Documentation for the panel this app manages"),
                        onClick = { uriHandler.openUri("https://github.com/yukh975/3X-UI-Manual") },
                    )
                    HorizontalDivider()
                    ProjectRow(
                        icon = Icons.Outlined.CurrencyExchange,
                        title = tr("Currency Converter"),
                        subtitle = tr("Exchange rates for Android, on F-Droid"),
                        onClick = { uriHandler.openUri("https://f-droid.org/packages/net.yukh.currency") },
                    )
                    HorizontalDivider()
                    ProjectRow(
                        icon = Icons.Outlined.Terminal,
                        title = "TermiPort",
                        subtitle = tr("SSH terminal for Android and iOS"),
                        onClick = { uriHandler.openUri("https://termiport.com") },
                    )
                    HorizontalDivider()
                    ProjectRow(
                        icon = Icons.Outlined.PlayArrow,
                        title = "Twinbox",
                        subtitle = tr("IPTV and network video player for Android"),
                        onClick = { uriHandler.openUri("https://twinbox.yukh.net/") },
                    )
                    HorizontalDivider()
                    ProjectRow(
                        icon = Icons.Outlined.Dns,
                        title = "netadm.pro",
                        subtitle = tr("Tools for network and system administrators"),
                        onClick = { uriHandler.openUri("https://netadm.pro") },
                    )
                }
            }
        }
    }

    if (showPrivacy) {
        BackHandler { showPrivacy = false }
        val lang = LocalAppLanguage.current
        val policy = remember(lang) {
            context.assets.open("privacy-$lang.txt").bufferedReader().use { it.readText() }
        }
        AboutLayer({ showPrivacy = false }) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(tr("Privacy policy")) },
                        navigationIcon = {
                            IconButton(onClick = { showPrivacy = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                            }
                        },
                    )
                },
            ) { padding ->
                Text(policy, Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp))
            }
        }
    }

    if (showChangelog || news != null) {
        val closeReader: () -> Unit = {
            val target = if (news != null) newsButton else historyButton
            news = null
            showChangelog = false
            if (tv) target.requestFocus()
        }
        BackHandler(onBack = closeReader)
        AboutLayer(closeReader) {
            ChangelogScreen(version = news, onClose = closeReader)
        }
    }
}

@Composable
private fun ProjectRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
