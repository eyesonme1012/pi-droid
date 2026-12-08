package dev.pi.droid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        if (action == PiNotifier.ACTION_DISMISS_ALL) {
            PiNotifier.cancelAllSessionNotifications(context)
            return
        }

        val sessionId = intent.getStringExtra(PiNotifier.EXTRA_SESSION_ID) ?: return

        if (action == PiNotifier.ACTION_DISMISS) {
            PiNotifier.handleNotificationDismissed(context, sessionId)
            return
        }

        val reply = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(PiNotifier.KEY_REPLY)
            ?.toString()

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val success = withTimeoutOrNull(9_500) {
                    val api = PiApi(SettingsStore.get(context))
                    when (action) {
                        PiNotifier.ACTION_REPLY -> if (!reply.isNullOrBlank()) {
                            api.prompt(sessionId, reply.trim())
                        } else {
                            false
                        }
                        PiNotifier.ACTION_ABORT -> api.abort(sessionId)
                        else -> false
                    }
                } ?: false

                if (success) {
                    withContext(Dispatchers.Main) {
                        PiNotifier.cancelSessionNotification(context, sessionId)
                    }
                } else {
                    PiNotifier.notifyActionFailed(context, sessionId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
