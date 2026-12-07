package com.sequmio.givlse.runner

/** Conservative foreground-only timer. A delayed callback cannot credit an arbitrary gap. */
internal class ManualTestClock(private val requiredMs: Long) {
    private var lastAt: Long? = null
    private var previouslyEligible = false
    private var creditedMs = 0L
    val remainingMs: Long get() = (requiredMs - creditedMs).coerceAtLeast(0L)

    fun interrupt() { previouslyEligible = false; lastAt = null }

    fun sample(now: Long, eligible: Boolean) {
        val previous = lastAt
        if (eligible && previouslyEligible && previous != null) {
            creditedMs = (creditedMs + (now - previous).coerceIn(0L, 500L)).coerceAtMost(requiredMs)
        }
        lastAt = now
        previouslyEligible = eligible
    }
}
