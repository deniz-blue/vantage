package blue.deniz.vantage.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import blue.deniz.vantage.app.screens.loadCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Instant

private const val START_REMINDERS_CHANNEL = "start-reminders"
private const val ONGOING_EVENTS_CHANNEL = "ongoing-events"
private const val START_REMINDER_NOTIFICATION_ID = 1
private const val ONGOING_EVENT_NOTIFICATION_ID = 2

class AndroidEventNotifier(private val context: Context) : EventNotifier {
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    override fun showStartReminder(notification: EventNotification) {
        notifications.createNotificationChannel(NotificationChannel(START_REMINDERS_CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        notifications.notify(notification.key, START_REMINDER_NOTIFICATION_ID, build(notification, START_REMINDERS_CHANNEL).setAutoCancel(true).build())
    }

    override fun replaceOngoingEvents(notifications: List<EventNotification>) {
        val manager = this.notifications
        val keys = notifications.map { it.key }.toSet()
        manager.activeNotifications
            .filter { it.id == ONGOING_EVENT_NOTIFICATION_ID && it.tag !in keys }
            .forEach { manager.cancel(it.tag, it.id) }
        if (notifications.isEmpty()) return
        manager.createNotificationChannel(NotificationChannel(ONGOING_EVENTS_CHANNEL, "Ongoing Event", NotificationManager.IMPORTANCE_LOW))
        val now = Clock.System.now()
        for (notification in notifications) {
            val builder = build(notification, ONGOING_EVENTS_CHANNEL).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            notification.endsAt?.let { builder.setTimeoutAfter((it - now).inWholeMilliseconds) }
            manager.notify(notification.key, ONGOING_EVENT_NOTIFICATION_ID, builder.build())
        }
    }

    override fun updateAgainAt(at: Instant?) {
        val update = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, EventNotificationsReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms.cancel(update)
            return
        }
        val millis = at.toEpochMilliseconds()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, update)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, update)
        }
    }

    private fun build(notification: EventNotification, channel: String): Notification.Builder {
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .putExtra(EVENT_ID_EXTRA, notification.eventId)
        val tap = PendingIntent.getActivity(
            context,
            notification.key.hashCode(),
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.event_change_notification)
            .setContentTitle(notification.title)
            .setContentText(notification.text.ifEmpty { null })
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentIntent(tap)
    }
}

class EventNotificationsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notifications = (context.applicationContext as AppStateOwner).appState.eventNotifications ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                loadCatching { notifications.update() }
            } finally {
                pending.finish()
            }
        }
    }
}
