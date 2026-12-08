package com.sequmio.givlse.data

/** No polling. A newer eligible Play build can bypass a previous build's snooze. */
internal object UpdateNoticePolicy {
    const val CHECK_INTERVAL_MS = 15 * 60 * 1000L
    const val SNOOZE_MS = 24 * 60 * 60 * 1000L

    fun shouldCheck(now: Long, lastCheck: Long): Boolean =
        lastCheck < 0L || now < lastCheck || now - lastCheck >= CHECK_INTERVAL_MS

    fun shouldShow(installed: Int, available: Int, snoozedVersion: Int,
        snoozedAt: Long, now: Long): Boolean =
        available > installed && (available != snoozedVersion ||
            snoozedAt <= 0L || now < snoozedAt || now - snoozedAt >= SNOOZE_MS)
}
