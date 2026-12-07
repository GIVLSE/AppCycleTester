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
            val delta = now - previous
            if (delta in 0L..500L) creditedMs = (creditedMs + delta).coerceAtMost(requiredMs)
        }
        lastAt = now
        previouslyEligible = eligible
    }
}
