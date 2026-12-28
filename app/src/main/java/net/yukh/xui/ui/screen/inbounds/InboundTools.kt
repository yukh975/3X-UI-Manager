@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
package net.yukh.xui.ui.screen.inbounds

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.google.crypto.tink.subtle.X25519
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import net.yukh.xui.data.api.dto.InboundModel
import net.yukh.xui.data.api.dto.InboundTemplates
import net.yukh.xui.data.json.*
import net.yukh.xui.i18n.tr
import net.yukh.xui.ui.components.Field
import java.util.zip.*
import kotlin.io.encoding.Base64

internal fun freshClone(source: InboundModel, port: Int): InboundModel {
    var settings = source.settings.jsonObject.putArray("clients", emptyList()).put("peers", null)
    var stream = source.streamSettings.asObject()
    fun keys(url: Boolean = false): Pair<String, String> {
        val key = X25519.generatePrivateKey()
        fun encode(bytes: ByteArray) = if (url) Base64.UrlSafe.encode(bytes).trimEnd('=') else Base64.encode(bytes)
        return encode(key) to encode(X25519.publicFromPrivate(key))
    }
    fun password() = java.util.UUID.randomUUID().toString().replace("-", "")
    settings = when (source.protocol) {
        "wireguard" -> settings.put("pubKey",null).put("publicKey",null).putString("secretKey",keys().first)
        "amneziawg" -> {
            val server = settings.child("server")
            val generation = when {
                server.string("headerProtectionKey").isNotBlank() -> "3.1"
                server.string("h1").contains("-") || (server.int("s4") ?: 0) > 0 -> "2.0"
                else -> "1.0"
            }
            val (priv, pub) = keys()
            val generated = if (server.keys.any { it in listOf("jc","s1","h1","headerProtectionKey") })
                generateAmneziaProfile(server, generation) else server
            settings.put("server",generated.putString("privateKey",priv).putString("publicKey",pub))
        }
        "shadowsocks" -> settings.putString("password", InboundTemplates.shadowsocksKey(settings.string("method")))
        "http","mixed" -> settings.putArray("accounts", settings.array("accounts").map {
            buildJsonObject { put("user",password().take(10)); put("pass",password()) }
        })
        else -> settings
    }
    if ("realitySettings" in stream) {
        val (priv, pub) = keys(true)
        val r = stream.child("realitySettings")
        stream = stream.put("realitySettings", r.putString("privateKey",priv)
            .put("settings", r.child("settings").putString("publicKey",pub))
            .putStrings("shortIds",listOf(password().take(16))))
    }
    return source.copy(id = 0, tag = "", port = port, enable = false, total = 0, expiryTime = 0,
        listen = "", remark = source.remark + " (clone)", streamSettings = stream, settings = settings)
}

internal fun exportPeers(id: Int, host: String, input: java.io.Reader, output: java.io.OutputStream) {
    var count = 0
    var total = -1
    ZipOutputStream(output.buffered()).use { zip ->
        input.forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            val page = Json.parseToJsonElement(line).jsonObject
            val inbound = page.child("inbound")
            require(inbound.int("id") == id && page.int("peerOffset") == count)
            val expected = requireNotNull(page.int("totalPeers"))
            require(total == -1 || total == expected)
            total = expected
            val raw = inbound["settings"]
            val settings = if (raw is JsonPrimitive) Json.parseToJsonElement(raw.content).jsonObject else requireNotNull(raw).jsonObject
            val awg = inbound.string("protocol") == "amneziawg"
            val server = if (awg) settings.child("server") else settings
            val pub = if (awg) server.string("publicKey") else Base64.encode(X25519.publicFromPrivate(Base64.decode(server.string("secretKey"))))
            require(pub.isNotBlank())
            val address = host.ifBlank { inbound.string("shareAddr") }.trim().removeSurrounding("[","]")
            val endpoint = (if (':' in address) "[$address]" else address) + ":" + requireNotNull(inbound.int("port"))
            for (entry in settings.array("clients")) {
                val peer = entry.jsonObject
                count++
                val config = StringBuilder("[Interface]\n")
                fun field(name: String, value: String) {
                    require(!value.contains('\n') && !value.contains('\r'))
                    if (value.isNotBlank()) config.appendLine("$name = $value")
                }
                require(peer.string("privateKey").isNotBlank() && address.isNotBlank())
                field("PrivateKey", peer.string("privateKey"))
                field("Address", peer.strings("allowedIPs").joinToString())
                field("DNS", if (awg) listOf("primaryDns","secondaryDns").map { server.string(it) }.filter(String::isNotBlank).joinToString()
                    else server.string("dns").ifBlank { "1.1.1.1, 1.0.0.1" })
                if ((server.int("mtu") ?: 0) > 0) field("MTU", server.string("mtu"))
                if (awg) {
                    if ((server.int("mtu") ?: 0) <= 0)
                        field("MTU",(1420 - (server.int("s4") ?: 0).coerceAtLeast(0)).coerceAtLeast(1280).toString())
                    for (key in listOf("Jc","Jmin","Jmax","S1","S2","S3","S4","H1","H2","H3","H4","I1","I2","I3","I4","I5",
                        "HeaderProtectionKey","ContentPaddingAddition","RekeyAfterTime","RekeyTimeout","RejectAfterTime","KeepaliveTimeout","MaxHandshakeAttempts"))
                        field(key, server.string(key.replaceFirstChar { it.lowercase() }))
                    if (server.bool("randomTrailers")) field("RandomTrailers","on")
                    if (server.bool("disableCookies")) field("DisableCookies","on")
                }
                config.appendLine("\n[Peer]")
                field("PublicKey", pub)
                field("PresharedKey", peer.string("preSharedKey"))
                field("AllowedIPs",server.string("clientAllowedIPs").ifBlank { "0.0.0.0/0, ::/0" })
                field("Endpoint",endpoint)
                if ((peer.int("keepAlive") ?: 0) > 0) field("PersistentKeepalive", peer.string("keepAlive"))
                zip.putNextEntry(ZipEntry("peer-$count.conf"))
                zip.write(config.toString().toByteArray())
                zip.closeEntry()
            }
        }
        require(count > 0 && count == total) { "Incomplete peer export" }
    }
}

@Composable
internal fun InboundTools(state: InboundEditorState, vm: InboundsViewModel) {
    val original = state.loaded ?: return
    val clip = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tag = state.newTag ?: original.tag
    var hint by remember(state.id) { mutableStateOf("") }
    var message by remember(state.id) { mutableStateOf("") }
    var links by remember(state.id) { mutableStateOf(emptyList<String>()) }
    val saved = tr("Saved")
    val refs = tr("Routing rules / loopbacks")
    Field(tr("Tag"), tag, onChange = vm::tag)
    LaunchedEffect(tag) {
        hint = ""
        if (tag != original.tag) {
            delay(450)
            vm.repo.checkTag(state.id,tag.trim()).onSuccess {
                hint = if (it.bool("valid")) refs + " · " + it.string("routingRefs") + " / " + it.string("loopbackRefs")
                    else it.string("reason")
            }.onFailure { hint = it.message.orEmpty() }
        }
    }
    if (hint.isNotBlank()) Text(hint)
    OutlinedButton({ vm.cloneInbound() }, enabled = !state.saving) { Text(tr("Clone saved inbound")) }
    if (state.protocol == "mixed") {
        OutlinedButton(onClick = {
            if (links.isNotEmpty()) links = emptyList() else scope.launch {
                vm.repo.mixedLinks(state.id).onSuccess { data ->
                    links = data.array("endpoints").flatMap { ep ->
                        ep.jsonObject.array("links").flatMap { link ->
                            listOf("socks5","socks5h","http").map { link.jsonObject.string(it) }.filter(String::isNotBlank)
                        }
                    }
                }.onFailure { message = it.message.orEmpty() }
            }
        }) { Text(tr(if (links.isEmpty()) "Show proxy links" else "Hide")) }
        links.forEach { link -> TextButton({ clip.setText(AnnotatedString(link)) }) { Text(link) } }
    }
    if (state.protocol in listOf("wireguard","amneziawg")) {
        var host by remember(state.id) { mutableStateOf(if ((original.nodeId ?: 0) > 0) "" else vm.repo.panelHost()) }
        LaunchedEffect(state.id) {
            original.nodeId?.takeIf { it > 0 }?.let { id ->
                host = vm.destinations().getOrNull()?.find { it.id == id }?.address.orEmpty()
            }
        }
        val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            if (uri != null) scope.launch {
                message = try {
                    withContext(Dispatchers.IO) {
                        vm.repo.peerExport(state.id).use { body ->
                            require(body.contentType()?.subtype == "x-ndjson")
                            checkNotNull(context.contentResolver.openOutputStream(uri)).use { exportPeers(state.id,host,body.charStream(),it) }
                        }
                    }
                    saved
                } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message.orEmpty() }
            }
        }
        Field(tr("Endpoint host"), host) { host = it }
        OutlinedButton({ save.launch("peers-" + state.id + ".zip") }, enabled = host.isNotBlank()) { Text(tr("Export ZIP with private keys")) }
    }
    if (message.isNotBlank()) Text(message)
}
