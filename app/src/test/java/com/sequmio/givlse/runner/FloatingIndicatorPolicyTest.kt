package com.sequmio.givlse.runner

import com.sequmio.givlse.model.ExecutionMode
import com.sequmio.givlse.model.RunPhase
import org.junit.Assert.*
import org.junit.Test

class FloatingIndicatorPolicyTest {
    @Test fun manualAndPausedTime() {
        val manual=FloatingIndicatorPolicy.label(RunPhase.RUNNING,ExecutionMode.FIXED_DURATION,165,0,0)
        assertEquals(IndicatorLabel(IndicatorMode.MANUAL,"MANUAL TEST","02:45 remaining"),manual)
        assertEquals(IndicatorMode.PAUSED,FloatingIndicatorPolicy.label(RunPhase.PAUSED,ExecutionMode.FIXED_DURATION,165,0,0)?.mode)
    }
    @Test fun bothAutoModesShowCorrectStep() {
        for(mode in listOf(ExecutionMode.RUN_TEST_CASES,ExecutionMode.LOOP_TEST_CASES)) {
            assertEquals(IndicatorLabel(IndicatorMode.AUTO,"AUTO TEST","Step 4 / 12"),
                FloatingIndicatorPolicy.label(RunPhase.RUNNING,mode,0,4,12))
        }
    }
    @Test fun idleAndFinishedHaveNoIndicator() {
        for(phase in listOf(RunPhase.IDLE,RunPhase.FINISHED))
            assertNull(FloatingIndicatorPolicy.label(phase,ExecutionMode.FIXED_DURATION,0,0,0))
    }
    @Test fun clampAndRestorePositions() {
        assertEquals(100,FloatingIndicatorPolicy.coordinate(20,100,1.4f))
        assertEquals(20,FloatingIndicatorPolicy.coordinate(20,100,-.5f))
        assertEquals(60,FloatingIndicatorPolicy.coordinate(20,100,.5f))
        assertEquals(.5f,FloatingIndicatorPolicy.fraction(20,100,60),.001f)
        assertEquals(20,FloatingIndicatorPolicy.coordinate(20,10,.5f))
        assertEquals(20,FloatingIndicatorPolicy.coordinate(20,100,Float.NaN))
    }
}
