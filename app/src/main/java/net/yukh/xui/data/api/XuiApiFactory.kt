package net.yukh.xui.data.api

import net.yukh.xui.BuildConfig
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import net.yukh.xui.data.auth.BearerInterceptor
import net.yukh.xui.data.auth.TrustRequest
import net.yukh.xui.data.auth.panelTransport
import net.yukh.xui.data.prefs.ConnectionProfile
import net.yukh.xui.data.prefs.ConnectionAuth
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/**
 * Builds a Retrofit-backed token-authenticated [XuiApi].
 *
 * The factory is intentionally dumb: it does NOT validate the token. That's the
 * repository's job — the factory just wires the Bearer interceptor so subsequent
 * calls are authenticated.
 */
object XuiApiFactory {

    fun tokenAuthed(
        profile: ConnectionProfile,
        json: Json,
        onTrustRequired: (TrustRequest) -> Unit = {},
    ): XuiApi {
        val token = (profile.auth as ConnectionAuth.Token).token
        val client = panelClient(profile, token, onTrustRequired)
        return makeRetrofit(profile.baseUrl, client, json).create(XuiApi::class.java)
    }

    internal fun panelClient(
        profile: ConnectionProfile,
        token: String,
        onTrustRequired: (TrustRequest) -> Unit,
    ): OkHttpClient = OkHttpClient.Builder()
            .apply {
                if (BuildConfig.GOOGLE_PLAY) {
                    if (profile.baseUrl == DemoPanel.URL) addInterceptor(DemoPanel)
                    followRedirects(false)
                    addInterceptor { chain ->
                        if (!chain.request().url.isHttps) throw java.io.IOException("HTTPS is required")
                        chain.proceed(chain.request())
                    }
                }
            }
            .panelTransport(profile, onTrustRequired)
            .addInterceptor(BearerInterceptor { token })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            // Mark requests as XHR (like the web UI) so the panel answers a
            // rejected token / expired session with 401 — not 404 — letting the
            // app tell "auth lost" apart from a genuine "not found".
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("X-Requested-With", "XMLHttpRequest")
                        .build(),
                )
            }
            .build()

    private fun makeRetrofit(baseUrl: String, client: OkHttpClient, json: Json): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
}
