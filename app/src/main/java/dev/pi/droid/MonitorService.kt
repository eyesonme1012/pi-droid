package dev.pi.droid

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            PiNotifier.MONITOR_NOTIFICATION_ID,
            PiNotifier.monitorNotification(this),
            type,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PiNotifier.ACTION_STOP_MONITOR) {
            stopSelf()
            return START_NOT_STICKY
        }

        val settings = SettingsStore.get(this)
        if (!settings.notificationsEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (pollJob == null) {
            pollJob = scope.launch {
                val api = PiApi(settings)
                val monitor = AgentMonitor(pollState = { api.runningState() })
                val backoff = PollBackoff()
                var idlePolls = 0
                var delayMs = backoff.currentDelayMs
                while (isActive) {
                    val result = monitor.poll()
                    if (result == null) {
                        // Network/server failure: back off, break the consecutive
                        // idle streak, and never stop the service because of it.
                        delayMs = backoff.onFailure()
                        idlePolls = 0
                    } else {
                        delayMs = backoff.onSuccess()
                        if (result.events.isNotEmpty()) {
                            val titles = api.sessionTitles()
                            val notifiable = result.events
                                .filter { it.type != AgentMonitor.EventType.STARTED }
                            notifiable.forEach { event ->
                                PiNotifier.notifyEvent(
                                    this@MonitorService,
                                    event.type,
                                    event.sessionId,
                                    titles[event.sessionId],
                                )
                            }
                            // 一轮工作完成后把 App 拉到前台（默认开启，可在设置里关）。
                            if (settings.autoForegroundEnabled) {
                                notifiable
                                    .firstOrNull { it.type == AgentMonitor.EventType.COMPLETED }
                                    ?.let { AppForeground.bringToFront(this@MonitorService, it.sessionId) }
                            }
                        }
                        // Only idle when a successful poll confirms nothing is running.
                        idlePolls = if (result.running.isEmpty() && result.awaiting.isEmpty()) {
                            idlePolls + 1
                        } else {
                            0
                        }
                    }

                    // Stop after roughly an hour of consecutive successful polls
                    // with nothing running or awaiting input.
                    if (idlePolls >= 360) {
                        stopSelf()
                        break
                    }
                    delay(delayMs)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        var isRunning = false
            private set
    }
}
