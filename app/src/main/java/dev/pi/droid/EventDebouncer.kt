package dev.pi.droid

/**
 * Per-session, per-event-type debounce for notification events.
 *
 * Keeps the last emission timestamp for each (type, sessionId) pair and drops
 * duplicates that arrive within [windowMs]. The clock is injectable so tests
 * can advance time deterministically.
 */
class EventDebouncer(
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lastEmittedAt = mutableMapOf<String, Long>()

    fun shouldEmit(event: AgentMonitor.Event): Boolean {
        // Only AWAITING/COMPLETED notifications need de-duplication. STARTED
        // events are bookkeeping for the monitor and are never notified.
        if (event.type == AgentMonitor.EventType.STARTED) {
            return true
        }
        val key = "${event.type}:${event.sessionId}"
        val now = nowMs()
        pruneExpired(now)
        val last = lastEmittedAt[key]
        if (last != null && now - last < windowMs) {
            return false
        }
        lastEmittedAt[key] = now
        return true
    }

    /** Drops timestamps that can no longer suppress an event. */
    private fun pruneExpired(now: Long) {
        val iterator = lastEmittedAt.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value >= windowMs) {
                iterator.remove()
            }
        }
    }

    internal fun trackedEventCount(): Int = lastEmittedAt.size

    companion object {
        const val DEFAULT_WINDOW_MS = 30_000L
    }
}
