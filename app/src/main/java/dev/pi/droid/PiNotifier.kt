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
import java.util.Collections

object PiNotifier {
    const val CHANNEL_MONITOR = "pi_monitor"
    const val CHANNEL_EVENTS = "pi_events_v2"
    const val CHANNEL_EVENTS_SILENT = "pi_events_silent_v1"
    private const val LEGACY_CHANNEL_EVENTS = "pi_events"

    const val ACTION_STOP_MONITOR = "dev.pi.droid.action.STOP_MONITOR"
    const val ACTION_REPLY = "dev.pi.droid.action.REPLY"
    const val ACTION_ABORT = "dev.pi.droid.action.ABORT"
    const val ACTION_DISMISS = "dev.pi.droid.action.DISMISS"
    const val ACTION_DISMISS_ALL = "dev.pi.droid.action.DISMISS_ALL"

    const val EXTRA_SESSION_ID = "session_id"
    const val KEY_REPLY = "reply_text"

    const val MONITOR_NOTIFICATION_ID = 1001
    const val SUMMARY_NOTIFICATION_ID = 1002

    private const val GROUP_SESSIONS = "pi_sessions"
    private const val MAX_SUMMARY_LINES = 5

    private val recentTitles = linkedMapOf<Int, String>()
    private val activeSessionIds = Collections.synchronizedSet(mutableSetOf<Int>())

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

        // 通道的重要性创建后不可程序修改，所以「关掉提示音」只能走另一个
        // 静音通道，而不是给同一通道换 sound。
        val silentEvents = NotificationChannel(
            CHANNEL_EVENTS_SILENT,
            context.getString(R.string.notification_channel_events_silent),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            setSound(null, null)
            enableVibration(false)
            description = context.getString(R.string.notification_sound_helper)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannels(listOf(monitor, events, silentEvents))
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

    /** 根据用户开关选通道：响铃通道或静音通道。 */
    private fun eventChannel(context: Context): String =
        if (SettingsStore.get(context).notificationSoundEnabled) CHANNEL_EVENTS else CHANNEL_EVENTS_SILENT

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
        val notification = NotificationCompat.Builder(context, eventChannel(context))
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

    @Synchronized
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

        val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            id + 3,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, eventChannel(context))
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(GROUP_SESSIONS)
            .setDeleteIntent(dismissPending)
            .addAction(replyAction)

        // 「完成后自动切回前台」在没拿到悬浮窗权限时，用全屏 Intent 兜一层：
        // 锁屏状态下系统会直接把 MainActivity 弹起来。
        val wantsForeground = type == AgentMonitor.EventType.COMPLETED &&
            SettingsStore.get(context).autoForegroundEnabled &&
            !AppForeground.visible
        if (wantsForeground &&
            !AppForeground.canStartFromBackground(context) &&
            AppForeground.canUseFullScreenIntent(context)
        ) {
            builder.setFullScreenIntent(open, true)
        }

        if (type == AgentMonitor.EventType.AWAITING) {
            builder.addAction(abortAction)
        }

        // Register before posting: the delete intent can arrive immediately
        // after the notification becomes visible.
        activeSessionIds.add(id)
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build())
            recordSessionTitle(id, text)
            notifySummary(context)
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime; clean up bookkeeping.
            removeActiveSession(context, id)
        }
    }

    /**
     * Posts the group summary notification (InboxStyle) with the five most
     * recent session titles. The summary is auto-cancellable and is removed
     * once the last child notification in the group is gone.
     */
    @Synchronized
    fun notifySummary(context: Context) {
        if (recentTitles.isEmpty()) {
            cancelSummary(context)
            return
        }

        val titles = recentTitles.values.toList()
        val summaryText = context.getString(R.string.session_summary_text)
        val inbox = NotificationCompat.InboxStyle()
            .setBigContentTitle(context.getString(R.string.session_summary_title))
            .setSummaryText(summaryText)
        titles.takeLast(MAX_SUMMARY_LINES).forEach { inbox.addLine(it) }

        val open = PendingIntent.getActivity(
            context,
            SUMMARY_NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // 划掉汇总通知时把同组的子通知一起清掉，否则会留下一堆孤儿通知。
        val dismissAll = PendingIntent.getBroadcast(
            context,
            SUMMARY_NOTIFICATION_ID + 1,
            Intent(context, NotificationActionReceiver::class.java).setAction(ACTION_DISMISS_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_EVENTS_SILENT)
            .setSmallIcon(R.drawable.ic_stat_pi)
            .setContentTitle(context.getString(R.string.session_summary_title))
            .setContentText(summaryText)
            .setStyle(inbox)
            .setContentIntent(open)
            .setDeleteIntent(dismissAll)
            .setAutoCancel(true)
            .setGroup(GROUP_SESSIONS)
            .setGroupSummary(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(SUMMARY_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime.
        }
    }

    /**
     * Cancels a single session notification and, when no child notifications
     * remain in the group, also cancels the group summary.
     */
    @Synchronized
    fun cancelSessionNotification(context: Context, sessionId: String) {
        val id = notificationId(sessionId)
        try {
            NotificationManagerCompat.from(context).cancel(id)
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime.
        }
        removeActiveSession(context, id)
    }

    /** Called from the notification's delete intent when the user swipes it away. */
    @Synchronized
    fun handleNotificationDismissed(context: Context, sessionId: String) {
        removeActiveSession(context, notificationId(sessionId))
    }

    /** Called when the user swipes away the group summary notification. */
    @Synchronized
    fun cancelAllSessionNotifications(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager != null) {
            manager.activeNotifications
                .filter { it.notification.group == GROUP_SESSIONS }
                .forEach { sbn ->
                    if (sbn.tag == null) manager.cancel(sbn.id) else manager.cancel(sbn.tag, sbn.id)
                }
        }
        activeSessionIds.clear()
        recentTitles.clear()
    }

    @Synchronized
    private fun removeActiveSession(context: Context, id: Int) {
        activeSessionIds.remove(id)
        recentTitles.remove(id)
        // Trust the real notification list over in-process bookkeeping: the
        // process may have been restarted, leaving the bookkeeping empty while
        // the summary is still on screen.
        if (!hasOtherSessionNotifications(context, id)) {
            activeSessionIds.clear()
            recentTitles.clear()
            cancelSummary(context)
            return
        }
        // 还有别的会话通知：重发汇总，去掉刚消失的那一条。
        if (recentTitles.isNotEmpty()) notifySummary(context)
    }

    /**
     * Reads the real notification list instead of trusting in-process state, so
     * a process restart cannot leave a stale summary behind.
     */
    private fun hasOtherSessionNotifications(context: Context, exceptId: Int): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.activeNotifications.any {
            it.id != exceptId &&
                it.id != SUMMARY_NOTIFICATION_ID &&
                it.notification.group == GROUP_SESSIONS
        }
    }

    private fun cancelSummary(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(SUMMARY_NOTIFICATION_ID)
        } catch (_: SecurityException) {
            // Notification permission revoked at runtime.
        }
    }

    private fun recordSessionTitle(id: Int, text: String) {
        // Re-insert so the map stays in "most recently notified last" order.
        recentTitles.remove(id)
        recentTitles[id] = text
        while (recentTitles.size > MAX_SUMMARY_LINES) {
            val oldest = recentTitles.keys.firstOrNull() ?: break
            recentTitles.remove(oldest)
        }
    }
}
