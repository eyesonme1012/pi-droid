package dev.pi.droid

/**
 * Backoff policy for the monitor polling loop.
 *
 * The delay sequence is 10s -> 20s -> 40s -> 60s (capped at 60s). A single
 * successful poll resets the delay back to the base 10s immediately.
 */
class PollBackoff(
    private val stepsMs: List<Long> = listOf(10_000L, 20_000L, 40_000L, 60_000L),
) {
    init {
        require(stepsMs.isNotEmpty()) { "stepsMs must not be empty" }
    }

    var consecutiveFailures = 0
        private set

    val currentDelayMs: Long
        get() = if (consecutiveFailures == 0) {
            stepsMs.first()
        } else {
            stepsMs[minOf(consecutiveFailures, stepsMs.lastIndex)]
        }

    /** Records a failed poll and returns the delay to wait before the next poll. */
    fun onFailure(): Long {
        consecutiveFailures += 1
        return currentDelayMs
    }

    /** Records a successful poll and returns the delay to wait before the next poll. */
    fun onSuccess(): Long {
        consecutiveFailures = 0
        return currentDelayMs
    }
}
