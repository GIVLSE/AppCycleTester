package com.sequmio.givlse

import org.junit.Assert.*
import org.junit.Test

class QaReportConsentPolicyTest {
    @Test fun newSignedInAccountIsPromptedWhenIdle() {
        assertTrue(QaReportConsentPolicy.shouldPrompt(true, false, false, true))
    }
    @Test fun existingChoiceIsNeverOverridden() {
        assertFalse(QaReportConsentPolicy.shouldPrompt(true, true, false, true))
    }
    @Test fun guestIsNotPrompted() {
        assertFalse(QaReportConsentPolicy.shouldPrompt(false, false, false, true))
    }
    @Test fun busyScreenDefersPrompt() {
        assertFalse(QaReportConsentPolicy.shouldPrompt(true, false, false, false))
    }
    @Test fun sameSessionDoesNotRepeatPrompt() {
        assertFalse(QaReportConsentPolicy.shouldPrompt(true, false, true, true))
    }
}
