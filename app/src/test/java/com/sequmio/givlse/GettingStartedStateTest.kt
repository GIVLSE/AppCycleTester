package com.sequmio.givlse

import org.junit.Assert.*
import org.junit.Test
class GettingStartedStateTest {
    @Test fun initialStateNeverClaimsCompletion() {
        val state=GettingStartedState(false,false,false,false,false)
        assertEquals(0,state.checks.count {it})
        assertFalse(state.complete)
    }
    @Test fun reflectsRealSetupAndPublication() {
        val state=GettingStartedState(true,true,true,false,false)
        assertEquals(listOf(true,true,false,true,false,false),state.checks)
        assertFalse(state.complete)
        assertTrue(state.copy(testCase=true,published=true,reports=true).complete)
    }
}
