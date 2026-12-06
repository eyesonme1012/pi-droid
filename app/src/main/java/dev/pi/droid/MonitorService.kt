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

        val settings = SettingsStore(this)
        if (!settings.notificationsEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (pollJob == null) {
            pollJob = scope.launch {
                val api = PiApi(settings)
                val monitor = AgentMonitor(api)
                var idlePolls = 0
                while (isActive) {
                    val events = monitor.poll()
                    if (events.isEmpty()) {
                        idlePolls += 1
                    } else {
                        idlePolls = 0
                        val titles = api.sessionTitles()
                        events
                            .filter { it.type != AgentMonitor.EventType.STARTED }
                            .forEach { event ->
                                PiNotifier.notifyEvent(
                                    this@MonitorService,
                                    event.type,
                                    event.sessionId,
                                    titles[event.sessionId],
                                )
                            }
                    }

                    // Stop after roughly an hour with nothing running.
                    if (idlePolls > 360) {
                        stopSelf()
                        break
                    }
                    delay(POLL_INTERVAL_MS)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val POLL_INTERVAL_MS = 10_000L
    }
}
