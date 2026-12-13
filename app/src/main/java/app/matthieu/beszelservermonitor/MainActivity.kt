package app.matthieu.beszelservermonitor

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.matthieu.beszelservermonitor.data.SessionState
import app.matthieu.beszelservermonitor.data.local.AppSettings
import app.matthieu.beszelservermonitor.notify.Notifier
import app.matthieu.beszelservermonitor.ui.AppNavigation
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.components.Loading
import app.matthieu.beszelservermonitor.ui.screens.login.LoginScreen
import app.matthieu.beszelservermonitor.ui.theme.BentoTheme
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.flow.MutableStateFlow

/** A [FragmentActivity], which the biometric prompt needs to show itself. */
class MainActivity : FragmentActivity() {
    /** System to open, set when the activity is launched from a notification. */
    private val openSystem = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) readDeepLink(intent)
        val container = (application as BeszelApp).container
        setContent {
            val settings by container.store.settings.collectAsStateWithLifecycle(AppSettings())
            val session by container.repository.session.collectAsStateWithLifecycle()
            val systemToOpen by openSystem.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { container.repository.restore() }
            SideEffect { Format.units = settings.units }
            BentoTheme(settings.theme, settings.accent) {
                SystemBars()
                when (val s = session) {
                    SessionState.Loading -> Loading()
                    SessionState.LoggedOut -> LoginScreen()
                    is SessionState.LoggedIn -> AppNavigation(s.session, systemToOpen, onSystemOpened = { openSystem.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readDeepLink(intent)
    }

    private fun readDeepLink(intent: Intent) {
        intent.getStringExtra(Notifier.EXTRA_SYSTEM_ID)?.let { openSystem.value = it }
        intent.removeExtra(Notifier.EXTRA_SYSTEM_ID)
    }

    @Composable
    private fun SystemBars() {
        val bento = LocalBento.current
        LaunchedEffect(bento.isDark) {
            val transparent = android.graphics.Color.TRANSPARENT
            val style = if (bento.isDark) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, bento.ink.toArgb())
            }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }
    }
}
