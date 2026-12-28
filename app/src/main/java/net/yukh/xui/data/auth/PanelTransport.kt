package net.yukh.xui.data.auth

import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.data.prefs.ConnectionAuth
import net.yukh.xui.data.api.dto.Node
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString

/** No token, URL path, or response body is passed to the confirmation UI. */
data class TrustRequest(
    val endpoint: String,
    val fingerprint: String? = null,
    val previous: String? = null,
    val subject: String = "",
    val issuer: String = "",
    val expires: Long = 0,
    val validFrom: Long = 0,
    internal val nodeKey: String? = null,
)

private fun okhttp3.HttpUrl.endpoint(): String =
    newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build().toString()

internal fun ConnectionProfile.approved(request: TrustRequest): ConnectionProfile {
    if (request.nodeKey != null) {
        val nodeUrl = request.nodeKey.substringAfter(' ').toHttpUrl()
        require(request.endpoint == nodeUrl.endpoint() && nodeUrl.isHttps == (request.fingerprint != null))
        return copy(nodeTrust = nodeTrust + (request.nodeKey to (request.fingerprint ?: "http")))
    }
    val url = baseUrl.toHttpUrl()
    require(request.endpoint == url.endpoint())
    return if (url.isHttps) {
        require(allowInsecureTls && request.previous == certificateSha256 && request.fingerprint != null)
        copy(certificateSha256 = request.fingerprint)
    } else {
        require(request.fingerprint == null)
        copy(httpConfirmed = true)
    }
}

internal fun ConnectionProfile.nodeConnection(node: Node, base: String, key: String): ConnectionProfile {
    val saved = nodeTrust[key]
    val pinned = node.tlsVerifyMode.equals("pin", true)
    val skip = node.tlsVerifyMode.equals("skip", true)
    val pin = when {
        pinned -> node.pinnedCertSha256.trim().replace(":", "").uppercase().chunked(2).joinToString(":")
        skip -> saved
        else -> null
    }
    return ConnectionProfile(base, allowInsecureTls = pinned || skip, auth = ConnectionAuth.Token(node.apiToken),
        certificateSha256 = pin, httpConfirmed = saved == "http", trustUserCa = acceptsUserCa)
}

internal fun X509Certificate.fingerprint(): String =
    MessageDigest.getInstance("SHA-256").digest(encoded).toByteString().hex().uppercase().chunked(2).joinToString(":")

// Opt-in, exact leaf trust for a single panel, including panels reached by IP.
// A new or changed certificate must abort the handshake before any HTTP data.
private class PinnedPanelTrust(
    private val endpoint: String,
    private val pin: String?,
    private val request: (TrustRequest) -> Unit,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        throw CertificateException("Client certificate authentication is not supported")
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("No server certificate")
        val actual = leaf.fingerprint()
        if (actual != pin) {
            request(TrustRequest(endpoint, actual, pin, leaf.subjectX500Principal.name,
                leaf.issuerX500Principal.name, leaf.notAfter.time, leaf.notBefore.time))
            throw CertificateException("Panel certificate requires confirmation")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

internal fun OkHttpClient.Builder.panelTransport(
    profile: ConnectionProfile,
    request: (TrustRequest) -> Unit,
    userStore: () -> KeyStore = { KeyStore.getInstance("AndroidCAStore").apply { load(null) } },
): OkHttpClient.Builder {
    val url = profile.baseUrl.toHttpUrl()
    val endpoint = url.endpoint()
    followSslRedirects(false)
    // Run the consent gate before the token interceptor, including on background calls.
    addInterceptor { chain ->
        val dest = chain.request().url
        if (dest.scheme != url.scheme || dest.host != url.host || dest.port != url.port) {
            throw IOException("Unexpected panel origin")
        }
        if (!url.isHttps && !profile.httpConfirmed) {
            request(TrustRequest(endpoint))
            throw IOException("HTTP requires confirmation")
        }
        chain.proceed(chain.request())
    }
    if (!url.isHttps) return this
    val manager = when {
        profile.allowInsecureTls -> {
            val pin = profile.certificateSha256
            // Self-signed panels may have no DNS SAN. Require both the configured host and the approved leaf.
            hostnameVerifier { host, session ->
                host == url.host && pin != null &&
                    (session.peerCertificates.firstOrNull() as? X509Certificate)?.fingerprint() == pin
            }
            PinnedPanelTrust(endpoint, pin, request)
        }
        profile.acceptsUserCa -> {
            // If a device has no accessible user store, retain the platform's strict system trust.
            val store = try {
                userStore()
            } catch (_: java.security.GeneralSecurityException) {
                return this
            } catch (_: IOException) {
                return this
            }
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(store)
            }.trustManagers.filterIsInstance<X509TrustManager>().single()
        }
        else -> return this
    }
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
    return sslSocketFactory(context.socketFactory, manager)
}
