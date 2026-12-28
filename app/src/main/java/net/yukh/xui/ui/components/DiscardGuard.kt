package net.yukh.xui.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import net.yukh.xui.i18n.tr

@Composable
internal fun discardGuard(dirty: Boolean, close: () -> Unit): () -> Unit {
    var confirm by remember { mutableStateOf(false) }
    val back: () -> Unit = { if (dirty) confirm = true else close() }
    BackHandler(onBack = back)
    if (confirm) ConfirmDialog(
        title = tr("Discard changes?"), text = tr("You have unsaved changes."),
        confirmLabel = tr("Discard"), destructive = true,
        onConfirm = { confirm = false; close() }, onDismiss = { confirm = false })
    return back
}
