package com.sequmio.givlse.data

import org.junit.Assert.*
import org.junit.Test

class UpdateNoticePolicyTest {
    @Test fun onlyNewerBuildsAreShown() {
        assertFalse(UpdateNoticePolicy.shouldShow(53, 53, 0, 0, 100L))
        assertFalse(UpdateNoticePolicy.shouldShow(53, 52, 0, 0, 100L))
        assertTrue(UpdateNoticePolicy.shouldShow(53, 54, 0, 0, 100L))
    }

    @Test fun snoozeExpiresAndDoesNotHideNewerBuild() {
        val at = 1000L
        assertFalse(UpdateNoticePolicy.shouldShow(53, 54, 54, at, at + UpdateNoticePolicy.SNOOZE_MS - 1))
        assertTrue(UpdateNoticePolicy.shouldShow(53, 54, 54, at, at + UpdateNoticePolicy.SNOOZE_MS))
        assertTrue(UpdateNoticePolicy.shouldShow(53, 55, 54, at, at + 1))
        assertTrue(UpdateNoticePolicy.shouldShow(53, 54, 54, at, at - 1))
    }

    @Test fun checkIsThrottled() {
        assertTrue(UpdateNoticePolicy.shouldCheck(0, -1))
        assertFalse(UpdateNoticePolicy.shouldCheck(100, 100))
        assertTrue(UpdateNoticePolicy.shouldCheck(100 + UpdateNoticePolicy.CHECK_INTERVAL_MS, 100))
    }
}
