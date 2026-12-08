package dev.pi.droid

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentMonitorTest {

    @Test
    fun runningToAwaiting() = runBlocking {
        val states = arrayOf(
            RunningState(running = setOf("s1"), awaiting = emptySet(), version = 1L),
            RunningState(running = emptySet(), awaiting = setOf("s1"), version = 2L),
        )
        var index = 0
        val monitor = AgentMonitor(pollState = { states[index++] })

        assertTrue(monitor.poll()!!.events.isEmpty())

        val result = monitor.poll()!!
        assertEquals(
            listOf(AgentMonitor.Event(AgentMonitor.EventType.AWAITING, "s1")),
            result.events,
        )
        assertEquals(setOf("s1"), result.awaiting)
    }

    @Test
    fun runningToCompleted() = runBlocking {
        val states = arrayOf(
            RunningState(running = setOf("s1"), awaiting = emptySet(), version = 1L),
            RunningState(running = emptySet(), awaiting = emptySet(), version = 2L),
        )
        var index = 0
        val monitor = AgentMonitor(pollState = { states[index++] })

        assertTrue(monitor.poll()!!.events.isEmpty())

        val result = monitor.poll()!!
        assertEquals(
            listOf(AgentMonitor.Event(AgentMonitor.EventType.COMPLETED, "s1")),
            result.events,
        )
        assertTrue(result.running.isEmpty())
    }

    @Test
    fun jitterDoesNotRetriggerSameCompletion() = runBlocking {
        var now = 0L
        val debouncer = EventDebouncer(nowMs = { now })
        val states = arrayOf(
            RunningState(running = setOf("s1"), awaiting = emptySet(), version = 1L),
            RunningState(running = emptySet(), awaiting = emptySet(), version = 2L),
            RunningState(running = setOf("s1"), awaiting = emptySet(), version = 3L),
            RunningState(running = emptySet(), awaiting = emptySet(), version = 4L),
        )
        var index = 0
        val monitor = AgentMonitor(pollState = { states[index++] }, debouncer = debouncer)

        assertTrue(monitor.poll()!!.events.isEmpty())

        val firstCompleted = monitor.poll()!!
        assertEquals(
            listOf(AgentMonitor.Event(AgentMonitor.EventType.COMPLETED, "s1")),
            firstCompleted.events,
        )

        val reappeared = monitor.poll()!!
        assertEquals(
            listOf(AgentMonitor.Event(AgentMonitor.EventType.STARTED, "s1")),
            reappeared.events,
        )

        // Same COMPLETED event for s1 within the 30s debounce window: swallowed.
        val jittered = monitor.poll()!!
        assertTrue(jittered.events.isEmpty())
    }
}
