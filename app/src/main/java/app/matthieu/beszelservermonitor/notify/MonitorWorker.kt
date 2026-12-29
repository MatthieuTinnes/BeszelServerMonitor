package app.matthieu.beszelservermonitor.notify

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.matthieu.beszelservermonitor.BeszelApp
import app.matthieu.beszelservermonitor.data.SessionState
import app.matthieu.beszelservermonitor.data.remote.HubException
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * One background check: reads systems, alert rules and reboots from the hub, compares them with the
 * previous check and notifies what changed. Runs in the app process, so it shares the session.
 */
class MonitorWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as BeszelApp).container
        val settings = container.store.settings.first().notifications
        if (!settings.enabled) return Result.success()

        val repo = container.repository
        if (repo.session.value is SessionState.Loading) repo.restore()
        val session = (repo.session.value as? SessionState.LoggedIn)?.session ?: return Result.success()

        return try {
            val systems = repo.systems()
            val alerts = repo.alerts()
            // An older hub without the history must not cost the rest of the check.
            val reboots = try {
                repo.rebootHistory()
            } catch (_: HubException) {
                null
            }
            val previous = container.store.loadSnapshot(session.hubUrl)
            val (events, snapshot) = AlertDiff.diff(previous, systems, alerts, reboots)
            container.store.saveSnapshot(session.hubUrl, snapshot)
            container.notifier.show(events, settings)
            Result.success()
        } catch (e: HubException) {
            // 401/403: the session has expired and the app logs out, which cancels the checks.
            if (e.status in 500..599 || e.status == 0) Result.retry() else Result.success()
        } catch (_: IOException) {
            Result.retry()
        }
    }
}

object MonitorScheduler {
    private const val PERIODIC = "beszel-monitor"
    private const val ONCE = "beszel-monitor-now"

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(context: Context, intervalMinutes: Int) {
        val request = PeriodicWorkRequestBuilder<MonitorWorker>(intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<MonitorWorker>().setConstraints(network).build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(PERIODIC)
            cancelUniqueWork(ONCE)
        }
    }
}
