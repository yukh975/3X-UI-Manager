package net.yukh.xui

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import net.yukh.xui.update.LocalReleaseNotices
import net.yukh.xui.update.ReleaseNotices
import androidx.compose.foundation.layout.padding
import net.yukh.xui.ui.components.isTelevision
import net.yukh.xui.ui.components.tvCursor
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.yukh.xui.data.repo.PanelRepository
import net.yukh.xui.i18n.LanguageState
import net.yukh.xui.i18n.LocalAppLanguage
import net.yukh.xui.i18n.resolveLanguage
import net.yukh.xui.security.LockState
import net.yukh.xui.ui.navigation.AppNav
import net.yukh.xui.ui.screen.lock.LockScreen
import net.yukh.xui.ui.theme.XuiTheme

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var languageState: LanguageState

    @Inject
    lateinit var speedUnitState: net.yukh.xui.data.prefs.SpeedUnitState

    @Inject
    lateinit var lockState: LockState

    @Inject
    lateinit var repo: PanelRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Re-lock on returning from the background — but only while signed in, and
        // only after a grace period. A quick switch (e.g. to another app to copy a
        // panel URL) and back within the window does NOT prompt for the passcode,
        // so you stay exactly where you were. The grace timer lives in LockState
        // (a singleton) so it survives activity recreation; the launch lock for a
        // returning user is handled separately by LockState's initial value.
        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP ->
                        if (repo.connected.value) lockState.onBackgrounded()
                    Lifecycle.Event.ON_START ->
                        if (repo.connected.value) lockState.lockIfBackgroundedFor(LOCK_GRACE_MS)
                    else -> {}
                }
            },
        )

        // No Play polling or shared update settings in the APK and F-Droid variants.
        val notices = if (BuildConfig.GOOGLE_PLAY) ReleaseNotices(applicationContext) else null
        if (notices != null) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { notices.monitor(applicationContext) }
        }
        setContent {
            val langPref by languageState.preference.collectAsStateWithLifecycle()
            // Resolving against LocalConfiguration (not a one-off read) is what
            // makes "follow the system" follow it: changing the device language
            // recomposes this and the whole tree switches over.
            val systemLanguage = LocalConfiguration.current.locales[0].language
            val lang = resolveLanguage(langPref, systemLanguage)
            val speedInBits by speedUnitState.inBits.collectAsStateWithLifecycle()
            CompositionLocalProvider(
                LocalAppLanguage provides lang,
                LocalReleaseNotices provides notices,
                net.yukh.xui.ui.format.LocalSpeedInBits provides speedInBits,
            ) {
                XuiTheme {
                    val locked by lockState.locked.collectAsStateWithLifecycle()
                    val connected by repo.connected.collectAsStateWithLifecycle()
                    // Keep the app composed and overlay the (opaque) lock on top, so
                    // unlocking returns to exactly where you were instead of rebuilding
                    // the UI back to the Dashboard. The lock only gates the signed-in
                    // UI — when not connected the Connect screen shows without it.
                    val tv = isTelevision()
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .then(if (tv) Modifier.padding(horizontal = 44.dp, vertical = 24.dp) else Modifier)
                            .tvCursor(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        // Keep forms and their actions together on wide and split-screen windows.
                        // Unmount hidden controls on TV: a remote can otherwise focus them behind the lock.
                        if (!tv || !locked || !connected) {
                            Box(Modifier.widthIn(max = if (tv) 1100.dp else 840.dp).fillMaxSize()) { AppNav() }
                        }
                        if (locked && connected) {
                            LockScreen(lockState = lockState, onUnlocked = {})
                        }
                    }
                }
            }
        }
    }

    private companion object {
        /** Grace before a backgrounded, signed-in app re-locks. */
        const val LOCK_GRACE_MS = 30_000L
    }
}
