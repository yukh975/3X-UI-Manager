package net.yukh.xui

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import net.yukh.xui.data.api.DemoPanel
import net.yukh.xui.ui.screen.connect.ConnectUiState
import net.yukh.xui.ui.screen.connect.formOf
import net.yukh.xui.data.api.XuiApiFactory
import net.yukh.xui.data.prefs.ConnectionAuth
import net.yukh.xui.data.prefs.ConnectionProfile
import org.junit.Assert.*
import org.junit.Test

class PlayTest {
    private val json = Json { ignoreUnknownKeys = true }
    @Test fun demoIsNotALoginTemplate() {
        val demo = ConnectionProfile(DemoPanel.URL, auth = ConnectionAuth.Token("demo"), name = "Demo")
        assertEquals(ConnectUiState(), formOf(demo))
        val real = demo.copy(baseUrl = "https://real.example.com/secret/", auth = ConnectionAuth.Token("real"))
        val restored = requireNotNull(formOf(real))
        assertEquals(real.baseUrl, restored.url)
        assertEquals("Demo", restored.name)
        assertEquals("", restored.token)
        assertEquals("real", restored.resolveToken(real))
        assertFalse(restored.copy(url = "https://other.example/").canSubmit)
        assertTrue(requireNotNull(formOf(demo.copy(auth = ConnectionAuth.Token("other")))).keepToken)
    }

    @Test fun offlinePanel() = runBlocking {
        assertEquals(if (BuildConfig.DEBUG) "net.yukh.manager3xui.debug" else "net.yukh.manager3xui", BuildConfig.APPLICATION_ID)
        assertFalse(BuildConfig.IN_APP_UPDATER)
        val api = XuiApiFactory.tokenAuthed(ConnectionProfile(DemoPanel.URL, auth = ConnectionAuth.Token("demo")), json)
        assertTrue(api.getServerStatus().obj!!.xrayRunning)
        assertEquals(8, api.listClients().obj!!.size)
        assertEquals(4, api.listInbounds().obj!!.size)
        assertEquals(3, api.listNodes().obj!!.size)
        assertFalse(api.restartXray().success)
        assertFalse(api.getDb().isSuccessful)
        assertTrue(api.subInfo("https://demo.invalid/sub/test").enabled)
    }

    @Test fun httpRejectedEvenForLegacyProfile() = runBlocking {
        val api = XuiApiFactory.tokenAuthed(ConnectionProfile("http://demo.invalid/", auth = ConnectionAuth.Token("demo"), httpConfirmed = true), json)
        assertEquals("HTTPS is required", runCatching { api.getServerStatus() }.exceptionOrNull()?.message)
    }
}
