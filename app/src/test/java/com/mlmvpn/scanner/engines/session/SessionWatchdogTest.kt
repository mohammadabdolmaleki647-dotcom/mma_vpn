package com.mlmvpn.scanner.engines.session

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The watchdog rule: one miss is nothing, two misses in a row fail over, a success clears the
 * streak but keeps the failover count (the Lab shows both).
 */
class SessionWatchdogTest {

    @Test
    fun successOnACleanStateChangesNothing() {
        val (s, a) = SessionWatchdog.step(SessionWatchdog.State(), probeOk = true)
        assertEquals(SessionWatchdog.State(), s)
        assertEquals(SessionWatchdog.Action.NONE, a)
    }

    @Test
    fun oneMissCountsAndDoesNotFailOver() {
        val (s, a) = SessionWatchdog.step(SessionWatchdog.State(), probeOk = false)
        assertEquals(1, s.misses)
        assertEquals(0, s.failovers)
        assertEquals(SessionWatchdog.Action.COUNT_MISS, a)
    }

    @Test
    fun secondMissFailsOverAndResets() {
        var st = SessionWatchdog.State(misses = 1)
        val (s, a) = SessionWatchdog.step(st, probeOk = false)
        assertEquals(0, s.misses)
        assertEquals(1, s.failovers)
        assertEquals(SessionWatchdog.Action.FAILOVER, a)
    }

    @Test
    fun recoveryClearsMissesButKeepsFailovers() {
        var st = SessionWatchdog.State(misses = 1, failovers = 3)
        val (s, a) = SessionWatchdog.step(st, probeOk = true)
        assertEquals(0, s.misses)
        assertEquals(3, s.failovers)
        assertEquals(SessionWatchdog.Action.NONE, a)
    }

    @Test
    fun alreadyCleanSuccessIsANoOp() {
        val st = SessionWatchdog.State(failovers = 2)
        val (s, a) = SessionWatchdog.step(st, probeOk = true)
        assertEquals(st, s)
        assertEquals(SessionWatchdog.Action.NONE, a)
    }

    @Test
    fun threeMissesDoNotFailOverTwice() {
        var st = SessionWatchdog.State()
        val (s1, _) = SessionWatchdog.step(st, probeOk = false)
        val (s2, a2) = SessionWatchdog.step(s1, probeOk = false)
        val (s3, a3) = SessionWatchdog.step(s2, probeOk = false)
        assertEquals(1, s2.failovers)
        assertEquals(SessionWatchdog.Action.FAILOVER, a2)
        // after the failover the counter starts over: the third miss is just the first of a new pair
        assertEquals(1, s3.misses)
        assertEquals(1, s3.failovers)
        assertEquals(SessionWatchdog.Action.COUNT_MISS, a3)
    }
}
