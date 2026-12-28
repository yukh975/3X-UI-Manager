package net.yukh.xui.ui.screen.connect

import net.yukh.xui.ui.format.formatTimestamp
import net.yukh.xui.i18n.LocalAppLanguage
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.yukh.xui.data.auth.TrustRequest
import net.yukh.xui.i18n.tr

@Composable
internal fun TrustDialog(request: TrustRequest, accept: () -> Unit, dismiss: () -> Unit) {
    val http = request.fingerprint == null
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr(when {
            http -> "Connect over HTTP?"
            request.previous != null -> "Panel certificate changed"
            else -> "Verify panel certificate"
        })) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    request.nodeKey?.let { Text(tr("Node") + " #" + it.substringBefore(' ')) }
                    Text(request.endpoint, style = MaterialTheme.typography.titleSmall)
                    if (http) {
                        Text(tr("HTTP sends the admin token without encryption."), color = MaterialTheme.colorScheme.error)
                        Text(tr("Anyone on the network path could read it. Use HTTPS unless you trust this connection."))
                    } else {
                        Text(tr("Compare this fingerprint with the server using a trusted channel before sending the token."))
                        Text("SHA-256\n" + request.fingerprint, style = MaterialTheme.typography.titleSmall)
                        request.previous?.let { Text(tr("Previous SHA-256") + "\n" + it) }
                        if (System.currentTimeMillis() !in request.validFrom..request.expires) {
                            Text(tr("Certificate outside its validity period"), color = MaterialTheme.colorScheme.error)
                        }
                        Text(tr("Valid until") + " · " + request.expires.formatTimestamp(LocalAppLanguage.current))
                        Text(tr("Certificate subject") + "\n" + request.subject)
                        Text(tr("Certificate issuer") + "\n" + request.issuer)
                    }
                }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(tr("Cancel")) } },
        confirmButton = { TextButton(accept) { Text(tr(if (http) "Allow HTTP" else "Trust certificate")) } },
    )
}
