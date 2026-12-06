package dev.pi.droid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput

object PiNotifier {
    const val CHANNEL_MONITOR = "pi_monitor"
    const val CHANNEL_EVENTS = "pi_events_v2"
    private const val LEGACY_CHANNEL_EVENTS = "pi_events"

    const val ACTION_STOP_MONITOR = "dev.pi.droid.action.STOP_MONITOR"
    const val ACTION_REPLY = "dev.pi.droid.action.REPLY"
    const val ACTION_ABORT = "dev.pi.droid.action.ABORT"

    const val EXTRA_SESSION_ID = "session_id"
    const val KEY_REPLY = "reply_text"

    const val MONITOR_NOTIFICATION_ID = 1001

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val monitor = NotificationChannel(
            CHANNEL_MONITOR,
            context.getString(R.string.notification_channel_monitor),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            description = context.getString(R.string.monitor_text)
        }

        val events = NotificationChannel(
            CHANNEL_EVENTS,
            context.getString(R.string.notification_channel_events),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notifications_helper)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannels(listOf(monitor, events))
        // Recreate from a new id so existing installs pick up public lock-screen
        // visibility; the old channel keeps whatever the user configured.
        manager.deleteNotificationChannel(LEGACY_CHANNEL_EVENTS)
    }

    fun monitorNotification(context: Context): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            10,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            context,
            11,
            Intent(context, MonitorService::class.java).setAction(ACTION_STOP_MONITOR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setContentTitle(context.getString(R.string.monitor_title))
            .setContentText(context.getString(R.string.monitor_text))
            .setContentIntent(openApp)
            .addAction(0, context.getString(R.string.stop_monitor), stop)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    fun notificationId(sessionId: String): Int =
        2000 + (sessionId.hashCode() and 0x7fffffff) % 100_000

    fun notifyActionFailed(context: Context, sessionId: String) {
        val id = notificationId(sessionId) + 100_000
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_SESSION_ID, sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setContentTitle(context.getString(R.string.action_failed_title))
            .setContentText(context.getString(R.string.action_failed_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime.
        }
    }

    fun notifyEvent(
        context: Context,
        type: AgentMonitor.EventType,
        sessionId: String,
        sessionTitle: String?,
    ) {
        val title = when (type) {
            AgentMonitor.EventType.AWAITING -> context.getString(R.string.session_input_title)
            else -> context.getString(R.string.session_done_title)
        }
        val text = sessionTitle?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.session_untitled)
        val id = notificationId(sessionId)

        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_SESSION_ID, sessionId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val replyPending = PendingIntent.getBroadcast(
            context,
            id + 1,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val remoteInput = RemoteInput.Builder(KEY_REPLY)
            .setLabel(context.getString(R.string.reply_hint))
            .build()
        val replyAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_pi,
            context.getString(R.string.reply),
            replyPending,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val abortIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_ABORT
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val abortPending = PendingIntent.getBroadcast(
            context,
            id + 2,
            abortIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val abortAction = NotificationCompat.Action.Builder(
            R.drawable.ic_stat_pi,
            context.getString(R.string.abort),
            abortPending,
        ).build()

        val builder = NotificationCompat.Builder(context, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup("pi_sessions")
            .addAction(replyAction)

        if (type == AgentMonitor.EventType.AWAITING) {
            builder.addAction(abortAction)
        }

        try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime; nothing else to do.
        }
    }
}
