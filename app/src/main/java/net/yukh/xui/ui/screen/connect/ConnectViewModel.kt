package net.yukh.xui.ui.screen.connect

import net.yukh.xui.data.api.DemoPanel
import net.yukh.xui.BuildConfig
import net.yukh.xui.ui.qr.PanelQr
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.yukh.xui.data.auth.TrustRequest
import net.yukh.xui.data.auth.approved
import net.yukh.xui.data.prefs.ConnectionAuth
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.data.prefs.ConnectionStore
import net.yukh.xui.data.repo.PanelRepository

data class ConnectUiState(
    val url: String = "",
    val token: String = "",
    val allowInsecureTls: Boolean = false,
    val trustUserCa: Boolean = false,
    val pin: String? = null,
    val request: TrustRequest? = null,
    val subBaseUrl: String = "",
    val name: String = "",
    val editingId: String? = null,
    val savedUrl: String? = null,
    val replacingToken: Boolean = false,
    val submitting: Boolean = false,
    val error: String? = null,
) {
    val sameDestination: Boolean
        get() = savedUrl != null && savedUrl == ConnectionProfile.normalizeUrl(url)
    val keepToken: Boolean
        get() = sameDestination && !replacingToken

    internal fun resolveToken(old: ConnectionProfile?): String? {
        if (!keepToken) return token.trim().takeIf { it.isNotEmpty() }
        if (old == null || old.baseUrl != savedUrl || (editingId != null && old.id != editingId)) return null
        return (old.auth as? ConnectionAuth.Token)?.token
    }

    val canSubmit: Boolean
        get() = request == null && !submitting && url.isNotBlank() && (keepToken || token.isNotBlank())
}

internal fun formOf(p: ConnectionProfile): ConnectUiState? {
    if (p.auth !is ConnectionAuth.Token) return null
    // The built-in demo is a shortcut, not a user's login template.
    if (BuildConfig.GOOGLE_PLAY && p.baseUrl == DemoPanel.URL && p.auth.token == "demo") {
        return ConnectUiState()
    }
    return ConnectUiState(
        url = p.baseUrl,
        allowInsecureTls = p.allowInsecureTls,
        trustUserCa = p.acceptsUserCa,
        pin = p.certificateSha256,
        subBaseUrl = p.subBaseUrl,
        savedUrl = p.baseUrl,
        name = p.customName,
    )
}

@HiltViewModel
class ConnectViewModel @Inject constructor(
    private val store: ConnectionStore,
    private val repo: PanelRepository,
) : ViewModel() {

    val locked = repo.locked
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    init {
        // Surface a mid-session auth loss (token revoked) that bounced the user
        // back here, so the Connect screen explains why.
        viewModelScope.launch {
            repo.authError.collect { msg -> if (msg != null) _state.update { it.copy(error = msg) } }
        }
    }

    private fun initialState(): ConnectUiState =
        store.getProfile()?.let(::formOf) ?: ConnectUiState()

    /** Blank the form — used when adding another panel (vs. the initial state,
     *  which pre-fills the active profile for a quick reconnect). */
    fun clearForm() = _state.update { ConnectUiState() }

    /** Fill the form from a saved profile; submit then saves into that profile. */
    fun startEdit(profile: ConnectionProfile) =
        _state.update { formOf(profile)?.copy(editingId = profile.id) ?: ConnectUiState() }

    fun setUrl(value: String) = _state.update {
        val same = ConnectionProfile.normalizeUrl(value) == ConnectionProfile.normalizeUrl(it.url)
        it.copy(url = value, error = null, request = null, pin = it.pin.takeIf { same },
            trustUserCa = same && it.trustUserCa)
    }
    fun setToken(value: String) = _state.update {
        it.copy(token = value, replacingToken = true, request = null, error = null)
    }
    fun replaceToken(replace: Boolean) = _state.update {
        it.copy(token = "", replacingToken = replace, request = null, error = null)
    }

    internal fun importQr(qr: PanelQr) = _state.update { s ->
        when {
            s.submitting || s.request != null || locked.value -> s
            s.editingId != null && s.savedUrl != qr.url -> s.copy(error = "This code belongs to another panel.")
            s.editingId == null && repo.profiles.value.any { it.baseUrl == qr.url } ->
                s.copy(error = "Another saved panel already uses this URL")
            s.editingId != null -> s.copy(url = qr.url, token = qr.token, replacingToken = true, error = null)
            else -> ConnectUiState(url = qr.url, token = qr.token, name = s.name.takeIf { s.savedUrl == null }.orEmpty())
        }
    }
    fun setAllowInsecureTls(value: Boolean) = _state.update {
        it.copy(allowInsecureTls = value, trustUserCa = false, error = null, request = null)
    }
    fun setTrustUserCa(value: Boolean) = _state.update { it.copy(trustUserCa = value, error = null) }
    fun setSubBaseUrl(value: String) = _state.update { it.copy(subBaseUrl = value, error = null) }
    fun setName(value: String) = _state.update { it.copy(name = value, error = null) }
    fun dismissRequest() = _state.update { it.copy(request = null) }

    fun openDemo(onSuccess: () -> Unit) {
        if (!BuildConfig.GOOGLE_PLAY || _state.value.submitting) return
        val demo = ConnectUiState(url = DemoPanel.URL, token = "demo", name = "Demo")
        connect(demo, onSuccess, null, _state.value)
    }

    fun submit(onSuccess: () -> Unit, approval: TrustRequest? = null) {
        val form = _state.value
        connect(form, onSuccess, approval, form)
    }

    private fun connect(
        s: ConnectUiState,
        onSuccess: () -> Unit,
        approval: TrustRequest?,
        visibleForm: ConnectUiState,
    ) {
        if (s.request !== approval || !s.copy(request = null).canSubmit) return
        val url = ConnectionProfile.normalizeUrl(s.url)
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
            parsed.query != null || parsed.fragment != null) {
            _state.update { it.copy(error = "Enter a valid panel URL without credentials, query or fragment.") }
            return
        }
        if (BuildConfig.GOOGLE_PLAY && !parsed.isHttps) {
            _state.update { it.copy(error = "HTTPS is required") }
            return
        }
        val old = repo.profiles.value.firstOrNull { if (s.editingId == null) it.baseUrl == url else it.id == s.editingId }
        if (s.editingId != null && old == null) return
        val token = s.resolveToken(old) ?: return
        val base = old ?: ConnectionProfile(url, auth = ConnectionAuth.Token(token),
            id = java.util.UUID.randomUUID().toString(), trustUserCa = false)
        val profile = base.edited(url, parsed.isHttps && s.allowInsecureTls, token, s.subBaseUrl.trim(), s.name,
            trustUserCa = parsed.isHttps && s.trustUserCa)
        val candidate = if (approval == null) profile else runCatching { profile.approved(approval) }
            .getOrElse { dismissRequest(); return }
        val busy = visibleForm.copy(submitting = true, error = null, request = null)
        _state.value = busy
        viewModelScope.launch {
            val prompt = java.util.concurrent.atomic.AtomicReference<TrustRequest>()
            val result = repo.saveConnection(candidate, s.editingId != null) { prompt.set(it) }
            val challenge = prompt.get()
            if (result.isSuccess) {
                _state.value = ConnectUiState()
                onSuccess()
            } else if (_state.value == busy) {
                _state.value = busy.copy(submitting = false, request = challenge,
                    error = if (challenge != null) null else result.exceptionOrNull()?.message ?: "Connection failed")
            } else {
                _state.update { it.copy(submitting = false) }
            }
        }
    }
}
