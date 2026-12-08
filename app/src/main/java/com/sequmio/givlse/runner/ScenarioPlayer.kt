package com.sequmio.givlse.runner

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.sequmio.givlse.data.ConditionalSteps
import com.sequmio.givlse.data.ScenarioSpec
import com.sequmio.givlse.data.ScenarioCodec
import com.sequmio.givlse.data.ScenarioStep
import com.sequmio.givlse.data.StepExecutionResult
import com.sequmio.givlse.data.StepOutcome

/**
 * Deterministic, bounded, on-device scenario player.
 * Only runs within the exact foreground target package selected by the tester.
 * No external code or global scripts. Optional local failure evidence is separately consented.
 */
class ScenarioPlayer(
    private val service: AccessibilityService,
    private val handler: Handler,
    private val scenario: ScenarioSpec,
    private val mayRun: () -> Boolean,
    private val onStep: (String) -> Unit,
    private val onFailure: (String) -> Unit,
    private val onError: (String) -> Unit = onFailure,
    private val onResult: (StepExecutionResult) -> Unit = {},
    private val onFailureEvidence: (Int, () -> Unit) -> Unit = { _, done -> done() },
    private val singlePass: Boolean = false,
    private val onCompleted: (ScenarioSpec) -> Unit = {},
    private val onStepStarted: () -> Unit = {},
    private val onGestureState: (Boolean) -> Boolean = { false }
) {
    var completedPasses: Int = 0
        private set
    var stopped: Boolean = false
        private set
    private var current = 0
    val stepCount: Int get() = scenario.steps.size
    val currentStepNumber: Int get() = if (stepCount == 0) 0 else (current + 1).coerceAtMost(stepCount)
    private var stepStartedAt = 0L
    private var pending: Runnable? = null
    private val manualClock = ManualTestClock(scenario.totalDurationSec * 1000L)
    val manualRemainingSeconds: Long? get() = if (scenario.isManual) (manualClock.remainingMs + 999L) / 1000L else null
    fun foregroundLost() { manualClock.interrupt() }

    /** Terminal interruption; never replay a partially executed gesture. */
    fun interrupt(status: String, reason: String) {
        if (stopped) return
        stop()
        for (i in current until scenario.steps.size) {
            val step = scenario.steps[i]
            val active = i == current && stepStartedAt != 0L
            onResult(StepExecutionResult(scenario.name, scenario.suite, scenario.version,
                i + 1, step.action, if (active) status else "NOT_EXECUTED",
                if (active) (SystemClock.elapsedRealtime() - stepStartedAt).coerceAtLeast(0) else 0L,
                reason.take(220), System.currentTimeMillis(),
                StepOutcome.expected(step.action),
                if (active) "Interrupted before verification" else "Not executed",
                status))
        }
    }

    fun start() { safely { advance() } }

    private fun safely(action: () -> Unit) {
        if (stopped) return
        try {
            action()
        } catch (e: Exception) {
            android.util.Log.e("SequmioRunner", "Scenario callback failed", e)
            onError("Scenario execution error: " + e.javaClass.simpleName)
        }
    }

    fun stop() {
        stopped = true
        pending?.let { handler.removeCallbacks(it) }
        pending = null
    }

    private fun later(ms: Long, action: () -> Unit) {
        if (stopped) return
        val runnable = Runnable {
            pending = null
            safely(action)
        }
        pending = runnable
        handler.postDelayed(runnable, ms.coerceIn(0L, 30_000L))
    }

    private fun advance() {
        if (stopped) return
        if (current >= scenario.steps.size) {
            completedPasses++
            onStep("Scenario pass " + completedPasses + " completed")
            onCompleted(scenario)
            if (singlePass || !scenario.loopSteps) return
            current = 0
        }
        if (!mayRun()) {
            later(300) { advance() }
            return
        }
        val step = scenario.steps[current]
        later(step.delayBeforeMs) {
            execute(step)
        }
    }

    private fun execute(step: ScenarioStep) {
        if (stopped) return
        if (!mayRun()) { later(250) { execute(step) }; return }
        if (stepStartedAt == 0L) {
            stepStartedAt = SystemClock.elapsedRealtime()
            onStepStarted()
        }
        when (step.action) {
            in ConditionalSteps.actions -> evaluateCondition(step)
            ScenarioCodec.MANUAL_TEST -> pollManual(step)
            "WAIT" -> later(step.params.optLong("duration_ms", 500)) { complete(step) }
            "SYSTEM_BACK" -> {
                if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                    complete(step)
                else fail(step, "Android did not perform Back")
            }
            "ASSERT_EXISTS", "ASSERT_SCREEN" -> {
                if (findNode(step) != null) complete(step)
                else retryMissing(step, "Expected screen element was not visible")
            }
            "ASSERT_NOT_EXISTS" -> {
                if (!isCorrectForeground()) {
                    retryMissing(step, "Target application is not foreground")
                } else if (findNode(step) == null) complete(step)
                else retryMissing(step, "Element is still visible")
            }
            "ASSERT_TEXT" -> {
                val node = findNode(step)
                val expected = step.params.optString("expected")
                val found = node?.text?.toString()
                val caseInsensitive = step.params.optBoolean("ignore_case", false)
                if (found != null && found.equals(expected, ignoreCase = caseInsensitive))
                    complete(step)
                else retryMissing(step, "Text assertion did not match expected value")
            }
            "ASSERT_ENABLED" -> {
                val node = findNode(step)
                if (node?.isEnabled == true) complete(step)
                else retryMissing(step, "Expected element not enabled")
            }
            "CLICK" -> {
                val node = findNode(step)
                if (node == null && step.selector != null &&
                    SystemClock.elapsedRealtime() - stepStartedAt < 2500L) {
                    later(250) { execute(step) }
                    return
                }
                var clickable = node
                var depth = 0
                while (clickable != null && !clickable.isClickable && depth++ < 8)
                    clickable = clickable.parent
                if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
                    complete(step)
                } else if (step.fallback != null) {
                    val x = step.fallback.optDouble("x_percent", Double.NaN)
                    val y = step.fallback.optDouble("y_percent", Double.NaN)
                    gesture(x, y, x, y, 90L,
                        onSuccess = { complete(step) },
                        onFail = { fail(step, "Tap gesture rejected by Android or outside target window") },
                        positionOnly = step.params.optBoolean("position_only"))
                } else retryMissing(step, "Click target not found or not clickable")
            }
            "SWIPE" -> {
                val p = step.params
                gesture(
                    p.optDouble("start_x_percent"), p.optDouble("start_y_percent"),
                    p.optDouble("end_x_percent"), p.optDouble("end_y_percent"),
                    p.optLong("duration_ms", 450L).coerceIn(100L, 3000L),
                    onSuccess = { complete(step) },
                    onFail = { fail(step, "Swipe gesture rejected by Android") }
                )
            }
            ScenarioCodec.COPY_TO_CLIPBOARD -> {
                if (!isCorrectForeground()) {
                    retryMissing(step, "Target application is not foreground")
                    return
                }
                val value = step.params.optString("text")
                if (!ScenarioCodec.validClipboardText(value)) {
                    fail(step, "Invalid clipboard test value")
                    return
                }
                // Write only the explicitly configured value. Never read existing clipboard
                // data, include the value in a report, or attempt to bypass Android restrictions.
                val copied = runCatching {
                    val clipboard = requireNotNull(service.getSystemService(ClipboardManager::class.java))
                    clipboard.setPrimaryClip(ClipData.newPlainText("Sequmio test data", value))
                }.isSuccess
                if (copied) complete(step, "Clipboard write requested; verify paste/import")
                else fail(step, "Android refused clipboard copy")
            }
            "INPUT_TEXT" -> {
                val node = findNode(step)
                if (node == null) {
                    retryMissing(step, "Editable UI element missing")
                    return
                }
                if (node.isPassword) {
                    fail(step, "Password fields cannot be targeted")
                    return
                }
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        step.params.optString("text"))
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) complete(step)
                else fail(step, "Android refused text input")
            }
            else -> fail(step, "Unsupported UI action")
        }
    }

    /** Null means an unavailable/incomplete UI snapshot, never a negative match. */
    private fun probeCondition(step: ScenarioStep): Boolean? {
        val root = service.rootInActiveWindow ?: return null
        if (root.packageName?.toString() != scenario.packageName) return null
        val selector = step.selector ?: return null
        val id = selector.optString("view_id")
        val text = selector.optString("text")
        val desc = selector.optString("content_desc")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var seen = 0
        var incomplete = false
        while (queue.isNotEmpty() && seen++ < 1000) {
            val node = queue.removeFirst()
            if (!node.isPassword && node.isVisibleToUser &&
                node.packageName?.toString() == scenario.packageName &&
                ((id.isNotBlank() && node.viewIdResourceName == id) ||
                    (text.isNotBlank() && node.text?.toString()?.equals(text, true) == true) ||
                    (desc.isNotBlank() && node.contentDescription?.toString()?.equals(desc, true) == true))) return true
            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child == null) incomplete = true else queue.addLast(child)
            }
        }
        return if (incomplete || queue.isNotEmpty()) null else false
    }

    private fun evaluateCondition(step: ScenarioStep) {
        val present = probeCondition(step)
        if (present != true && SystemClock.elapsedRealtime() - stepStartedAt <
            ScenarioCodec.assertionTimeoutMs(step.params)) {
            later(250) { execute(step) }
            return
        }
        if (present == null || !mayRun()) {
            fail(step, "Condition could not inspect target UI")
            return
        }
        val condition = if (step.action == "IF_EXISTS") present else !present
        val target = ConditionalSteps.outcome(scenario.steps, current, condition)
        val result = if (condition) "TRUE" else "FALSE"
        if (target == null) {
            val failedIndex = current + 1
            val message = "Condition $result; configured branch fails test"
            record(step, "FAIL", message)
            onStep("Step $failedIndex: $message")
            current++
            stepStartedAt = 0L
            interrupt("FAIL", "Not executed after configured condition failure")
            onFailureEvidence(failedIndex) { onFailure(message) }
            return
        }
        val origin = current + 1
        val destination = if (target == scenario.steps.size) "end" else "step ${target + 1}"
        val message = "Condition $result; continue to $destination"
        record(step, "PASS", message, message)
        onStep("Step $origin: $message")
        current++
        stepStartedAt = 0L
        while (current < target) {
            val skipped = "Skipped by condition at step $origin"
            record(scenario.steps[current], "SKIPPED", skipped, skipped, "CONDITION_SKIPPED")
            onStep("Step ${current + 1}: $skipped")
            current++
        }
        advance()
    }

    private fun isCorrectForeground(): Boolean =
        service.rootInActiveWindow?.packageName?.toString() == scenario.packageName

    private fun findNode(step: ScenarioStep): AccessibilityNodeInfo? {
        val root = service.rootInActiveWindow ?: return null
        // Prevent actions against a system dialog, another app or the device launcher.
        if (root.packageName?.toString() != scenario.packageName) return null
        val s = step.selector ?: return null
        val resourceId = s.optString("view_id")
        if (resourceId.isNotBlank()) {
            val matches = runCatching { root.findAccessibilityNodeInfosByViewId(resourceId) }
                .getOrNull()
            if (!matches.isNullOrEmpty()) return matches.firstOrNull { it.isVisibleToUser }
        }
        val text = s.optString("text")
        val description = s.optString("content_desc")
        if (text.isBlank() && description.isBlank()) return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 1000) {
            val node = queue.removeFirst()
            if (node.isVisibleToUser && (
                    text.isNotBlank() && node.text?.toString()?.equals(text, true) == true ||
                    description.isNotBlank() &&
                    node.contentDescription?.toString()?.equals(description, true) == true
                )) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return null
    }

    private fun gesture(
        startX: Double, startY: Double, endX: Double, endY: Double, duration: Long,
        onSuccess: () -> Unit, onFail: () -> Unit, positionOnly: Boolean = false
    ) {
        if (!mayRun()) { onFail(); return }
        val metrics = service.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val path = Path().apply {
            moveTo((startX * metrics.widthPixels).toFloat(),
                (startY * metrics.heightPixels).toFloat())
            lineTo((endX * metrics.widthPixels).toFloat(),
                (endY * metrics.heightPixels).toFloat())
        }
        val builder = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
        // Remove the overlay before injected touches; let the window/input update
        // settle when it was visible. Recheck foreground before sending the gesture.
        val overlayWasVisible = onGestureState(true)
        fun dispatch() {
            if (stopped) return
            if (!mayRun()) { onGestureState(false); onFail(); return }
            if (positionOnly) {
                val root = service.rootInActiveWindow
                val bounds = Rect()
                root?.getBoundsInScreen(bounds)
                val now = service.resources.displayMetrics
                if (root?.packageName?.toString() != scenario.packageName ||
                    now.widthPixels != width || now.heightPixels != height ||
                    !bounds.contains((startX * width).toInt(), (startY * height).toInt())) {
                    onGestureState(false); onFail(); return
                }
            }
            val accepted = try {
                service.dispatchGesture(builder.build(),
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            onGestureState(false)
                            safely(onSuccess)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            onGestureState(false)
                            safely(onFail)
                        }
                    }, handler)
            } catch (e: Exception) {
                onGestureState(false)
                throw e
            }
            if (!accepted) { onGestureState(false); onFail() }
        }
        if (overlayWasVisible) later(60L) { dispatch() } else dispatch()
    }

    private fun retryMissing(step: ScenarioStep, message: String) {
        val timeout = if (step.action in ScenarioCodec.assertionActions)
            ScenarioCodec.assertionTimeoutMs(step.params) else 5000L
        if (SystemClock.elapsedRealtime() - stepStartedAt < timeout) {
            later(250) { execute(step) }
        } else {
            fail(step, message)
        }
    }

    private fun pollManual(step: ScenarioStep) {
        if (stopped) return
        manualClock.sample(SystemClock.elapsedRealtime(), mayRun() && isCorrectForeground())
        if (manualClock.remainingMs == 0L) {
            record(step, "PASS", "Manual foreground duration fulfilled; functionality not automatically verified",
                "Required foreground time completed; no automated UI verdict")
            onStep("Manual test duration completed: " + scenario.name)
            current++
            stepStartedAt = 0L
            advance()
        } else later(250L) { pollManual(step) }
    }

    private fun complete(step: ScenarioStep, message: String = "Verified") {
        if (stopped) return
        record(step, "PASS", message)
        onStep("Step " + (current + 1) + ": " + step.action + " PASS")
        current++
        stepStartedAt = 0L
        advance()
    }

    private fun fail(step: ScenarioStep, message: String) {
        if (stopped) return
        if (step.optional) {
            record(step, "SKIPPED", message)
            onStep("Optional step " + (current + 1) + " skipped: " + message)
            current++
            stepStartedAt = 0L
            advance()
        } else {
            // A failed assertion is a product verdict. An action which could not
            // be executed is an automation error, not proof of a product defect.
            val verdict = if (step.action in ScenarioCodec.assertionActions &&
                isCorrectForeground() && service.rootInActiveWindow != null) "FAIL" else "BLOCKED"
            record(step, verdict, message)
            val failedIndex = current + 1
            current++
            stepStartedAt = 0L
            interrupt(verdict, "Not executed after required step did not complete")
            val detail = "Step " + failedIndex + " " + step.action + " " + verdict + ": " + message
            if (verdict == "FAIL") onFailureEvidence(failedIndex) { onFailure(detail) } else onError(detail)
        }
    }

    private fun record(step: ScenarioStep, status: String, message: String,
        actual: String? = null, code: String? = null) {
        onResult(StepExecutionResult(
            scenarioName = scenario.name,
            suite = scenario.suite,
            scenarioVersion = scenario.version,
            stepIndex = current + 1,
            action = step.action,
            status = status,
            durationMs = if (step.action == ScenarioCodec.MANUAL_TEST)
                scenario.totalDurationSec * 1000L - manualClock.remainingMs
                else if (stepStartedAt == 0L) 0L else
                    (SystemClock.elapsedRealtime() - stepStartedAt).coerceAtLeast(0),
            message = message.take(220),
            at = System.currentTimeMillis(),
            expectedResult = StepOutcome.expected(step.action),
            actualResult = actual ?: if (status == "PASS") StepOutcome.passed(step.action) else message.take(220),
            errorCode = code ?: if (status == "PASS") "" else if (status == "FAIL" && (step.action.startsWith("ASSERT_") || step.action in ConditionalSteps.actions))
                "ASSERTION_NOT_MET" else "ACTION_NOT_COMPLETED"
        ))
    }
}
