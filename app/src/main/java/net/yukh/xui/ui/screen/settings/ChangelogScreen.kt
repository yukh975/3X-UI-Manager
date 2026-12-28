package net.yukh.xui.ui.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.key.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import net.yukh.xui.ui.components.isTelevision
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.format.formatChangelogDate

/** A single exact release for What's new, or the complete bundled archive. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogScreen(version: String? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val lang = LocalAppLanguage.current
    val tv = isTelevision()
    val back = remember { FocusRequester() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val entries = key(lang, version) {
        produceState<List<ChangelogRelease>?>(initialValue = null) {
            value = Changelog.entries(context, lang, version)
        }.value
    }
    LaunchedEffect(tv) { if (tv) back.requestFocus() }
    // The single release may be taller than a TV. Keep the back button focused
    // while arrows scroll the text. The archive has focusable release headers.
    Surface(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        val step = when (event.key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (!tv || version == null) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) {
            scope.launch { list.animateScrollBy(step * list.layoutInfo.viewportSize.height * .65f) }
        }
        true
    }) {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text(if (version == null) tr("Version history") else tr("What's new")) },
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.focusRequester(back)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Close"))
                    }
                },
            )
        }) { padding ->
            if (entries.isNullOrEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), Alignment.Center) {
                    Text(when {
                        entries == null -> tr("Loading release notes…")
                        version != null -> tr("Release notes unavailable for") + " " + version
                        else -> tr("No changelog available.")
                    }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(entries, key = { it.version }) { release ->
                        ReleaseCard(release, initiallyExpanded = release == entries.first(), single = version != null)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseCard(release: ChangelogRelease, initiallyExpanded: Boolean, single: Boolean) {
    var expanded by rememberSaveable(release.version) { mutableStateOf(initiallyExpanded) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().then(if (single) Modifier else Modifier.clickable { expanded = !expanded }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(release.version, style = MaterialTheme.typography.titleMedium)
                    if (release.date.isNotBlank()) {
                        val lang = LocalAppLanguage.current
                        Text(
                            remember(release.date, lang) { formatChangelogDate(release.date, lang) },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (!single) Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) tr("Collapse") else tr("Expand"),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    release.groups.forEach { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                group.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            group.items.forEach { item ->
                                Row {
                                    Text("•  ", style = MaterialTheme.typography.bodyMedium)
                                    Text(withBold(item), style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Render the changelog's `**bold**` spans; everything else is plain text. */
private fun withBold(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (true) {
        val open = text.indexOf("**", i)
        if (open < 0) { append(text.substring(i)); break }
        val close = text.indexOf("**", open + 2)
        if (close < 0) { append(text.substring(i)); break }
        append(text.substring(i, open))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(open + 2, close)) }
        i = close + 2
    }
}
