package net.yukh.xui.data.repo

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.yukh.xui.data.api.ApiResponse
import net.yukh.xui.data.api.XuiApi
import net.yukh.xui.security.LockState
import net.yukh.xui.data.api.XuiApiFactory
import net.yukh.xui.data.auth.TrustRequest
import net.yukh.xui.data.auth.approved
import net.yukh.xui.data.auth.nodeConnection
import net.yukh.xui.data.api.dto.ApiAck
import net.yukh.xui.data.api.dto.ApiToken
import net.yukh.xui.data.api.dto.Client
import net.yukh.xui.data.api.dto.ClientHwid
import net.yukh.xui.data.api.dto.ClientHwidBlock
import net.yukh.xui.data.api.dto.ClientUsageHistory
import net.yukh.xui.data.api.dto.WireGuardDeviceLimit
import net.yukh.xui.data.api.dto.WireGuardDeviceName
import net.yukh.xui.data.api.dto.WireGuardDevicePatch
import net.yukh.xui.data.api.dto.WireGuardDevices
import net.yukh.xui.data.api.dto.ClientCreatePayload
import net.yukh.xui.data.api.dto.ClientModel
import net.yukh.xui.data.api.dto.EnableRequest
import net.yukh.xui.data.api.dto.MetricPoint
import net.yukh.xui.data.api.dto.InboundIdsRequest
import net.yukh.xui.data.api.dto.InboundModel
import net.yukh.xui.data.api.dto.InboundSlim
import net.yukh.xui.data.api.dto.Node
import net.yukh.xui.data.api.dto.BulkAdjustRequest
import net.yukh.xui.data.api.dto.BulkAdjustResult
import net.yukh.xui.data.api.dto.BulkDelRequest
import net.yukh.xui.data.api.dto.BulkDeleteResult
import net.yukh.xui.data.api.dto.BulkEmailsRequest
import net.yukh.xui.data.api.dto.ClientGroup
import net.yukh.xui.data.api.dto.ClientImportRequest
import net.yukh.xui.data.api.dto.ClientIpInfo
import net.yukh.xui.data.api.dto.GroupAddClientsRequest
import net.yukh.xui.data.api.dto.GroupNameRequest
import net.yukh.xui.data.api.dto.GroupRenameRequest
import net.yukh.xui.data.api.dto.MtlsTrustCaRequest
import net.yukh.xui.data.api.dto.NodeIdsRequest
import net.yukh.xui.data.api.dto.VlessEncAuth
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import net.yukh.xui.data.api.dto.NodeModel
import net.yukh.xui.data.api.dto.OutboundSubscription
import net.yukh.xui.data.api.dto.PanelSettings
import net.yukh.xui.data.api.dto.PanelUpdateInfo
import net.yukh.xui.data.api.dto.RouteTestResult
import net.yukh.xui.data.api.dto.ServerStatus
import net.yukh.xui.data.api.dto.SubInfo
import net.yukh.xui.data.api.dto.TestOutboundResult
import net.yukh.xui.data.api.dto.XraySettingEnvelope
import net.yukh.xui.data.prefs.ConnectionAuth
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.data.prefs.ConnectionStore
import net.yukh.xui.data.prefs.urlTakenByOther
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val exportPrettyJson = Json { prettyPrint = true; isLenient = true }

/**
 * Single point of truth for talking to the panel.
 */
@Singleton
class PanelRepository @Inject constructor(
    private val store: ConnectionStore,
    private val json: Json,
    private val lockState: LockState,
) {
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** Set when a mid-session auth failure forces a drop to Connect (so that
     *  screen can explain why); cleared when a fresh connect is attempted. */
    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    /** All saved panel profiles and the active one's id. The UI lists and switches
     *  between panels with these; screens reload when [activeProfileId] changes. */
    private val _profiles = MutableStateFlow<List<ConnectionProfile>>(emptyList())
    val profiles: StateFlow<List<ConnectionProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    private val _review = MutableStateFlow<TrustRequest?>(null)
    private val declinedNodes = mutableSetOf<String>()
    private val pendingNodes = linkedMapOf<String, TrustRequest>()
    val review = _review.asStateFlow()
    val locked = lockState.locked
    private val _connectionEpoch = MutableStateFlow(0L)
    val connectionEpoch = _connectionEpoch.asStateFlow()
    private var api: XuiApi? = null
    private var currentBaseUrl: String? = null

    /** Optional user-set subscription base URL from the active profile. */
    private var currentSubBase: String? = null

    /** Cached panel settings (sub config). Null until first successful fetch. */
    private var cachedSettings: PanelSettings? = null

    /** Panel version from the last successful status call ("" = not known yet).
     *  Features that need a newer panel check it through [panelVersion]. */
    @Volatile private var lastPanelVersion: String = ""

    init {
        val all = store.getProfiles()
        _profiles.value = all
        val active = all.firstOrNull { it.id == store.getActiveId() } ?: all.firstOrNull()
        if (active != null && active.auth is ConnectionAuth.Token) bindProfile(active)
    }

    // ---- Connection lifecycle ---------------------------------------------

    /** Only commit new credentials or transport settings after a successful status call. */
    suspend fun saveConnection(
        profile: ConnectionProfile,
        editing: Boolean,
        request: (TrustRequest) -> Unit,
    ): Result<Unit> {
        val old = _profiles.value.firstOrNull { it.id == profile.id }
        if (editing && old == null) return Result.failure(PanelError.NotConnected)
        if (_profiles.value.urlTakenByOther(profile.id, profile.baseUrl)) {
            return Result.failure(PanelError.Rejected("Another saved panel already uses this URL"))
        }
        var version = lastPanelVersion
        if (!editing || old == null || profile.connectionDiffersFrom(old)) {
            val status = safeData { XuiApiFactory.tokenAuthed(profile, json, request).getServerStatus() }
            status.exceptionOrNull()?.let { return Result.failure(it) }
            version = status.getOrThrow().panelVersion
        }
        if (_profiles.value.firstOrNull { it.id == profile.id } != old) return Result.failure(PanelError.NotConnected)
        persist(profile)
        if (!editing || (_activeProfileId.value == profile.id && profile != old)) {
            bindProfile(profile)
            lastPanelVersion = version
        }
        return Result.success(Unit)
    }

    private fun persist(profile: ConnectionProfile) {
        val all = _profiles.value
        val updated = if (all.any { it.id == profile.id }) all.map { if (it.id == profile.id) profile else it }
            else all + profile
        store.saveProfiles(updated)
        _profiles.value = updated
    }

    /** A saved panel may need a first approval after migration or certificate renewal.
     * Rebind only the active session. Never replay an interrupted edit or deletion. */
    fun resolveTrust(challenge: TrustRequest, accept: Boolean) {
        if (_review.value !== challenge || lockState.locked.value) return
        val nextNode = pendingNodes.keys.firstOrNull()
        _review.value = nextNode?.let { pendingNodes.remove(it) }
        if (!accept) {
            challenge.nodeKey?.let { declinedNodes.add(it) }
            return
        }
        val profile = _profiles.value.firstOrNull { it.id == _activeProfileId.value } ?: return
        val approved = profile.approved(challenge)
        persist(approved)
        if (challenge.nodeKey == null) bindProfile(approved)
    }

    /** Switch the active connection to a saved profile, rebuilding the API client.
     *  Returns the panel status so the caller can report an unreachable panel. */
    suspend fun switchProfile(id: String): Result<ServerStatus> {
        val p = _profiles.value.firstOrNull { it.id == id }
            ?: return Result.failure(PanelError.NotConnected)
        if (p.auth !is ConnectionAuth.Token) return Result.failure(PanelError.NotConnected)
        bindProfile(p)
        val current = api ?: return Result.failure(PanelError.NotConnected)
        return safeData { current.getServerStatus() }.onSuccess { lastPanelVersion = it.panelVersion }
    }

    /** Remove a saved profile. If it was the active one, fall back to another
     *  profile, or drop to the Connect screen when none remain. */
    fun deleteProfile(id: String) {
        val remaining = _profiles.value.filterNot { it.id == id }
        _profiles.value = remaining
        store.saveProfiles(remaining)
        // Signing out of the last panel returns the app to its fresh-install state,
        // so drop the app-lock passcode too (keep it while any panel remains).
        if (remaining.isEmpty()) lockState.removePasscode()
        if (_activeProfileId.value == id) {
            val next = remaining.firstOrNull { it.auth is ConnectionAuth.Token }
            if (next != null) bindProfile(next) else clearActiveBinding()
        }
    }

    private fun clearActiveBinding() {
        _connectionEpoch.value++
        _review.value = null
        api = null
        currentBaseUrl = null
        currentSubBase = null
        cachedSettings = null
        lastPanelVersion = ""
        _activeProfileId.value = null
        _connected.value = false
    }

    // ---- Server -----------------------------------------------------------

    suspend fun getServerStatus(): Result<ServerStatus> =
        authedData { it.getServerStatus() }.onSuccess { lastPanelVersion = it.panelVersion }

    /** The active panel's version, from the last status call or a fresh one; "" when
     *  the panel can't be reached, so callers treat newer features as unavailable. */
    suspend fun panelVersion(): String =
        lastPanelVersion.ifBlank { getServerStatus().getOrNull()?.panelVersion.orEmpty() }

    /** Whether the active panel is v3.8.0 or newer (Happ links, bulk HWID/ad tag, …). */
    suspend fun isPanel380(): Boolean = supportsPanel380(panelVersion())

    /**
     * A v3.8.0+ panel restarts itself about three seconds after a database import.
     * Wait past that, then poll status every two seconds for up to [timeoutMs];
     * true once the panel answers again.
     */
    suspend fun awaitPanelAfterRestart(timeoutMs: Long = 60_000): Boolean {
        delay(5_000)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (getServerStatus().isSuccess) return true
            delay(2_000)
        }
        return false
    }

    /** System-metrics history for the dashboard charts (one metric, one bucket). */
    suspend fun metricHistory(metric: String, bucket: Int): Result<List<MetricPoint>> =
        authedData { it.metricHistory(metric, bucket) }

    suspend fun restartXray(): Result<Unit> =
        authedAck { it.restartXray() }

    suspend fun stopXray(): Result<Unit> =
        authedAck { it.stopXray() }

    suspend fun getPanelUpdateInfo(): Result<PanelUpdateInfo> =
        authedData { it.getPanelUpdateInfo() }

    /** Generate VLESS-encryption key options (X25519 / ML-KEM-768 × native/xorpub/random). */
    suspend fun getNewVlessEnc(): Result<List<VlessEncAuth>> =
        authedData { it.getNewVlessEnc() }.map { it.auths }

    suspend fun updatePanel(): Result<Unit> =
        authedAck { it.updatePanel() }

    /** Re-download one built-in geo database and restart Xray. [fileName] must be
     *  an allowlisted .dat name (e.g. "geoip.dat"); the panel rejects others. */
    suspend fun updateGeofile(fileName: String): Result<Unit> =
        authedAck { it.updateGeofile(fileName) }

    /** Re-download all built-in geo databases at once and restart Xray. */
    suspend fun updateAllGeofiles(): Result<Unit> =
        authedAck { it.updateAllGeofiles() }

    // ---- Backup / restore -------------------------------------------------

    /** Download the panel's database backup. The panel chooses the engine-
     *  specific filename (x-ui.db / x-ui.dump), returned in Content-Disposition;
     *  the whole config (settings, inbounds, clients, Xray config) lives in it. */
    suspend fun downloadDb(): Result<DbBackup> {
        val current = api ?: return Result.failure(PanelError.NotConnected)
        return catching {
            val resp = current.getDb()
            val body = resp.body()
            if (!resp.isSuccessful || body == null) {
                Result.failure(PanelError.Http(resp.code()))
            } else {
                val name = contentDispositionFilename(resp.headers()["Content-Disposition"]) ?: "x-ui.db"
                Result.success(DbBackup(name, body.bytes()))
            }
        }
    }

    /** Restore the panel from a backup file. The panel imports it under its own
     *  engine and restarts Xray (a brief connection drop); v3.8.0+ then restarts the
     *  whole panel a few seconds later so restored subscription paths take effect. */
    suspend fun importDb(filename: String, bytes: ByteArray): Result<Unit> {
        val part = MultipartBody.Part.createFormData(
            "db", filename, bytes.toRequestBody("application/octet-stream".toMediaTypeOrNull()),
        )
        return authedAck { it.importDb(part) }
    }

    // ---- Inbounds ---------------------------------------------------------

    suspend fun listInbounds(): Result<List<InboundSlim>> =
        authedData { it.listInbounds() }

    /**
     * Proxied (VPN) traffic for the current month, grouped by server. The central
     * /inbounds/list already mixes main-panel and node inbounds (each tagged with
     * `nodeId`), so one call yields every group with no per-node queries:
     *   - key 0  = the main panel's own inbounds (nodeId null/0),
     *   - key N  = the sub-node with that id.
     * Every inbound is expected to be trafficReset="monthly", so up+down == this
     * month; [ServerTraffic.allMonthly] flags a group where that doesn't hold (the
     * sum then includes all-time counters for the offending inbounds).
     */
    suspend fun monthlyTrafficByServer(): Result<Map<Int, ServerTraffic>> =
        listInbounds().map { inbounds ->
            inbounds.groupBy { it.nodeId ?: 0 }.mapValues { (nodeId, group) ->
                ServerTraffic(
                    nodeId = nodeId,
                    bytes = group.sumOf { it.up + it.down },
                    sinceMillis = group.mapNotNull { it.lastTrafficResetTime.takeIf { t -> t > 0 } }
                        .maxOrNull() ?: 0L,
                    allMonthly = group.all { it.trafficReset.equals("monthly", ignoreCase = true) },
                )
            }
        }

    suspend fun getInbound(id: Int): Result<InboundModel> =
        authedData { it.getInbound(id) }

    suspend fun addInbound(inbound: InboundModel): Result<Unit> =
        authedAck { it.addInbound(inbound) }

    suspend fun updateInbound(id: Int, inbound: InboundModel): Result<Unit> =
        authedAck { it.updateInbound(id, inbound) }

    suspend fun deleteInbound(id: Int): Result<Unit> =
        authedAck { it.deleteInbound(id) }

    suspend fun setInboundEnable(id: Int, enable: Boolean): Result<Unit> =
        authedAck { it.setInboundEnable(id, EnableRequest(enable)) }

    // ---- Clients ----------------------------------------------------------

    suspend fun clientDetail(email: String) = authedData { it.clientDetail(email) }

    suspend fun listClients(): Result<List<Client>> =
        authedData { it.listClients() }

    suspend fun getClientLinks(email: String): Result<List<String>> =
        authedData { it.getClientLinks(email) }

    /**
     * Build a client's subscription URL. The base is either the user-set
     * override or read from panel settings; on v3.3.0 those settings are
     * token-readable (the setting call moved under /panel/api), so this works
     * with a token too — only older panels need a login session. The result is
     * cached so repeated share-sheet opens don't re-fetch settings.
     */
    suspend fun getSubscriptionUrl(client: Client): String? {
        if (client.subId.isBlank()) return null
        // Prefer the user-set subscription base (handy for reverse proxies).
        currentSubBase?.takeIf { it.isNotBlank() }?.let { base ->
            val b = if (base.endsWith("/")) base else "$base/"
            return b + client.subId
        }
        // Otherwise read the base from panel settings (token-readable on v3.3.0).
        val host = currentBaseUrl?.let { PanelSettings.hostOf(it) } ?: return null
        val settings = cachedSettings ?: authedData { it.getAllSettings() }
            .getOrNull()
            ?.also { cachedSettings = it }
        return settings?.subscriptionUrl(host, client.subId)
    }

    /** The client's JSON subscription URL when the panel serves one, else null. Behind a
     *  user-set sub base only an explicit JSON URI is trusted: its path can't be guessed. */
    suspend fun getJsonSubscriptionUrl(client: Client): String? {
        if (client.subId.isBlank()) return null
        val host = currentBaseUrl?.let { PanelSettings.hostOf(it) } ?: return null
        val settings = cachedSettings ?: authedData { it.getAllSettings() }
            .getOrNull()
            ?.also { cachedSettings = it }
            ?: return null
        if (!currentSubBase.isNullOrBlank() && settings.subJsonURI.isBlank()) return null
        return settings.jsonSubscriptionUrl(host, client.subId)
    }

    /**
     * Best-effort customer's-eye subscription status from the sub server's
     * `?format=info` (panel v3.6.0+): the live snapshot a subscriber's own app
     * sees when it refreshes the link. Returns null on any failure — the sub
     * server may sit on a port the phone can't reach, or the panel may predate
     * the endpoint — so the share sheet just omits the readout instead of erroring.
     */
    suspend fun getSubscriptionInfo(client: Client): SubInfo? {
        val subUrl = getSubscriptionUrl(client) ?: return null
        val current = api ?: return null
        val separator = if (subUrl.contains('?')) '&' else '?'
        return try {
            current.subInfo("$subUrl${separator}format=info")
        } catch (_: Exception) {
            null
        }
    }

    suspend fun deleteClient(email: String): Result<Unit> =
        authedAck { it.deleteClient(email) }

    suspend fun addClient(client: ClientModel, inboundIds: List<Int>): Result<Unit> =
        authedAck { it.addClient(ClientCreatePayload(client, inboundIds)) }

    suspend fun updateClient(email: String, client: ClientModel): Result<Unit> =
        authedAck { it.updateClient(email, client) }

    suspend fun attachClient(email: String, inboundIds: List<Int>): Result<Unit> =
        authedAck { it.attachClient(email, InboundIdsRequest(inboundIds)) }

    suspend fun detachClient(email: String, inboundIds: List<Int>): Result<Unit> =
        authedAck { it.detachClient(email, InboundIdsRequest(inboundIds)) }

    // ---- Bulk client actions (panel v3.4.1) -------------------------------

    suspend fun bulkSetClientsEnabled(emails: List<String>, enable: Boolean): Result<Unit> =
        authedAck {
            val body = BulkEmailsRequest(emails)
            if (enable) it.bulkEnableClients(body) else it.bulkDisableClients(body)
        }

    /** Zero the client's used traffic; the panel also re-enables a client its quota switched off. */
    suspend fun resetClientTraffic(email: String): Result<Unit> =
        authedAck { it.resetClientTraffic(email) }

    suspend fun bulkResetClientsTraffic(emails: List<String>): Result<Unit> =
        authedAck { it.bulkResetClientsTraffic(BulkEmailsRequest(emails)) }

    /** Bulk adjust (panel v3.4.1; [limitHwid] and [adTag] need v3.8.0). Returns the
     *  panel's report; a panel that acks without one counts every client as adjusted. */
    suspend fun bulkAdjustClients(
        emails: List<String>,
        addDays: Int,
        addBytes: Long,
        flow: String,
        limitHwid: Int? = null,
        adTag: String = "",
    ): Result<BulkAdjustResult> = authedDataOrNull {
        it.bulkAdjustClients(BulkAdjustRequest(emails, addDays, addBytes, flow, limitHwid, adTag))
    }.map { it ?: BulkAdjustResult(adjusted = emails.size) }

    /** An encrypted Happ link for the client with record id [clientId] (panel v3.8.0).
     *  A refusal carries the panel's message — for an overlong subscription URL that
     *  is exactly [net.yukh.xui.data.api.dto.HAPP_SOURCE_TOO_LONG]. */
    suspend fun happLink(clientId: Int): Result<String> =
        authedData { it.happLink(clientId) }.mapCatching { r ->
            r.encryptedLink.ifBlank { throw PanelError.BadResponse("empty Happ link") }
        }

    /** Whether the panel allows encrypted Happ links, read fresh so a switch the
     *  operator has just flipped counts. Refreshes the settings cache as well. */
    suspend fun happLinkEnabled(): Result<Boolean> =
        authedData { it.getAllSettings() }.onSuccess { cachedSettings = it }.map { it.happLinkEnable }

    suspend fun bulkDeleteClients(emails: List<String>): Result<Unit> =
        authedAck { it.bulkDeleteClients(BulkDelRequest(emails)) }

    /** The same delete as [bulkDeleteClients], keeping the panel's report of what it skipped. */
    suspend fun deleteClientsWithReport(emails: List<String>): Result<BulkDeleteResult> =
        authedData { it.bulkDeleteClientsWithReport(BulkDelRequest(emails)) }

    // ---- Client groups (panel v3.3.0; per-group ↑/↓ 3.3.1, traffic reset 3.4.2) ----

    suspend fun listClientGroups(): Result<List<ClientGroup>> =
        authedData { it.listClientGroups() }

    suspend fun createClientGroup(name: String): Result<Unit> =
        authedAck { it.createClientGroup(GroupNameRequest(name)) }

    suspend fun renameClientGroup(oldName: String, newName: String): Result<Unit> =
        authedAck { it.renameClientGroup(GroupRenameRequest(oldName, newName)) }

    /** Removes the group; its clients stay, just without a group. */
    suspend fun deleteClientGroup(name: String): Result<Unit> =
        authedAck { it.deleteClientGroup(GroupNameRequest(name)) }

    /** Zeroes the group's own counter; each client's traffic and quota stay as they are. */
    suspend fun resetClientGroupTraffic(name: String): Result<Unit> =
        authedAck { it.resetClientGroupTraffic(GroupNameRequest(name)) }

    suspend fun addClientsToGroup(emails: List<String>, group: String): Result<Unit> =
        authedAck { it.addClientsToGroup(GroupAddClientsRequest(emails, group)) }

    suspend fun removeClientsFromGroup(emails: List<String>): Result<Unit> =
        authedAck { it.removeClientsFromGroup(BulkEmailsRequest(emails)) }

    /** Export all clients as a pretty `[{client, inboundIds}]` JSON string. */
    suspend fun exportClients(): Result<String> =
        authedData { it.exportClients() }.map { exportPrettyJson.encodeToString(JsonElement.serializer(), it) }

    /** Import clients from the export JSON; existing emails are skipped by the panel. */
    suspend fun importClients(json: String): Result<Unit> =
        authedAck { it.importClients(ClientImportRequest(json)) }

    /** Delete every client not attached to any inbound (cascades traffic/IP log/links). */
    suspend fun deleteOrphanClients(): Result<Unit> =
        authedAck { it.deleteOrphanClients() }

    /** A client's IP log (IP, connection time, node). */
    suspend fun clientIps(email: String): Result<List<ClientIpInfo>> =
        authedData { it.getClientIps(email) }

    suspend fun clearClientIps(email: String): Result<Unit> =
        authedAck { it.clearClientIps(email) }

    suspend fun clientUsageHistory(email: String): Result<ClientUsageHistory> =
        authedData { it.clientUsageHistory(email) }

    suspend fun setHwidBlocked(email: String, id: Int, blocked: Boolean): Result<Unit> =
        authedAck { it.setHwidBlocked(email, id, ClientHwidBlock(blocked)) }

    suspend fun restartNodeXray(id: Int): Result<Unit> = authedAck { it.restartNodeXray(id) }

    suspend fun restartNodePanel(id: Int): Result<Unit> = authedAck { it.restartNodePanel(id) }

    suspend fun wireGuardDevices(email: String): Result<WireGuardDevices> =
        authedData { it.wireGuardDevices(email) }

    suspend fun addWireGuardDevice(email: String, name: String): Result<WireGuardDevices> =
        authedData { it.addWireGuardDevice(email, WireGuardDeviceName(name)) }

    suspend fun setWireGuardDeviceLimit(email: String, limit: Int): Result<WireGuardDevices> =
        authedData { it.setWireGuardDeviceLimit(email, WireGuardDeviceLimit(limit)) }

    suspend fun updateWireGuardDevice(email: String, id: String, patch: WireGuardDevicePatch): Result<WireGuardDevices> =
        authedData { it.updateWireGuardDevice(email, id, patch) }

    suspend fun deleteWireGuardDevice(email: String, id: String): Result<WireGuardDevices> =
        authedData { it.deleteWireGuardDevice(email, id) }

    // ---- Subscription devices (HWID, panel v3.7.0) -------------------------

    suspend fun listClientHwids(email: String): Result<List<ClientHwid>> =
        authedData { it.listClientHwids(email) }

    suspend fun clearClientHwids(email: String): Result<Unit> =
        authedAck { it.clearClientHwids(email) }

    suspend fun deleteClientHwid(email: String, id: Int): Result<Unit> =
        authedAck { it.deleteClientHwid(email, id) }

    suspend fun listOnlines(): Result<List<String>> =
        authedData { it.listOnlines() }

    /** Panel v3.4.0+: {panelGuid → [emails]}, each email in exactly one server. */
    suspend fun onlinesByGuid(): Result<Map<String, List<String>>> =
        authedData { it.onlinesByGuid() }

    // ---- Nodes ------------------------------------------------------------

    suspend fun nodeMetricHistory(id: Int, metric: String, bucket: Int): Result<List<MetricPoint>> =
        authedData { it.nodeMetricHistory(id, metric, bucket) }

    suspend fun panelLogs(count: Int, level: String, syslog: Boolean) = authedDataOrNull { it.panelLogs(count, level, syslog) }
    suspend fun accessLogs(count: Int, filter: String, events: Set<Int>) =
        authedDataOrNull { it.accessLogs(count, filter, 0 in events, 1 in events, 2 in events) }
    suspend fun awgLogs(count: Int, filter: String) = authedData { it.awgLogs(count, filter) }

    suspend fun compactInbounds() = if (panelVersionAtLeast(panelVersion(), 3,13,0))
        authedData { it.inboundSummary() }.recoverCatching { error ->
            if (error.isUnsupportedByPanel()) listInbounds().getOrThrow() else throw error
        } else listInbounds()
    suspend fun enrollMove(id: Int) = authedAck { it.enrollMove(id) }
    suspend fun checkTag(id: Int, tag: String) = authedData { it.checkTag(id, tag) }
    suspend fun mixedLinks(id: Int) = authedData { it.mixedLinks(id) }
    suspend fun peerExport(id: Int) = checkNotNull(api).peerExport(id)
    fun panelHost() = currentBaseUrl?.let { PanelSettings.hostOf(it) }.orEmpty()
    suspend fun certHash(server: String, sni: String) = authedData { it.certHash(server, sni) }

    fun mcpEndpoint() = currentBaseUrl?.trimEnd('/')?.plus("/panel/api/mcp").orEmpty()
    suspend fun hosts() = authedDataOrNull { it.hosts() }
    suspend fun writeHost(group: String, body: JsonObject) = authedDataOrNull {
        if (group.isBlank()) it.addHost(body) else it.updateHost(group,body)
    }
    suspend fun deleteHost(group: String) = authedAck { it.deleteHost(group) }
    suspend fun subBalancers() = authedDataOrNull { it.subBalancers() }
    suspend fun saveProbe(id: Int, ids: List<Int>, values: Map<String,String>) = authedDataOrNull { it.saveProbe(id,ids,values) }
    suspend fun masterRules() = authedDataOrNull { it.masterRules() }
    suspend fun removeMaster(id: String) = authedAck { it.removeMaster(id) }
    suspend fun pia(action: String, body: JsonObject) = authedDataOrNull { it.pia(action, body) }

    suspend fun clientPage(page: Int, search: String, filter: String, groups: String, sort: String) =
        authedData { it.clientPage(page,100,search,filter,groups,sort.substringBefore(':'),sort.substringAfter(':')) }
    suspend fun groupPage(group: String, mode: String, page: Int) = authedData { it.groupPage(group,mode,page) }
    suspend fun groupExport(group: String) = checkNotNull(api).groupExport(group)
    suspend fun subLookup(emails: List<String>) = authedData { it.subLookup(BulkEmailsRequest(emails)) }
    suspend fun unattached(after: Int) = authedData { it.unattached(after) }
    suspend fun candidates(id: Int, page: Int, token: String?) = authedData { it.candidates(id,page,token) }
    suspend fun freeze(id: Int) = authedData { it.freeze(JsonObject(mapOf("inboundId" to kotlinx.serialization.json.JsonPrimitive(id)))) }
    suspend fun detachMany(body: JsonObject) = authedData { it.detachMany(body) }
    suspend fun progress(job: String) = authedData { it.progress(job) }

    suspend fun nodeOverview() = authedData { it.nodeOverview() }
    suspend fun sharedRouting() = authedData { it.sharedRouting() }
    suspend fun saveSharedRouting(body: JsonObject) = authedData { it.saveSharedRouting(body) }

    suspend fun moveStatus(id: Int) = authedDataOrNull { it.moveStatus(id) }
    suspend fun previewMove(id: Int, body: JsonObject) = authedData { it.previewMove(id, body) }
    suspend fun reserveMove(id: Int, body: JsonObject) = authedData { it.reserveMove(id, body) }
    suspend fun changeMove(operation: String, action: String) = authedAck { it.changeMove(operation, action) }

    suspend fun openVpnPreflight(settings: JsonObject) = authedData { it.openVpnPreflight(settings) }
    suspend fun openVpnStatus() = authedData { it.openVpnStatus() }
    suspend fun reconnectOpenVpn(tag: String) = authedAck { it.reconnectOpenVpn(tag) }
    suspend fun parseOutboundLink(link: String) = authedData { it.parseOutboundLink(link.trim(), true) }

    suspend fun listNodes(): Result<List<Node>> =
        authedData { it.listNodes() }

    suspend fun addNode(node: NodeModel): Result<Unit> =
        authedAck { it.addNode(node) }

    suspend fun updateNode(id: Int, node: NodeModel): Result<Unit> =
        authedAck { it.updateNode(id, node) }

    suspend fun deleteNode(id: Int): Result<Unit> =
        authedAck { it.deleteNode(id) }

    suspend fun setNodeEnable(id: Int, enable: Boolean): Result<Unit> =
        authedAck { it.setNodeEnable(id, EnableRequest(enable)) }

    /** Trigger a 3x-ui self-update on the given node(s) via the central panel.
     *  [dev] = install the rolling dev-latest build instead of the stable release. */
    suspend fun updateNodes(ids: List<Int>, dev: Boolean = false): Result<Unit> =
        authedAck { it.updateNodePanel(NodeIdsRequest(ids, dev)) }

    /** This panel's CA cert (PEM) to register on a node for mutual-TLS. */
    suspend fun nodeMtlsCa(): Result<String> =
        authedData { it.nodeMtlsCa() }.map { it.caCert }

    /** Set the CA whose client certs this panel trusts as a node ("" disables). */
    suspend fun setNodeMtlsTrustCA(caCert: String): Result<Unit> =
        authedAck { it.setNodeMtlsTrustCA(MtlsTrustCaRequest(caCert)) }

    /** Apply a rotated master mTLS credential in place (panel v3.7.0) — before
     *  this, a rotation only took effect after a panel restart. */
    suspend fun reloadNodeMtlsClient(): Result<Unit> = authedAck { it.reloadNodeMtlsClient() }

    /**
     * Online clients on a specific node, queried directly against that node's own
     * 3x-ui API (each node carries its own scheme/address/port/basePath/token).
     * The central panel has no per-node onlines endpoint, but a node reports its
     * own онлайн — and since xray keys online by email per server, this is the
     * only way to see which server a multi-server client is actually using.
     */
    suspend fun listNodeOnlines(node: Node): Result<List<String>> {
        val bp = node.basePath.ifBlank { "/" }
            .let { if (it.startsWith("/")) it else "/$it" }
            .let { if (it.endsWith("/")) it else "$it/" }
        val base = "${node.scheme}://${node.address}:${node.port}$bp"
        val parent = _profiles.value.firstOrNull { it.id == _activeProfileId.value }
            ?: return Result.failure(PanelError.NotConnected)
        val epoch = _connectionEpoch.value
        val key = "${node.id} $base"
        val target = parent.nodeConnection(node, base, key)
        return safeData {
            XuiApiFactory.tokenAuthed(target, json) { challenge ->
                // Never override an administrator-specified node pin.
                if (challenge.fingerprint == null || node.tlsVerifyMode.equals("skip", true)) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (epoch == _connectionEpoch.value && key !in declinedNodes && _review.value?.nodeKey != key &&
                            _profiles.value.firstOrNull { it.id == parent.id }?.nodeTrust?.get(key) == parent.nodeTrust[key]) {
                            val nodeReview = challenge.copy(nodeKey = key)
                            if (_review.value == null) _review.value = nodeReview
                            else pendingNodes[key] = nodeReview
                        }
                    }
                }
            }.listOnlines()
        }
    }

    // ---- Xray config (session-auth only) ----------------------------------

    /** Fetch the full Xray config (outbounds/routing/dns) + test URL. The
     *  endpoint double-wraps it: response obj is a JSON string that itself
     *  holds the config object. */
    suspend fun getXraySetting(): Result<XraySettingEnvelope> {
        val current = api ?: return Result.failure(PanelError.NotConnected)
        return catching {
            val resp = current.getXraySetting()
            val objStr = resp.obj
            if (!resp.success || objStr.isNullOrBlank()) {
                Result.failure(PanelError.Rejected(resp.msg.ifBlank { "Request rejected" }))
            } else {
                Result.success(json.decodeFromString(XraySettingEnvelope.serializer(), objStr))
            }
        }
    }

    suspend fun updateXraySetting(configJson: String, testUrl: String): Result<Unit> =
        authedAck { it.updateXraySetting(configJson, testUrl) }

    suspend fun testOutbound(outbound: JsonObject, mode: String): Result<TestOutboundResult> =
        authedData { it.testOutbound(json.encodeToString(JsonObject.serializer(), outbound), mode) }

    suspend fun testRoute(domain: String, ip: String, port: String, network: String, inboundTag: String): Result<RouteTestResult> =
        authedData { it.routeTest(domain, ip, port, network, inboundTag) }

    suspend fun getRawSettings(): Result<JsonObject> =
        authedData { it.getAllSettingsRaw() }

    /** Overwrites all panel settings — always pass a full object read from
     *  [getRawSettings] with only the intended fields changed. */
    suspend fun updateSettings(settings: JsonObject): Result<Unit> =
        authedAck { it.updateSettings(settings) }


    // ---- Outbound subscriptions -------------------------------------------

    suspend fun listOutboundSubs(): Result<List<OutboundSubscription>> =
        authedData { it.listOutboundSubs() }

    /** Returns the created subscription (with its new id) when the panel echoes it. */
    suspend fun createOutboundSub(sub: OutboundSubscription): Result<OutboundSubscription?> =
        authedDataOrNull {
            it.createOutboundSub(
                url = sub.url.trim(), remark = sub.remark.trim(), tagPrefix = sub.tagPrefix.trim(),
                enabled = sub.enabled, updateInterval = sub.updateInterval, prepend = sub.prepend,
                allowPrivate = sub.allowPrivate, allowInsecure = sub.allowInsecure,
            )
        }

    suspend fun updateOutboundSub(sub: OutboundSubscription): Result<Unit> =
        authedAck {
            it.updateOutboundSub(
                id = sub.id,
                url = sub.url.trim(), remark = sub.remark.trim(), tagPrefix = sub.tagPrefix.trim(),
                enabled = sub.enabled, updateInterval = sub.updateInterval, prepend = sub.prepend,
                allowPrivate = sub.allowPrivate, allowInsecure = sub.allowInsecure,
            )
        }

    suspend fun deleteOutboundSub(id: Int): Result<Unit> = authedAck { it.deleteOutboundSub(id) }

    /** Re-fetch now; the result is the outbound list the subscription yielded. */
    suspend fun refreshOutboundSub(id: Int): Result<List<JsonObject>> =
        authedData { it.refreshOutboundSub(id) }

    suspend fun moveOutboundSub(id: Int, up: Boolean): Result<Unit> =
        authedAck { it.moveOutboundSub(id, if (up) "up" else "down") }

    /** Fetch + parse a URL without saving, so the user can see what it yields. */
    suspend fun previewOutboundSub(
        url: String,
        allowPrivate: Boolean,
        allowInsecure: Boolean,
    ): Result<List<JsonObject>> =
        authedData { it.parseOutboundSub(url.trim(), allowPrivate, allowInsecure) }

    // ---- Panel admin (settings) -------------------------------------------

    /** Change the admin username + password; old credentials must match. */
    suspend fun changeCredentials(
        oldUsername: String, oldPassword: String, newUsername: String, newPassword: String,
    ): Result<Unit> = authedAck { it.updateUser(oldUsername, oldPassword, newUsername, newPassword) }

    /** Restart the panel service (the connection drops briefly). */
    suspend fun restartPanel(): Result<Unit> = authedAck { it.restartPanel() }

    suspend fun listApiTokens(): Result<List<ApiToken>> = authedData { it.listApiTokens() }

    /** Create a token; the result carries the plaintext value (shown once). */
    suspend fun createApiToken(name: String, scope: String, expiresAt: Long): Result<ApiToken> =
        authedData { it.createApiToken(name, scope, expiresAt) }

    suspend fun deleteApiToken(id: Int, expectedScope: String): Result<Unit> =
        authedAck { it.deleteApiToken(id, expectedScope) }

    suspend fun setApiTokenEnabled(id: Int, enabled: Boolean, expectedScope: String): Result<Unit> =
        authedAck { it.setApiTokenEnabled(id, enabled, expectedScope) }

    // ---- Internals --------------------------------------------------------

    /** Bind the active API client to a profile (rebuilds the Retrofit client and
     *  persists it as the active profile). */
    private fun bindProfile(p: ConnectionProfile) {
        declinedNodes.clear()
        pendingNodes.clear()
        val epoch = _connectionEpoch.value + 1
        val once = java.util.concurrent.atomic.AtomicBoolean()
        val next = XuiApiFactory.tokenAuthed(p, json) { prompt ->
            if (once.compareAndSet(false, true)) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (_connectionEpoch.value == epoch && _activeProfileId.value == p.id) _review.value = prompt
                }
            }
        }
        _review.value = null
        api = next
        currentBaseUrl = p.baseUrl
        currentSubBase = p.subBaseUrl
        cachedSettings = null
        lastPanelVersion = ""
        _activeProfileId.value = p.id
        _connectionEpoch.value = epoch
        store.setActiveId(p.id)
        _connected.value = true
        _authError.value = null
    }

    private suspend inline fun <T> authedData(
        crossinline block: suspend (XuiApi) -> ApiResponse<T>,
    ): Result<T> {
        val current = api ?: return Result.failure(PanelError.NotConnected)
        val r = safeData { block(current) }
        if (isUnauthorized(r)) onAuthLost()
        return r
    }

    private suspend inline fun authedAck(
        crossinline block: suspend (XuiApi) -> ApiAck,
    ): Result<Unit> {
        val current = api ?: return Result.failure(PanelError.NotConnected)
        val r = safeAck { block(current) }
        if (isUnauthorized(r)) onAuthLost()
        return r
    }

    /** Like [authedData], but a successful answer without `obj` is fine and yields
     *  null — some calls answered with a bare ack on older panels. */
    private suspend inline fun <T> authedDataOrNull(
        crossinline block: suspend (XuiApi) -> ApiResponse<T>,
    ): Result<T?> {
        val current = api ?: return Result.failure(PanelError.NotConnected)
        val r: Result<T?> = catching {
            val resp = block(current)
            if (resp.success) Result.success(resp.obj)
            else Result.failure(PanelError.Rejected(resp.msg.ifBlank { "Request rejected" }))
        }
        if (isUnauthorized(r)) onAuthLost()
        return r
    }

    /**
     * A mid-session 401 means the API token is no longer valid (deleted or
     * disabled in the panel). Drop to the Connect screen with a message instead
     * of leaving the app "connected" but failing every call. The profile stays
     * saved so the fields are pre-filled for a quick fix.
     */
    private fun onAuthLost() {
        if (!_connected.value) return
        _authError.value = "Your API token is no longer valid. Reconnect with a working one."
        _connected.value = false
    }

    private fun isUnauthorized(r: Result<*>): Boolean {
        val e = r.exceptionOrNull()
        return e is PanelError.Http && e.code == 401
    }

    /**
     * Run a data-fetching call: success requires both `success: true` AND a
     * non-null `obj` (the caller specifically wants the payload).
     */
    private suspend inline fun <T> safeData(
        crossinline block: suspend () -> ApiResponse<T>,
    ): Result<T> = catching {
        val resp = block()
        if (resp.success && resp.obj != null) {
            Result.success(resp.obj)
        } else {
            Result.failure(PanelError.Rejected(resp.msg.ifBlank { "Request rejected" }))
        }
    }

    /**
     * Run an ack-only call: success requires just `success: true`. The
     * panel uses null `obj` plus a status message for login/logout, xray
     * controls, toggles, and deletes.
     */
    private suspend inline fun safeAck(
        crossinline block: suspend () -> ApiAck,
    ): Result<Unit> = catching {
        val resp = block()
        if (resp.success) {
            Result.success(Unit)
        } else {
            Result.failure(PanelError.Rejected(resp.msg.ifBlank { "Request rejected" }))
        }
    }

    /**
     * Common exception → PanelError mapping. Keeps the typed error surface
     * narrow so the UI never has to know the Retrofit/OkHttp plumbing.
     */
    private inline fun <T> catching(block: () -> Result<T>): Result<T> = try {
        block()
    } catch (e: HttpException) {
        // Only display the panel's localized move error, never an arbitrary HTML response.
        val detail = if (e.response()?.raw()?.request?.url?.encodedPath?.contains("/inbounds/move/") == true) {
            runCatching {
                val body = e.response()?.errorBody()?.use { it.charStream().readText() }.orEmpty()
                (json.parseToJsonElement(body) as? JsonObject)?.get("msg")?.let {
                    (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.take(240)
                }
            }.getOrNull()
        } else null
        Result.failure(PanelError.Http(e.code(), detail))
    } catch (e: IOException) {
        Result.failure(PanelError.Network(e.message ?: e.javaClass.simpleName))
    } catch (e: SerializationException) {
        // Surface what the parser actually choked on — usually "Unexpected JSON
        // token at offset N" or "Expected start of an object…", which makes it
        // obvious whether the panel returned HTML (wrong base path / auth
        // wall) or just a schema-shape we don't handle yet.
        Result.failure(PanelError.BadResponse(e.message?.lines()?.firstOrNull()))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** A downloaded panel database backup: the raw bytes + the panel-chosen
 *  filename (x-ui.db for SQLite, x-ui.dump for PostgreSQL). */
class DbBackup(val filename: String, val bytes: ByteArray)

/** Pull the filename out of a Content-Disposition header value, handling the
 *  bare, quoted, and RFC 5987 (filename*=) forms. Null if absent. */
internal fun contentDispositionFilename(header: String?): String? {
    if (header.isNullOrBlank()) return null
    Regex("""filename\*=(?:UTF-8'')?["']?([^"';]+)""", RegexOption.IGNORE_CASE)
        .find(header)?.groupValues?.get(1)?.let { return it.trim() }
    Regex("""filename=["']?([^"';]+)""", RegexOption.IGNORE_CASE)
        .find(header)?.groupValues?.get(1)?.let { return it.trim() }
    return null
}

/**
 * One server's proxied traffic for the current month (Σ up+down over its
 * inbounds). [nodeId] 0 = the main panel; otherwise the sub-node id.
 */
data class ServerTraffic(
    val nodeId: Int,
    val bytes: Long,
    /** Start of the accounting period (latest inbound reset, Unix ms; 0 if unknown). */
    val sinceMillis: Long,
    /** False if any inbound in the group isn't trafficReset="monthly" — then
     *  [bytes] mixes this-month and all-time counters and should be flagged. */
    val allMonthly: Boolean,
)

/** True when the panel answered 404 — i.e. this build of the panel predates the
 *  feature. Screens use it to say "update your panel" instead of showing a raw
 *  error, since a missing endpoint is a version gap, not a failure. */
fun Throwable?.isUnsupportedByPanel(): Boolean =
    this is PanelError.Http && code == 404

fun Result<*>.isUnsupportedByPanel(): Boolean = exceptionOrNull().isUnsupportedByPanel()

sealed class PanelError(message: String) : RuntimeException(message) {
    data object NotConnected : PanelError("Not connected to a panel")
    data class Http(val code: Int, val detail: String? = null) : PanelError(listOfNotNull("HTTP $code", detail).joinToString(" · "))
    data class Network(val reason: String) : PanelError("Network error: $reason")
    data class BadResponse(val detail: String?) : PanelError(
        buildString {
            append("Unexpected response — check URL and base path")
            if (!detail.isNullOrBlank()) {
                append(" (")
                append(detail)
                append(")")
            }
        },
    )
    data class Rejected(val msg: String) : PanelError(msg)
}
