package com.sequmio.givlse.runner

import com.sequmio.givlse.model.ExecutionMode
import com.sequmio.givlse.model.RunPhase
import java.util.Locale
import kotlin.math.roundToInt

internal enum class IndicatorMode { AUTO, MANUAL, PAUSED }
internal data class IndicatorLabel(val mode: IndicatorMode, val title: String, val detail: String)

internal object FloatingIndicatorPolicy {
    fun label(phase: RunPhase, mode: ExecutionMode, remaining: Long, step: Int, count: Int): IndicatorLabel? {
        val time = remaining.coerceAtLeast(0L)
        val clock = String.format(Locale.ROOT, "%02d:%02d", time / 60, time % 60)
        if (phase == RunPhase.PAUSED) return IndicatorLabel(IndicatorMode.PAUSED,"PAUSED", "$clock remaining")
        if (phase != RunPhase.RUNNING) return null
        return if (mode == ExecutionMode.FIXED_DURATION)
            IndicatorLabel(IndicatorMode.MANUAL,"MANUAL TEST","$clock remaining")
        else IndicatorLabel(IndicatorMode.AUTO,"AUTO TEST",
            if (count > 0 && step > 0) "Step ${step.coerceAtMost(count)} / $count" else "Preparing test")
    }
    fun coordinate(min: Int, max: Int, fraction: Float): Int {
        val span = (max - min).coerceAtLeast(0)
        val f = if (fraction.isFinite()) fraction.coerceIn(0f,1f) else 0f
        return min + (span * f).roundToInt()
    }
    fun fraction(min: Int,max: Int,value: Int): Float =
        if (max <= min) 0f else ((value - min).toFloat() / (max-min)).coerceIn(0f,1f)
}
