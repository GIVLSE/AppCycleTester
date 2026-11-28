package com.sequmio.givlse

import com.sequmio.givlse.model.TestTarget
import com.sequmio.givlse.model.ExecutionMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualTestLabelTest {
    @Test fun manualModeRetainsExistingDurationAndStoredEnum() {
        val target = TestTarget("example.app","Main","Example",durationSeconds=90)
        assertEquals(ExecutionMode.FIXED_DURATION,target.executionMode)
        assertEquals("Manual Test · 1m 30s",executionLabel(target))
        assertEquals("FIXED_DURATION",target.executionMode.name)
    }
}
