package dev.pi.droid

class AgentMonitor(
    private val pollState: suspend () -> RunningState?,
    private val debouncer: EventDebouncer = EventDebouncer(),
) {
    enum class EventType { STARTED, COMPLETED, AWAITING }

    data class Event(val type: EventType, val sessionId: String)

    data class PollResult(
        val events: List<Event>,
        val running: Set<String>,
        val awaiting: Set<String>,
    )

    private var previousRunning: Set<String> = emptySet()
    private var previousAwaiting: Set<String> = emptySet()
    private var seeded = false

    suspend fun poll(): PollResult? {
        val state = pollState() ?: return null

        if (!seeded) {
            previousRunning = state.running
            previousAwaiting = state.awaiting
            seeded = true
            return PollResult(emptyList(), state.running, state.awaiting)
        }

        val events = mutableListOf<Event>()
        (state.running - previousRunning).forEach { events += Event(EventType.STARTED, it) }
        (state.awaiting - previousAwaiting).forEach { events += Event(EventType.AWAITING, it) }
        (previousRunning - state.running - state.awaiting).forEach {
            events += Event(EventType.COMPLETED, it)
        }

        previousRunning = state.running
        previousAwaiting = state.awaiting
        return PollResult(
            events = events.filter { debouncer.shouldEmit(it) },
            running = state.running,
            awaiting = state.awaiting,
        )
    }
}
