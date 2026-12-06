package dev.pi.droid

class AgentMonitor(private val api: PiApi) {
    enum class EventType { STARTED, COMPLETED, AWAITING }

    data class Event(val type: EventType, val sessionId: String)

    private var previousRunning: Set<String> = emptySet()
    private var previousAwaiting: Set<String> = emptySet()
    private var seeded = false

    suspend fun poll(): List<Event> {
        val state = api.runningState() ?: return emptyList()

        if (!seeded) {
            previousRunning = state.running
            previousAwaiting = state.awaiting
            seeded = true
            return emptyList()
        }

        val events = mutableListOf<Event>()
        (state.running - previousRunning).forEach { events += Event(EventType.STARTED, it) }
        (state.awaiting - previousAwaiting).forEach { events += Event(EventType.AWAITING, it) }
        (previousRunning - state.running - state.awaiting).forEach {
            events += Event(EventType.COMPLETED, it)
        }

        previousRunning = state.running
        previousAwaiting = state.awaiting
        return events
    }
}
