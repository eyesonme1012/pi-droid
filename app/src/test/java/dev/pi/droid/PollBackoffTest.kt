package dev.pi.droid

import org.junit.Assert.assertEquals
import org.junit.Test

class PollBackoffTest {

    @Test
    fun failureSequenceCapsAtMax() {
        val backoff = PollBackoff()

        assertEquals(10_000L, backoff.currentDelayMs)
        assertEquals(20_000L, backoff.onFailure())
        assertEquals(40_000L, backoff.onFailure())
        assertEquals(60_000L, backoff.onFailure())
        assertEquals(60_000L, backoff.onFailure())
        assertEquals(4, backoff.consecutiveFailures)
    }

    @Test
    fun successResetsToBaseDelay() {
        val backoff = PollBackoff()

        backoff.onFailure()
        backoff.onFailure()

        assertEquals(10_000L, backoff.onSuccess())
        assertEquals(0, backoff.consecutiveFailures)
        assertEquals(10_000L, backoff.currentDelayMs)
    }
}
