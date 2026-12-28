package net.yukh.xui.data.auth

import java.net.ServerSocket
import kotlin.concurrent.thread
import net.yukh.xui.data.api.dto.Node
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.yukh.xui.data.api.XuiApiFactory
import net.yukh.xui.data.prefs.ConnectionAuth
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.update.updateHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test

class PanelTransportTest {
    private val token = "test-only"
    private val seen = CopyOnWriteArrayList<String>()
    private val challenges = CopyOnWriteArrayList<TrustRequest>()

    private fun visit(profile: ConnectionProfile, url: String = profile.baseUrl): Int {
        val client = XuiApiFactory.panelClient(profile, token) { challenges.add(it) }
        return client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
    }

    private fun server(cert: HeldCertificate? = null, redirect: String? = null, run: (ConnectionProfile) -> Unit) {
        val bind = InetSocketAddress("127.0.0.1", 0)
        val server = if (cert == null) ServerSocket() else
            HandshakeCertificates.Builder().heldCertificate(cert).build().sslContext().serverSocketFactory.createServerSocket()
        server.bind(bind)
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 5000
                        val reader = socket.getInputStream().bufferedReader()
                        if (reader.readLine() == null) return@use
                        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        seen.add(headers.firstOrNull { it.startsWith("Authorization:", true) }?.substringAfter(": ") ?: "none")
                        val status = if (redirect == null) "204 No Content" else "302 Found\r\nLocation: $redirect"
                        socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    }
                } catch (_: IOException) {
                    // Rejected TLS handshakes and closing the fixture both abort a read.
                }
            }
        }
        try {
            val scheme = if (cert == null) "http" else "https"
            run(ConnectionProfile("$scheme://127.0.0.1:${server.localPort}/panel-path/",
                auth = ConnectionAuth.Token(token), allowInsecureTls = cert != null, trustUserCa = false))
        } finally {
            server.close()
            worker.join(5000)
            assertFalse(worker.isAlive)
        }
    }

    @Test fun selfSignedRequiresExplicitApprovalBeforeAnyHttpRequest() {
        val leaf = HeldCertificate.Builder().commonName("panel.test").build()
        server(leaf) { initial ->
            assertThrows(IOException::class.java) { visit(initial.copy(allowInsecureTls = false)) }
            assertTrue(challenges.isEmpty())
            assertThrows(IOException::class.java) { visit(initial) }
            assertTrue(seen.isEmpty())
            val prompt = challenges.first()
            assertNull(prompt.previous)
            assertEquals(leaf.certificate.fingerprint(), prompt.fingerprint)
            assertFalse(prompt.toString().contains("panel-path"))
            val saved = initial.approved(prompt)
            val restored = Json.decodeFromString<ConnectionProfile>(Json.encodeToString(saved))
            assertEquals(204, visit(restored))
            assertEquals(listOf("Bearer $token"), seen)
            assertThrows(IllegalArgumentException::class.java) {
                initial.copy(baseUrl = "https://different.example/").approved(prompt)
            }
            assertNull(saved.edited("https://other.example/", true, token, "", "").certificateSha256)
            assertNull(saved.edited(saved.baseUrl, false, token, "", "").certificateSha256)
            assertEquals(saved.certificateSha256, saved.edited(saved.baseUrl, true, token, "", "renamed").certificateSha256)
        }
    }

    @Test fun rotatedCertificateWithSameKeyRequiresNewApproval() {
        val original = HeldCertificate.Builder().commonName("panel.test").build()
        val renewal = HeldCertificate.Builder().keyPair(original.keyPair).commonName("panel.test").serialNumber(2).build()
        server(renewal) { initial ->
            val saved = initial.copy(certificateSha256 = original.certificate.fingerprint())
            assertThrows(IOException::class.java) { visit(saved) }
            assertTrue(seen.isEmpty())
            val change = challenges.first()
            assertEquals(original.certificate.fingerprint(), change.previous)
            assertEquals(renewal.certificate.fingerprint(), change.fingerprint)
            assertEquals(204, visit(saved.approved(change)))
            assertEquals(listOf("Bearer $token"), seen)
        }
    }

    @Test fun cleartextAndUpdatesCannotBypassConsent() {
        server { http ->
            assertThrows(IOException::class.java) { visit(http) }
            assertThrows(IOException::class.java) {
                updateHttpClient().newCall(Request.Builder().url(http.baseUrl).build()).execute().close()
            }
            assertTrue(seen.isEmpty())
            if (net.yukh.xui.BuildConfig.GOOGLE_PLAY) {
                assertTrue(challenges.isEmpty())
                assertThrows(IOException::class.java) { visit(http.copy(httpConfirmed = true)) }
                assertTrue(seen.isEmpty())
                return@server
            }
            val ok = http.approved(challenges.single())
            assertEquals(204, visit(ok))
            assertFalse(ok.edited(ok.baseUrl + "other/", false, token, "", "").httpConfirmed)
            assertThrows(IOException::class.java) { visit(ok, "http://localhost/") }
            val cert = HeldCertificate.Builder().commonName("panel.test").build()
            server(cert, http.baseUrl) { https ->
                assertEquals(302, visit(https.copy(certificateSha256 = cert.certificate.fingerprint())))
            }
            assertEquals(listOf("Bearer $token", "Bearer $token"), seen)
        }
    }

    @Test fun legacyProfilesKeepTheirIdentityAndNeedNoNewToken() {
        val old = """{"id":"keep","name":"office","baseUrl":"https://example.org/x/","subBaseUrl":"https://example.org/sub/","auth":{"type":"token","token":"test-only"}}"""
        val profile = Json.decodeFromString<ConnectionProfile>(old)
        assertTrue(profile.acceptsUserCa)
        val pinned = profile.copy(allowInsecureTls = true)
        assertFalse(pinned.acceptsUserCa)
        assertNull(pinned.certificateSha256)
        assertFalse(profile.httpConfirmed)
        val edit = profile.edited(profile.baseUrl, false, token, profile.subBaseUrl, profile.name, trustUserCa = false)
        assertEquals(profile.id, edit.id)
        assertEquals(profile.auth, edit.auth)
        assertFalse(edit.acceptsUserCa)
        assertTrue(edit.connectionDiffersFrom(profile))
        assertFalse(profile.edited("https://new.example/", false, token, "", "").acceptsUserCa)
    }

    @Test fun nodeTrustIsSeparateAndAnAdminPinTakesPriority() {
        val cert = HeldCertificate.Builder().commonName("node.test").build()
        server(cert) { profile ->
            val parent = profile.copy(baseUrl = "https://parent.example/")
            val node = Node(id = 4, tlsVerifyMode = "skip", apiToken = token)
            val key = "4 ${profile.baseUrl}"
            val child = parent.nodeConnection(node, profile.baseUrl, key)
            assertThrows(IOException::class.java) { visit(child) }
            val saved = parent.approved(challenges.first().copy(nodeKey = key))
            assertNull(saved.certificateSha256)
            assertEquals(204, visit(saved.nodeConnection(node, profile.baseUrl, key)))
            val other = saved.nodeConnection(node.copy(id = 5), profile.baseUrl, "5 ${profile.baseUrl}")
            assertNull(other.certificateSha256)
            val pin = node.copy(tlsVerifyMode = "pin", pinnedCertSha256 = "00".repeat(32))
            assertThrows(IOException::class.java) { visit(saved.nodeConnection(pin, profile.baseUrl, key)) }
            assertEquals(listOf("Bearer $token"), seen)
        }
    }

    @Test fun privateCaIsScopedAndStillChecksHostname() {
        val ca = HeldCertificate.Builder().commonName("Test CA").certificateAuthority(0).build()
        val store = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("private", ca.certificate)
        }
        fun connect(p: ConnectionProfile, trust: Boolean): Int {
            val client = okhttp3.OkHttpClient.Builder()
                .panelTransport(p.copy(allowInsecureTls = false, trustUserCa = trust), { fail("Unexpected prompt") }) { store }
                .addInterceptor(BearerInterceptor { token })
                .build()
            return client.newCall(Request.Builder().url(p.baseUrl).build()).execute().use { it.code }
        }
        val leaf = HeldCertificate.Builder().signedBy(ca).addSubjectAlternativeName("127.0.0.1").build()
        server(leaf) { p ->
            assertThrows(IOException::class.java) { connect(p, false) }
            assertEquals(204, connect(p, true))
            assertThrows(IOException::class.java) { connect(p, false) }
        }
        val wrong = HeldCertificate.Builder().signedBy(ca).addSubjectAlternativeName("wrong.example").build()
        server(wrong) { p -> assertThrows(IOException::class.java) { connect(p, true) } }
        assertEquals(listOf("Bearer $token"), seen)
    }
}
