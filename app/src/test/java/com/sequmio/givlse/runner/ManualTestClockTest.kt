package com.sequmio.givlse.runner

import org.junit.Assert.*
import org.junit.Test

class ManualTestClockTest {
    @Test fun creditsOnlyConsecutiveEligibleSamples() {
        val clock = ManualTestClock(1000)
        clock.sample(0,true)
        clock.sample(250,true)
        assertEquals(750L, clock.remainingMs)
        clock.sample(500,false)
        clock.sample(10000,true)
        assertEquals(750L,clock.remainingMs)
        clock.sample(10250,true)
        clock.interrupt()
        clock.sample(20000,true)
        assertEquals(500L,clock.remainingMs)
        clock.sample(30000,true)
        assertEquals(500L,clock.remainingMs)
        clock.sample(30250,true)
        clock.sample(30500,true)
        assertEquals(0L,clock.remainingMs)
    }
}
