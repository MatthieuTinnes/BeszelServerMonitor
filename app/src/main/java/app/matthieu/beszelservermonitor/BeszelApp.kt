package app.matthieu.beszelservermonitor

import android.app.Application
import app.matthieu.beszelservermonitor.data.BeszelRepository
import app.matthieu.beszelservermonitor.data.SessionState
import app.matthieu.beszelservermonitor.data.demo.DemoInterceptor
import app.matthieu.beszelservermonitor.data.local.BiometricVault
import app.matthieu.beszelservermonitor.data.local.SessionStore
import app.matthieu.beszelservermonitor.data.remote.PocketBaseClient
import app.matthieu.beszelservermonitor.data.remote.RealtimeClient
import app.matthieu.beszelservermonitor.notify.MonitorScheduler
import app.matthieu.beszelservermonitor.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Manual dependency container: one instance of each service for the whole process. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(DemoInterceptor())
        .build()
    val pb = PocketBaseClient(http)
    val realtime = RealtimeClient(pb, appScope)
    val store = SessionStore(app)
    val vault = BiometricVault(app)
    val repository = BeszelRepository(pb, realtime, store, appScope, vault)
    val notifier = Notifier(app)
}

class BeszelApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.notifier.createChannels()
        keepChecksInSync()
    }

    /** Background checks run only while logged in with notifications on; turning them off resets the baseline. */
    private fun keepChecksInSync() {
        val c = container
        c.appScope.launch {
            combine(c.store.settings.map { it.notifications }, c.repository.session) { n, s -> n to s }
                .distinctUntilChanged()
                .collect { (n, s) ->
                    when {
                        s is SessionState.Loading -> Unit
                        s is SessionState.LoggedIn && n.enabled -> MonitorScheduler.schedule(this@BeszelApp, n.intervalMinutes)
                        else -> {
                            MonitorScheduler.cancel(this@BeszelApp)
                            c.store.clearSnapshot()
                        }
                    }
                }
        }
    }
}
