package blue.deniz.vantage.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import blue.deniz.vantage.app.screens.loadCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Instant

private const val EVENT_CHANGES_CHANNEL = "event-changes"
private const val EVENT_CHANGE_NOTIFICATION_ID = 0
private const val START_REMINDERS_CHANNEL = "start-reminders"
private const val ONGOING_EVENTS_CHANNEL = "ongoing-events"
private const val START_REMINDER_NOTIFICATION_ID = 1
private const val ONGOING_EVENT_NOTIFICATION_ID = 2
private const val WAKING_UPDATE_REQUEST = 0
private const val AWAKE_UPDATE_REQUEST = 1
private const val ONGOING_EVENT_TITLE = "Ongoing Event"
private const val ONGOING_EVENT_KEY_EXTRA = "blue.deniz.vantage.ONGOING_EVENT_KEY"

class AndroidEventNotifier(private val context: Context) : EventNotifier {
    private val notifications get() = context.getSystemService(NotificationManager::class.java)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    override fun showEventChange(notification: EventChangeNotification) {
        notifications.createNotificationChannel(NotificationChannel(EVENT_CHANGES_CHANNEL, "Event Changes", NotificationManager.IMPORTANCE_DEFAULT))
        val shown = builder(EVENT_CHANGES_CHANNEL, notification.eventId, StartReminderTarget.Event(notification.eventId))
            .setContentTitle(notification.title)
            .setContentText(notification.lines.first())
            .setStyle(Notification.BigTextStyle().bigText(notification.lines.joinToString("\n")))
            .setAutoCancel(true)
            .build()
        notifications.notify(notification.eventId, EVENT_CHANGE_NOTIFICATION_ID, shown)
    }

    override fun showStartReminder(notification: StartReminderNotification) {
        notifications.createNotificationChannel(NotificationChannel(START_REMINDERS_CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        notifications.notify(notification.key, START_REMINDER_NOTIFICATION_ID, build(notification, START_REMINDERS_CHANNEL).setAutoCancel(true).build())
    }

    override fun replaceOngoingEvents(notifications: List<OngoingEventNotification>) {
        val manager = this.notifications
        val keys = notifications.map { it.key }.toSet()
        manager.activeNotifications
            .filter { it.id == ONGOING_EVENT_NOTIFICATION_ID && it.tag !in keys }
            .forEach { manager.cancel(it.tag, it.id) }
        if (notifications.isEmpty()) return
        manager.createNotificationChannel(NotificationChannel(ONGOING_EVENTS_CHANNEL, ONGOING_EVENT_TITLE, NotificationManager.IMPORTANCE_LOW))
        val now = Clock.System.now()
        for (notification in notifications) {
            manager.notify(notification.key, ONGOING_EVENT_NOTIFICATION_ID, buildOngoing(notification, now))
        }
    }

    override fun scheduleUpdates(updates: NotificationUpdates) {
        setUpdateAlarm(WAKING_UPDATE_REQUEST, updates.wakingThePhoneAt, AlarmManager.RTC_WAKEUP)
        setUpdateAlarm(AWAKE_UPDATE_REQUEST, updates.whileAwakeAt, AlarmManager.RTC)
    }

    private fun setUpdateAlarm(request: Int, at: Instant?, type: Int) {
        val update = PendingIntent.getBroadcast(
            context,
            request,
            Intent(context, EventNotificationsReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms.cancel(update)
            return
        }
        val millis = at.toEpochMilliseconds()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(type, millis, update)
        } else {
            alarms.setAndAllowWhileIdle(type, millis, update)
        }
    }

    private fun build(notification: StartReminderNotification, channel: String): Notification.Builder =
        builder(channel, notification.key, notification.target)
            .setContentTitle(notification.title)
            .setContentText(notification.text.ifEmpty { null })

    private fun buildOngoing(notification: OngoingEventNotification, now: Instant): Notification {
        val end = endOngoingEvent(notification.key)
        val builder = builder(ONGOING_EVENTS_CHANNEL, notification.key, StartReminderTarget.Event(notification.eventId))
            .setContentTitle(ONGOING_EVENT_TITLE)
            .setContentText(notification.name)
            .setSubText(notification.detail.ifEmpty { null })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(end)
            .setTimeoutAfter((notification.timesOutAt - now).inWholeMilliseconds)
            .setShowWhen(true)
            .setUsesChronometer(true)
        val endsAt = notification.endsAt
        if (endsAt == null) {
            builder.setWhen(notification.startsAt.toEpochMilliseconds())
            builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ongoing_event_end), "End", end).build())
        } else {
            val total = (endsAt - notification.startsAt).inWholeSeconds.toInt().coerceAtLeast(1)
            val elapsed = (now - notification.startsAt).inWholeSeconds.toInt().coerceIn(0, total)
            builder.setWhen(endsAt.toEpochMilliseconds()).setChronometerCountDown(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                builder.setStyle(Notification.ProgressStyle().addProgressSegment(Notification.ProgressStyle.Segment(total)).setProgress(elapsed))
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) builder.setRequestPromotedOngoing(true)
        return builder.build()
    }

    private fun builder(channel: String, key: String, target: StartReminderTarget): Notification.Builder {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        val open = when (target) {
            is StartReminderTarget.Event -> launch.putExtra(EVENT_ID_EXTRA, target.id)
            is StartReminderTarget.Marker -> launch.putExtra(MARKER_ID_EXTRA, target.id)
        }
        val tap = PendingIntent.getActivity(
            context,
            key.hashCode(),
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.event_change_notification)
            .setCategory(Notification.CATEGORY_EVENT)
            .setContentIntent(tap)
    }

    private fun endOngoingEvent(key: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        key.hashCode(),
        Intent(context, EndOngoingEventReceiver::class.java).putExtra(ONGOING_EVENT_KEY_EXTRA, key),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

class EndOngoingEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(ONGOING_EVENT_KEY_EXTRA) ?: return
        context.getSystemService(NotificationManager::class.java).cancel(key, ONGOING_EVENT_NOTIFICATION_ID)
        val notifications = (context.applicationContext as AppStateOwner).appState.eventNotifications ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                loadCatching { notifications.endOngoingEvent(key) }
            } finally {
                pending.finish()
            }
        }
    }
}

class EventNotificationsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = (context.applicationContext as AppStateOwner).appState
        state.readClock()
        val notifications = state.eventNotifications ?: return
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
