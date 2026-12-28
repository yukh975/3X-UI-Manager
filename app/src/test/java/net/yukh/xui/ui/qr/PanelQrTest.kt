package net.yukh.xui.ui.qr

import org.junit.Test
import org.junit.Assert.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeWriter
import net.yukh.xui.data.prefs.ConnectionAuth
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.ui.screen.connect.ConnectUiState

class PanelQrTest {
    private val key = "Ab09".repeat(12)
    private val base = "https://panel.example.com:2053/private/"
    private val json = """{"type":"3x-ui","version":1,"url":"$base","token":"$key"}"""

    @Test fun roundTrip() {
        val qr = PanelQr.parse(json)!!
        assertEquals(base, qr.url)
        assertEquals(key, qr.token)
        assertEquals(json, qr.encode())
        assertEquals(base, PanelQr.of(base.dropLast(1), key)?.url)
        assertEquals("https://[::1]:8443/", PanelQr.of("https://[::1]:8443", key)?.url)
        assertEquals(key, PanelQr.parse("""{ "token": "$key", "version":1,"url":"$base","type":"3x-ui" }""")?.token)
    }

    @Test fun rejectInvalidInputs() {
        listOf("vless://user@example.com", "otpauth://totp/?secret=BAD", key, "",
            json.replace("3x-ui", "other"), json.replace(":1,", ":2,"),
            json.replace(":1,", """:1,"version":1,"""), json.replace(key, "x"),
            json.replace(key, "a".repeat(64)), json.replace(key, "a".repeat(5000)),
            json.dropLast(1) + ""","allowInsecureTls":true}""",
            json.dropLast(1) + ""","trustUserCa":true}""",
        ).forEach { assertNull(PanelQr.parse(it)) }
        listOf("https://good@bad/", "https://p:65536/", "https://p:0/", "https://p?q=x",
            "https://p/#q", "javascript:alert(1)", "https://p/../", "https://p/%2e./",
            "https://p/\n", "https://p/\\x", "https://p/\u202e", "https://p/ a"
        ).forEach { assertNull(PanelQr.parse(json.replace(base, it))) }
    }
    @Test fun decodeRealQr() {
        val size = 481
        val code = QRCodeWriter().encode(json, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { if (code[it % size, it / size]) 0xff000000.toInt() else -1 }
        val decoded = decodePanelImage(RGBLuminanceSource(size, size, pixels))
        assertEquals(json, decoded)
    }

    @Test fun savedCredentialIsBoundToProfileAndDestination() {
        val profile = ConnectionProfile(base, auth = ConnectionAuth.Token(key), id = "one")
        val masked = ConnectUiState(url = base, savedUrl = base, editingId = "one")
        assertTrue(masked.canSubmit)
        assertTrue(masked.token.isEmpty())
        assertEquals(key, masked.resolveToken(profile))
        assertNull(masked.resolveToken(profile.copy(id = "two")))
        assertNull(masked.resolveToken(null))
        val moved = masked.copy(url = base + "other/")
        assertFalse(moved.canSubmit)
        assertNull(moved.resolveToken(profile))
        val replacement = masked.copy(replacingToken = true)
        assertFalse(replacement.canSubmit)
        assertNull(replacement.resolveToken(profile))
        assertEquals("new", replacement.copy(token = "new").resolveToken(profile))
        assertEquals(key, replacement.copy(replacingToken = false).resolveToken(profile))
    }
}
