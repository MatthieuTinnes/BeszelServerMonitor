package app.matthieu.beszelservermonitor.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.matthieu.beszelservermonitor.MainActivity
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.data.local.NotificationSettings
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.ui.Format
import app.matthieu.beszelservermonitor.ui.alertLabel
import app.matthieu.beszelservermonitor.ui.alertUnit
import java.util.Locale

/** Posts the notifications of the background check. */
class Notifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /** True when the app may post: permission granted (Android 13+) and notifications not blocked. */
    fun canPost(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    fun createChannels() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.notif_channel_alerts), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.notif_channel_alerts_desc) },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RECOVERY, context.getString(R.string.notif_channel_recovery), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = context.getString(R.string.notif_channel_recovery_desc) },
        )
    }

    fun show(events: List<MonitorEvent>, settings: NotificationSettings) {
        events.filter { event ->
            when (event) {
                is MonitorEvent.SystemDown -> settings.systemDown
                is MonitorEvent.AlertTriggered, is MonitorEvent.SystemRebooted -> settings.alerts
                is MonitorEvent.SystemUp -> settings.resolved && settings.systemDown
                is MonitorEvent.AlertResolved -> settings.resolved && settings.alerts
            }
        }.forEach(::post)
    }

    fun showTest() {
        post(
            tag = "test",
            channel = CHANNEL_ALERTS,
            title = context.getString(R.string.notif_test_title),
            text = context.getString(R.string.notif_test_text),
            systemId = null,
        )
    }

    private fun post(event: MonitorEvent) {
        val (title, text) = when (event) {
            is MonitorEvent.SystemDown ->
                context.getString(R.string.notif_down_title, event.systemName) to context.getString(R.string.notif_down_text)
            is MonitorEvent.SystemUp ->
                context.getString(R.string.notif_up_title, event.systemName) to context.getString(R.string.notif_up_text)
            is MonitorEvent.AlertTriggered -> {
                val a = event.alert
                val spec = AlertSpec.of(a.name)
                when {
                    spec != null && !spec.hasThreshold ->
                        context.getString(R.string.notif_alert_state, event.systemName, label(a.name)) to
                            context.getString(R.string.notif_alert_state_text)
                    else -> {
                        val threshold = formatValue(a.value) + alertUnit(a.name).let { if (it.isEmpty()) "" else " $it" }
                        val res = if (spec?.below == true) R.string.notif_alert_below else R.string.notif_alert_above
                        context.getString(res, event.systemName, label(a.name), threshold) to
                            (if (spec?.hasDuration == false) "" else context.getString(R.string.notif_alert_text, formatValue(a.min)))
                    }
                }
            }
            is MonitorEvent.SystemRebooted ->
                context.getString(R.string.notif_reboot_title, event.systemName) to
                    context.getString(R.string.notif_reboot_text, Format.parseDate(event.created)?.let(Format::dateTime) ?: event.created)
            is MonitorEvent.AlertResolved ->
                context.getString(R.string.notif_resolved_title, event.systemName, label(event.alert.name)) to
                    context.getString(R.string.notif_resolved_text)
        }
        val channel = when (event) {
            is MonitorEvent.SystemDown, is MonitorEvent.AlertTriggered, is MonitorEvent.SystemRebooted -> CHANNEL_ALERTS
            else -> CHANNEL_RECOVERY
        }
        post(event.key, channel, title, text, event.systemId)
    }

    @SuppressLint("MissingPermission") // checked by canPost()
    private fun post(tag: String, channel: String, title: String, text: String, systemId: String?) {
        if (!canPost()) return
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .apply { if (systemId != null) putExtra(EXTRA_SYSTEM_ID, systemId) }
        val pending = PendingIntent.getActivity(
            context,
            tag.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(if (channel == CHANNEL_ALERTS) NotificationCompat.CATEGORY_ERROR else NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .build()
        // The tag is shared by an event and its recovery: "back online" replaces "offline".
        manager.notify(tag, NOTIFICATION_ID, notification)
    }

    private fun label(name: String): String =
        context.getString(alertLabel(name)).replaceFirstChar { it.titlecase(Locale.getDefault()) }

    private fun formatValue(v: Double): String =
        if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.getDefault(), "%.1f", v)

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_RECOVERY = "recovery"
        const val EXTRA_SYSTEM_ID = "app.matthieu.beszelservermonitor.SYSTEM_ID"
        private const val GROUP = "beszel"
        private const val NOTIFICATION_ID = 1
    }
}
