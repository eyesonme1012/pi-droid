package dev.pi.droid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventDebouncerTest {

    @Test
    fun secondSameTypeWithinWindowIsSwallowed() {
        var now = 0L
        val debouncer = EventDebouncer(nowMs = { now })
        val event = AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s1")

        assertTrue(debouncer.shouldEmit(event))

        now = 29_999L
        assertFalse(debouncer.shouldEmit(event))

        now = 30_000L
        assertTrue(debouncer.shouldEmit(event))
    }

    @Test
    fun expiredTimestampsArePruned() {
        var now = 0L
        val debouncer = EventDebouncer(nowMs = { now })

        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s1")))
        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.COMPLETED, "s1")))
        assertEquals(2, debouncer.trackedEventCount())

        now = 30_000L
        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s2")))

        // Both old entries expired; only the new key remains.
        assertEquals(1, debouncer.trackedEventCount())
    }

    @Test
    fun differentTypesAndSessionsAreIndependent() {
        var now = 0L
        val debouncer = EventDebouncer(nowMs = { now })

        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s1")))
        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.COMPLETED, "s1")))
        assertTrue(debouncer.shouldEmit(AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s2")))
    }
}
