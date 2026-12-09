package com.sequmio.givlse.runner

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.sequmio.givlse.isSequmioAccessibilityEnabled
import kotlinx.coroutines.flow.StateFlow
import android.view.accessibility.AccessibilityEvent
import com.sequmio.givlse.data.RunReportStore
import com.sequmio.givlse.data.ScenarioCodec
import com.sequmio.givlse.data.ScenarioSpec
import com.sequmio.givlse.data.MyAppDraftStore
import com.sequmio.givlse.model.InstalledApp
import com.sequmio.givlse.MainActivity
import com.sequmio.givlse.data.SettingsStore
import com.sequmio.givlse.model.RunEvent
import com.sequmio.givlse.model.RunPhase
import com.sequmio.givlse.model.RunSnapshot
import com.sequmio.givlse.model.TestPlan
import com.sequmio.givlse.model.TestTarget
import com.sequmio.givlse.model.ExecutionMode
import com.sequmio.givlse.model.ExecutionPolicy
import com.sequmio.givlse.model.RunStatus

/**
 * V0.4 foreground app runner. No UI-content reading, gesture injection, or
 * automatic acceptance of other apps' permission dialogs.
 */
class CycleAccessibilityService : AccessibilityService() {
    companion object {
        private val registry = ServiceConnectionRegistry<CycleAccessibilityService>()
        val connection: StateFlow<CycleAccessibilityService?> = registry.connection
        val instance: CycleAccessibilityService? get() = registry.current

        /** Activity resume / explicit Retry: verify a known service with the framework.
         * Never start or bind an AccessibilityService ourselves.
         */
        fun refreshConnection(): Boolean {
            val candidate = registry.current ?: return false
            if (candidate.hasSystemConnection()) return true
            registry.detach(candidate)
            Log.w("SequmioRunner", "Known Runner connection is no longer available")
            candidate.publishConnectionState()
            return false
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val store by lazy { SettingsStore(this) }
    private val reports by lazy { RunReportStore(this) }
    private val indicator by lazy { FloatingTestIndicator(this, store) }
    private var indicatorSuppressed = false
    private var indicatorPlayerToken: Any? = null
    private var plan: TestPlan? = null
    private var phase = RunPhase.IDLE
    private var index = 0
    private var retries = 0
    private var completedCycles = 0
    private var elapsedMs = 0L
    private var appElapsedMs = 0L
    private var recordedAppSeconds = 0L
    private var lastTickMs = 0L
    private var requestedLaunchAt = 0L
    private var launchConfirmed = false
    private var otherWindowAt = 0L
    private var otherWindowPackage = ""
    private var success: Boolean? = null
    private var terminalStatus: String? = null
    private var events: List<RunEvent> = emptyList()
    private var lastMessage = ""
    private var receiverRegistered = false
    private var scenarioPlayer: ScenarioPlayer? = null
    private var scenarioFailed = false
    private var scenarioQueue: List<ScenarioSpec> = emptyList()
    private var scenarioPosition = 0
    private var scenarioCompletedCount = 0
    private var scenarioStartedAt = 0L
    private var scenarioDeadline = 0L
    private var scenarioIteration = 1
    private var runGeneration = 0
    private var resultPresented = false
    private val returnObservation = ResultReturnObservation()
    private var completionResults: RunCompletionAccumulator? = null
    private var lastCheckpointSecond = -1L
    private var destroying = false
    private var destroyed = false

    private fun hasSystemConnection(): Boolean = !destroyed && runCatching {
        isSequmioAccessibilityEnabled(this) && serviceInfo != null
    }.getOrDefault(false)

    private fun publishConnectionState() {
        val snapshot = RunnerRuntime.state.value
        RunnerRuntime.publish(snapshot.copy(accessibilityReady = instance != null))
    }

    /** Framework callbacks are the only authority for registering a live service. */
    private fun registerConnection(from: String, authoritative: Boolean): Boolean {
        if (destroyed) return false
        // A queued event from an old service must not displace a newer binding.
        if (!authoritative && instance != null && instance !== this) return false
        if (!hasSystemConnection()) return false
        val fresh = registry.attach(this)
        destroying = false
        if (fresh) {
            Log.i("SequmioRunner", "Runner connected via " + from +
                " pid=" + android.os.Process.myPid())
            publishConnectionState()
        }
        return true
    }
    private val scenarioTimeout = Runnable {
        if (phase == RunPhase.RUNNING && scenarioPlayer != null) {
            val now = SystemClock.elapsedRealtime()
            if (now >= scenarioDeadline) failScenario("Scenario timeout exceeded", "TIMEOUT")
        }
    }
    private var recorder: AccessibilityEventRecorder? = null
    private var elementPicker: VisualElementPicker? = null

    fun cancelElementPicker(notify: Boolean = false) {
        val session = elementPicker
        elementPicker = null
        session?.cancel(notify)
    }

    fun startElementPicker(target: InstalledApp, positionOnly: Boolean = false, onSelected: (PickedElement?) -> Unit): String? {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (instance !== this || !hasSystemConnection()) return "Runner service is disconnected"
        if (!store.accessConsentGiven()) return "Review and accept the updated Accessibility disclosure"
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED || recorder != null)
            return "Stop the running test or recording first"
        if (elementPicker != null) return "Element picker is already open"
        val session = VisualElementPicker(this, target, false, positionOnly) { picked, _ ->
            elementPicker = null
            onSelected(picked)
            if (!destroying && !destroyed) runCatching {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
        elementPicker = session
        val error = session.startNavigation()
        if (error != null) elementPicker = null
        return error
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                indicator.hide()
                if (phase == RunPhase.RUNNING)
                    finish("Screen switched off or locked during an active test", RunStatus.BLOCKED)
            }
        }
    }
    private val ticker = object : Runnable {
        override fun run() {
            try { tick() } catch (e: Exception) {
                Log.e("SequmioRunner", "Runner tick failed", e)
                finish("Runner error: " + e.javaClass.simpleName, RunStatus.BLOCKED)
            }
            if (phase == RunPhase.RUNNING) handler.postDelayed(this, 500L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val fresh = instance !== this
        // onServiceConnected is called only after Android initializes the connection.
        // A later real event can recover a transient null serviceInfo on some OEMs.
        if (registerConnection("onServiceConnected", authoritative = true)) {
            if (fresh && phase == RunPhase.IDLE) reports.recoverInterrupted()
            publish()
        } else {
            Log.w("SequmioRunner", "onServiceConnected received; waiting for framework connection")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || destroyed) return
        // Repair a lost in-process reference only when Android delivers an actual
        // event AND the live framework connection can be verified.
        if (instance !== this) {
            if (!registerConnection("onAccessibilityEvent", authoritative = false)) return
            if (phase == RunPhase.IDLE) reports.recoverInterrupted()
        }
        if (destroying) return
        try {
            recorder?.onEvent(event)
            handleRunEvent(event)
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) refreshIndicator()
            if (phase == RunPhase.FINISHED &&
                (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) &&
                event.packageName?.toString() == packageName) {
                observeOwnResultWindow()
            }
        } catch (e: Exception) {
            // An exception in an event callback must not crash the accessibility
            // process and leave an enabled-but-unbound system service.
            Log.e("SequmioRunner", "Accessibility event handling failed", e)
            runCatching { cancelElementPicker(notify = true) }
            runCatching { recorder?.stop() }
            if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
                runCatching { finish("Accessibility event handling failed", RunStatus.BLOCKED) }
        }
    }

    private fun handleRunEvent(event: AccessibilityEvent) {
        if (phase != RunPhase.RUNNING ||
            event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val expected = plan?.targets?.getOrNull(index)?.packageName ?: return
        val foreground = event.packageName?.toString() ?: return
        // Our non-focusable accessibility overlay may emit its own window events.
        // Do not treat these as an interruption if the active root is still the target.
        if (foreground == packageName && expected != packageName &&
            rootInActiveWindow?.packageName?.toString() == expected) return
        if (foreground == expected) {
            otherWindowAt = 0L
            otherWindowPackage = ""
            if (!launchConfirmed) {
                launchConfirmed = true
                reports.confirmed(index)
                addEvent("Foreground confirmed: " + expected)
                startScenarioIfNeeded()
            }
        } else if (foreground != otherWindowPackage) {
            scenarioPlayer?.foregroundLost()
            otherWindowAt = SystemClock.elapsedRealtime()
            otherWindowPackage = foreground
            if (RunRecoveryPolicy.isPermissionDialog(foreground)) {
                addEvent("System permission window detected: waiting for user action")
            }
        }
    }

    override fun onInterrupt() {
        indicator.hide()
        runCatching { cancelElementPicker(notify = true) }
            runCatching { recorder?.stop() }
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
            finish("Accessibility service interrupted", RunStatus.BLOCKED)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        destroying = true
        indicator.hide()
        Log.w("SequmioRunner", "Accessibility service unbound pid=" + android.os.Process.myPid())
        try {
            runCatching { cancelElementPicker(notify = true) }
            runCatching { recorder?.stop() }
            if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
                finish("Accessibility service disconnected", RunStatus.BLOCKED)
        } finally {
            if (registry.detach(this)) publishConnectionState()
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        destroying = true
        destroyed = true
        indicator.hide()
        Log.w("SequmioRunner", "Accessibility service destroyed pid=" + android.os.Process.myPid())
        try {
            runCatching { cancelElementPicker(notify = true) }
            runCatching { recorder?.stop() }
            if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
                finish("Accessibility service stopped", RunStatus.BLOCKED)
        } finally {
            handler.removeCallbacksAndMessages(null)
            scenarioPlayer?.stop()
            scenarioPlayer = null
            runCatching { unregisterScreenReceiver() }
            if (registry.detach(this)) publishConnectionState()
            super.onDestroy()
        }
    }

    /**
     * A local recorder starts only on explicit user request from My App.
     * It cannot run concurrently with the timed runner or target other packages.
     */
    fun startRecording(target: InstalledApp, ownerUid: String? = null): String? {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (instance !== this || !hasSystemConnection()) return "Runner service is disconnected"
        if (!store.accessConsentGiven()) return "Review and accept the updated Accessibility disclosure"
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
            return "Stop the running test before recording"
        if (recorder != null || elementPicker != null) return "Recorder or element picker is already active"
        val draftStore = MyAppDraftStore(this, ownerUid)
        val draft = draftStore.loadPackage(target.packageName)
            ?: return "Save your My App package name before recording"
        if (target.packageName != draft.packageName)
            return "Save your My App package name before recording"
        val instance = AccessibilityEventRecorder(this, target,
            gameMode = draft.appType == com.sequmio.givlse.data.AppType.GAME) { json ->
            recorder = null
            val result = when {
                json == null -> "No UI actions recorded in the app."
                else -> runCatching {
                    val current = requireNotNull(draftStore.loadPackage(target.packageName)) { "Original draft no longer exists." }
                    require(current.packageName == target.packageName) { "App package changed during recording." }
                    val existing = ScenarioCodec.split(current.scenarioJson)
                    require(existing.size < 12) { "Maximum 12 test cases reached." }
                    val named = org.json.JSONObject(json)
                    named.getJSONObject("meta").put("name", "Test Case " + (existing.size + 1))
                        .put("case_id", ScenarioCodec.newCaseId())
                    val combined = ScenarioCodec.compose(existing + named.toString())
                    require(combined.length <= 48000) { "Test cases exceed the 48 KB limit." }
                    draftStore.saveForPackage(current.copy(scenarioJson = combined))
                    "Test case created successfully."
                }.getOrElse { "Test case not created: " + (it.message ?: "Unable to save") }
            }
            // Show the resulting scenario in My App after the user stops recording.
            val back = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            runCatching { startActivity(back) }
            result
        }
        recorder = instance
        val error = instance.start()
        if (error != null) recorder = null
        return error
    }

    fun start(newPlan: TestPlan): String? {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (!store.accessConsentGiven()) return "Review the Accessibility disclosure first"
        if (reports.finalizing) return "Saving the previous test report. Try again shortly."
        if (reports.pendingManualReviews().isNotEmpty()) return "Submit pending manual test verdicts first."
        if (newPlan.targets.any { it.origin == "community" }) {
            val uid = com.sequmio.givlse.data.QaLocalAccount.uid(this)
            if (uid == null || newPlan.targets.any { it.origin == "community" && it.ownerUid != uid } ||
                !com.sequmio.givlse.data.CloudUploadPrefs(this).enabledFor(uid))
                return "Sign in and enable QA Reports to run community tests."
        }
        if (instance !== this || !hasSystemConnection()) return "Runner service is disconnected"
        if (recorder != null || elementPicker != null) return "Finish recording or element selection first"
        newPlan.validate()?.let { return it }
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
            return "Stop the current test first"
        if (!RunnerForegroundService.start(this))
            return "Android refused the foreground test service. Open Sequmio and retry."

        indicator.reset()
        indicatorSuppressed = false
        indicatorPlayerToken = null
        RunnerRuntime.clearCompletion()
        completionResults = RunCompletionAccumulator(newPlan.targets)
        plan = newPlan.copy(targets = newPlan.targets.toList())
        phase = RunPhase.RUNNING
        index = 0
        retries = 0
        completedCycles = 0
        elapsedMs = 0L
        appElapsedMs = 0L
        recordedAppSeconds = 0L
        lastTickMs = SystemClock.elapsedRealtime()
        lastCheckpointSecond = -1L
        runGeneration++
        resultPresented = false
        returnObservation.reset()
        success = null
        terminalStatus = null
        runCatching { getSystemService(NotificationManager::class.java).cancel(411) }
        events = emptyList()
        lastMessage = ""
        reports.begin(newPlan)
        registerScreenReceiver()
        addEvent("Start: " + newPlan.targets.size + " apps, mode " + newPlan.repeatMode.name)
        if (!launchWithFallback()) return "Could not open the selected applications"
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000L)
        publish()
        return null
    }

    fun pause() {
        if (phase != RunPhase.RUNNING) return
        // Pausing a UI action mid-flight can duplicate input on resume.
        if (plan?.targets?.getOrNull(index)?.executionMode != ExecutionMode.FIXED_DURATION) return
        accumulateTime()
        checkpoint()
        scenarioPlayer?.stop()
        scenarioPlayer = null
        phase = RunPhase.PAUSED
        handler.removeCallbacks(ticker)
        addEvent("Paused by user")
        publish()
    }

    fun resume() {
        if (phase != RunPhase.PAUSED) return
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (!power.isInteractive) {
            finish("Device screen is off; unlock before resuming", RunStatus.BLOCKED)
            return
        }
        phase = RunPhase.RUNNING
        lastTickMs = SystemClock.elapsedRealtime()
        addEvent("Resumed")
        val target = plan?.targets?.getOrNull(index)
        if (target == null) {
            finish("No current app to resume", RunStatus.BLOCKED)
            return
        }
        if (!launch(target)) retryCurrent("Could not relaunch after pause")
        if (phase == RunPhase.RUNNING) {
            handler.removeCallbacks(ticker)
            handler.postDelayed(ticker, 1000L)
        }
        publish()
    }

    fun stop() {
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
            finish("Stopped by user", RunStatus.CANCELLED)
    }

    fun abort(reason: String) {
        if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED) finish(reason, RunStatus.BLOCKED)
    }

    private fun tick() {
        if (phase != RunPhase.RUNNING) return
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!power.isInteractive || keyguard.isKeyguardLocked) {
            finish("Screen off or locked, foreground test cannot continue", RunStatus.BLOCKED)
            return
        }
        accumulateTime()
        val p = plan ?: return
        if (p.maxDurationMinutes > 0 && elapsedMs >= p.maxDurationMinutes * 60_000L) {
            finish("Overall time limit reached", RunStatus.BLOCKED)
            return
        }
        val target = p.targets[index]
        val now = SystemClock.elapsedRealtime()
        // A launch can reuse an existing activity without a new window event.
        val foreground = rootInActiveWindow?.packageName?.toString()
        if (foreground == target.packageName) {
            otherWindowAt = 0L
            otherWindowPackage = ""
            if (!launchConfirmed) {
                launchConfirmed = true
                reports.confirmed(index)
                startScenarioIfNeeded()
                return
            }
        } else if (launchConfirmed && foreground != null && foreground != otherWindowPackage) {
            scenarioPlayer?.foregroundLost()
            otherWindowAt = now
            otherWindowPackage = foreground
        }
        if (!launchConfirmed && otherWindowAt > 0L &&
            RunRecoveryPolicy.isPermissionDialog(otherWindowPackage)) {
            if (now - otherWindowAt >= RunRecoveryPolicy.PERMISSION_DIALOG_TIMEOUT_MS)
                retryCurrent("Permission dialog prevented initial window confirmation")
        } else if (!launchConfirmed &&
            now - requestedLaunchAt >= RunRecoveryPolicy.WINDOW_CONFIRM_TIMEOUT_MS) {
            retryCurrent("Window not confirmed within 8 seconds")
        } else if (launchConfirmed && otherWindowAt > 0L &&
            now - otherWindowAt >= RunRecoveryPolicy.interruptionTimeout(otherWindowPackage)) {
            retryCurrent(
                if (RunRecoveryPolicy.isPermissionDialog(otherWindowPackage))
                    "Permission dialog was not handled by user"
                else "Unexpected foreground app " + otherWindowPackage
            )
        } else if (target.executionMode == ExecutionMode.FIXED_DURATION &&
            launchConfirmed && appElapsedMs >= target.durationSeconds * 1000L) {
            recordTargetOutcome(index, "PASS", "")
            addEvent("Completed foreground time for " + target.label)
            advanceToNext()
        }
        if (phase == RunPhase.RUNNING) {
            val second = elapsedMs / 1000L
            if (second - lastCheckpointSecond >= 5L) {
                lastCheckpointSecond = second
                checkpoint()
            }
            publish()
        }
    }

    private fun accumulateTime() {
        val now = SystemClock.elapsedRealtime()
        if (phase == RunPhase.RUNNING) {
            val delta = (now - lastTickMs).coerceAtLeast(0L)
            elapsedMs += delta
            if (launchConfirmed && otherWindowAt == 0L) appElapsedMs += delta
        }
        lastTickMs = now
    }

    private fun checkpoint() {
        val seconds = appElapsedMs / 1000L
        if (seconds > recordedAppSeconds) {
            reports.foregroundSeconds(index, seconds - recordedAppSeconds)
            recordedAppSeconds = seconds
        }
        reports.progress(elapsedMs / 1000L, completedCycles)
    }

    private fun advanceToNext() {
        accumulateTime()
        checkpoint()
        val p = plan ?: return
        handler.removeCallbacks(scenarioTimeout)
        scenarioPlayer?.stop()
        scenarioPlayer = null
        scenarioQueue = emptyList()
        scenarioCompletedCount = 0
        scenarioPosition = 0
        scenarioDeadline = 0L
        val next = RunPolicy.next(index, p.targets.size, completedCycles,
            p.repeatMode, p.repeatCount)
        completedCycles = next.completedCycles
        if (next.index == null) {
            finish("All planned cycles processed", RunStatus.FINISHED)
            return
        }
        index = next.index
        retries = 0
        appElapsedMs = 0L
        recordedAppSeconds = 0L
        launchWithFallback()
    }

    /** Finite fallback across the plan if a package has been uninstalled. */
    private fun launchWithFallback(): Boolean {
        val p = plan ?: return false
        var inspected = 0
        while (inspected < p.targets.size && phase == RunPhase.RUNNING) {
            val target = p.targets[index]
            retries = 0
            if (launch(target)) return true
            while (RunRecoveryPolicy.canRetry(retries)) {
                retries++
                reports.retry(index)
                addEvent("Retry " + retries + " for " + target.label)
                if (launch(target)) return true
            }
            reports.failure(index)
            recordTargetOutcome(index, "BLOCKED", "Could not launch application")
            addEvent("BLOCKED: could not launch " + target.label)
            inspected++
            val next = RunPolicy.next(index, p.targets.size, completedCycles,
                p.repeatMode, p.repeatCount)
            completedCycles = next.completedCycles
            if (next.index == null) {
                finish("All planned cycles processed", RunStatus.FINISHED)
                return false
            }
            index = next.index
            appElapsedMs = 0L
            recordedAppSeconds = 0L
        }
        if (phase == RunPhase.RUNNING) finish("No test target could launch; remaining cycles cannot proceed", RunStatus.BLOCKED)
        return false
    }

    private fun retryCurrent(reason: String) {
        val target = plan?.targets?.getOrNull(index) ?: return
        if (scenarioPlayer != null || scenarioQueue.isNotEmpty()) {
            failScenario(reason, "BLOCKED")
            return
        }
        if (RunRecoveryPolicy.canRetry(retries)) {
            retries++
            reports.retry(index)
            addEvent("Recovery " + retries + "/" + RunRecoveryPolicy.MAX_RETRIES +
                " for " + target.label + ": " + reason)
            if (!launch(target)) retryCurrent("Relaunch failed")
        } else {
            reports.failure(index)
            recordTargetOutcome(index, "BLOCKED", reason)
            addEvent("BLOCKED: " + target.label + " after recovery attempts: " + reason)
            advanceToNext()
        }
    }

    private fun launch(target: TestTarget): Boolean = try {
        indicator.hide()
        indicatorSuppressed = false
        indicatorPlayerToken = null
        scenarioPlayer?.stop()
        scenarioPlayer = null
        scenarioFailed = false
        scenarioQueue = emptyList()
        scenarioPosition = 0
        scenarioCompletedCount = 0
        scenarioIteration = 1
        scenarioDeadline = 0L
        handler.removeCallbacks(scenarioTimeout)
        val intent = Intent.makeMainActivity(ComponentName(target.packageName, target.activityClass))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startActivity(intent)
        requestedLaunchAt = SystemClock.elapsedRealtime()
        launchConfirmed = false
        otherWindowAt = 0L
        otherWindowPackage = ""
        reports.launch(index)
        addEvent("Launch " + target.label + " (" + (index + 1) + "/" + (plan?.targets?.size ?: 0) + ")")
        true
    } catch (error: Exception) {
        addEvent("Launch failed " + target.label + ": " + error.javaClass.simpleName)
        false
    }

    private fun recordTargetOutcome(index: Int, status: String, reason: String) {
        completionResults?.record(index, status, reason)
        reports.targetOutcome(index, status, reason)
    }

    private fun finish(reason: String, status: RunStatus) {
        if (phase != RunPhase.RUNNING && phase != RunPhase.PAUSED) return
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(scenarioTimeout)
        val outcome = status.name
        val interruptedCaseStatus = if (status == RunStatus.CANCELLED) "STOPPED" else "BLOCKED"
        if (phase == RunPhase.RUNNING) accumulateTime()
        // Terminal phase set before callbacks to make finalization idempotent.
        phase = RunPhase.FINISHED
        indicator.hide()
        indicatorSuppressed = false
        indicatorPlayerToken = null
        terminalStatus = outcome
        // This flag represents orchestration completion, never assertion success.
        success = status == RunStatus.FINISHED
        lastMessage = reason
        val generation = runGeneration
        try {
            scenarioPlayer?.interrupt(interruptedCaseStatus, reason)
            if (scenarioPlayer != null) {
                reports.scenarioEnded(index, interruptedCaseStatus, reason,
                    SystemClock.elapsedRealtime() - scenarioStartedAt)
                recordUnstartedCases(reason)
            }
            checkpoint()
            // Do not overwrite a successfully completed target with a different target's failure.
            if (status != RunStatus.FINISHED)
                recordTargetOutcome(index, interruptedCaseStatus, reason)
            addEvent(reason)
        } catch (e: Exception) {
            Log.e("SequmioRunner", "Finalization metadata failed", e)
            terminalStatus = "BLOCKED"
            success = false
            lastMessage = "Runner finalization error: " + e.javaClass.simpleName
            completionResults?.record(index, "BLOCKED", lastMessage)
        } finally {
            scenarioPlayer?.stop()
            scenarioPlayer = null
            runCatching { unregisterScreenReceiver() }
            val finalStatus = terminalStatus ?: "BLOCKED"
            val finalReason = lastMessage
            reports.finish(finalStatus, finalReason, elapsedMs / 1000L, completedCycles) { saved ->
                if (!saved) handler.post {
                    if (runGeneration == generation && phase == RunPhase.FINISHED) {
                        lastMessage = finalReason + " · Local report could not be saved completely"
                        publish()
                        Log.e("SequmioRunner", "Final report persistence failed")
                    }
                }
            }
            publish()
            completionResults?.let { results ->
                RunnerRuntime.showCompletion(results.finish(finalStatus, finalReason,
                    elapsedMs / 1000L, completedCycles))
            }
            completionResults = null
            try {
                presentRunResult(finalReason, finalStatus)
            } catch (e: Exception) {
                Log.e("SequmioRunner", "Result presentation failed", e)
            } finally {
                runCatching { RunnerForegroundService.stop(this) }
            }
        }
    }

    /** Return promptly; durable report writing continues on the ordered IO worker. */
    private fun presentRunResult(reason: String, status: String) {
        val automaticReturnToken = SystemClock.elapsedRealtime().coerceAtLeast(1L)
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_SHOW_RUN_RESULT)
            .putExtra(MainActivity.EXTRA_AUTOMATIC_RETURN, automaticReturnToken)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP)
        // Notification is also a fallback when Android/OEM background launch is restricted.
        runCatching {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.areNotificationsEnabled()) {
                val channel = "sequmio_run_results_high_v2"
                manager.createNotificationChannel(NotificationChannel(
                    channel, "Sequmio test results", NotificationManager.IMPORTANCE_HIGH
                ))
                val manualIntent = Intent(intent).apply {
                    removeExtra(MainActivity.EXTRA_AUTOMATIC_RETURN)
                    putExtra(MainActivity.EXTRA_MANUAL_RETURN, automaticReturnToken)
                }
                val open = PendingIntent.getActivity(this, 411, manualIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                manager.notify(411, Notification.Builder(this, channel)
                    .setSmallIcon(android.R.drawable.ic_menu_info_details)
                    .setContentTitle("Run " + status.lowercase(java.util.Locale.ROOT))
                    .setContentText("Tap to view test results")
                    .setStyle(Notification.BigTextStyle().bigText(reason + " · Tap to view results"))
                    .addAction(Notification.Action.Builder(
                        android.R.drawable.ic_menu_info_details, "View results", open).build())
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build())
            } else Log.w("SequmioRunner", "Result notifications disabled by Android")
        }.onFailure { Log.e("SequmioRunner", "Result notification failed", it) }
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val keyguard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (!destroying && power.isInteractive && !keyguard.isKeyguardLocked) {
            returnObservation.begin(automaticReturnToken)
            Log.i("SequmioRunner", "Requesting return to Sequmio")
            runCatching { startActivity(intent) }
                .onFailure { Log.e("SequmioRunner", "Return request failed", it) }
            val generation = runGeneration
            handler.postDelayed({
                if (phase == RunPhase.FINISHED && runGeneration == generation &&
                    !resultPresented && rootInActiveWindow?.packageName?.toString() != packageName &&
                    power.isInteractive && !keyguard.isKeyguardLocked) {
                    Log.w("SequmioRunner", "Return not observed; retry once")
                    runCatching { startActivity(intent) }
                        .onFailure { Log.e("SequmioRunner", "Return retry failed", it) }
                }
            }, 1000L)
            // Check independent application-window evidence even when the result
            // dialog owns focus and the Activity callback has not fired.
            handler.postDelayed({
                if (phase == RunPhase.FINISHED && runGeneration == generation &&
                    !destroying && !destroyed) observeOwnResultWindow()
            }, 2000L)
            handler.postDelayed({
                if (phase == RunPhase.FINISHED && runGeneration == generation &&
                    !destroying && !destroyed) {
                    observeOwnResultWindow()
                    val foreground = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                    val review = returnObservation.deadline(
                        screenAvailable = power.isInteractive && !keyguard.isKeyguardLocked,
                        ownForeground = foreground?.let { it == packageName }
                    )
                    review?.let {
                        store.setResultReturnNeedsReview(it)
                        Log.i("SequmioRunner", "Automatic return observation at deadline: review=" + it)
                    }
                    Log.i("SequmioRunner", "Return deadline: foreground=" + foreground + " review=" + review)
                }
            }, 7000L)
        }
    }

    private fun observeOwnResultWindow() {
        val ownWindow = runCatching {
            windows.any { window ->
                window.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION &&
                    (window.isActive || window.isFocused) &&
                    window.root?.packageName?.toString() == packageName
            }
        }.getOrDefault(false)
        if (ownWindow) returnObservation.foregroundObserved()?.let {
            store.setResultReturnNeedsReview(it)
            Log.i("SequmioRunner", "Own result window observed: review=" + it)
        }
    }

    fun acknowledgeResultVisible(returnToken: Long = 0L, manualToken: Long = 0L,
        focused: Boolean = true): Boolean {
        if (phase != RunPhase.FINISHED) return false
        // Return classification is independent of the one-shot haptic feedback.
        returnObservation.visible(returnToken, manualToken)?.let {
            store.setResultReturnNeedsReview(it)
            Log.i("SequmioRunner", "Result activity confirmed: review=" + it)
        }
        // Preserve the existing one-shot haptic acknowledgement on focus.
        if (!focused || resultPresented) return false
        resultPresented = true
        Log.i("SequmioRunner", "Result activity visible")
        return true
    }

    private fun registerScreenReceiver() {
        if (!receiverRegistered) {
            registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            receiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver)
            receiverRegistered = false
        }
    }

    private fun startScenarioIfNeeded() {
        val target = plan?.targets?.getOrNull(index) ?: return
        if (target.executionMode == ExecutionMode.FIXED_DURATION) return
        val raw = target.scenarioJson ?: run {
            failScenario("No scenario configured", "BLOCKED")
            return
        }
        scenarioQueue = runCatching {
            ScenarioCodec.selectCases(raw, target.packageName, target.selectedCaseKeys)
        }.getOrElse { error ->
            failScenario("Invalid scenario or changed test case selection; review Test Plan", "BLOCKED")
            return
        }
        scenarioPosition = 0
        scenarioCompletedCount = 0
        startNextScenario()
    }

    private fun startNextScenario() {
        val target = plan?.targets?.getOrNull(index) ?: return
        val spec = scenarioQueue.getOrNull(scenarioPosition) ?: return
        val targetPackage = target.packageName
        val timeout = spec.timeoutSeconds(target.scenarioTimeoutSeconds)
        if (!reports.scenarioStarted(index, spec, completedCycles + 1, scenarioIteration, timeout)) {
            finish("Local report capacity reached; start a new plan", RunStatus.BLOCKED)
            return
        }
        scenarioStartedAt = SystemClock.elapsedRealtime()
        scenarioDeadline = scenarioStartedAt + timeout * 1000L
        handler.removeCallbacks(scenarioTimeout)
        handler.postDelayed(scenarioTimeout, timeout * 1000L)
        val indicatorToken = Any()
        indicatorPlayerToken = indicatorToken
        indicatorSuppressed = false
        val player = ScenarioPlayer(
            service = this, handler = handler, scenario = spec,
            onStepStarted = { refreshIndicator() },
            onGestureState = { active ->
                if (indicatorPlayerToken !== indicatorToken || phase != RunPhase.RUNNING) false
                else {
                    indicatorSuppressed = active
                    if (active) indicator.hide() else { refreshIndicator(); false }
                }
            },
            mayRun = {
                phase == RunPhase.RUNNING && launchConfirmed && otherWindowAt == 0L &&
                    SystemClock.elapsedRealtime() < scenarioDeadline &&
                    rootInActiveWindow?.packageName?.toString() == targetPackage &&
                    plan?.targets?.getOrNull(index)?.packageName == targetPackage
            },
            onStep = { event -> addEvent(event) },
            onFailure = { error -> failScenario(error, "FAIL") },
            onError = { error -> failScenario(error, "BLOCKED") },
            onResult = { result -> reports.step(index, result) },
            onFailureEvidence = { step, done ->
                val playerAtFailure = scenarioPlayer
                val generation = runGeneration
                val uid = reports.evidenceUid()
                val key = reports.evidenceKey(index)
                if (uid == null || key == null || target.origin !in listOf("community", "owner") ||
                    target.ownerUid != uid || !com.sequmio.givlse.data.EvidenceStore(this).enabled(uid) ||
                    android.os.Build.VERSION.SDK_INT < 34) done()
                else {
                    handler.removeCallbacks(scenarioTimeout)
                    indicatorSuppressed = true
                    indicator.hide()
                    com.sequmio.givlse.runner.FailureEvidenceCapture.request(this, handler, uid,
                        key, targetPackage, spec.name, step,
                        stillCurrent = {
                            phase == RunPhase.RUNNING && runGeneration == generation &&
                                scenarioPlayer === playerAtFailure
                        }) {
                        if (phase == RunPhase.RUNNING && runGeneration == generation &&
                            scenarioPlayer === playerAtFailure) {
                            indicatorSuppressed = false
                            done()
                        }
                    }
                }
            },
            singlePass = true,
            onCompleted = { completed ->
                if (SystemClock.elapsedRealtime() >= scenarioDeadline) {
                    failScenario("Scenario timeout exceeded", "TIMEOUT")
                } else {
                    handler.removeCallbacks(scenarioTimeout)
                    reports.scenarioEnded(index, "PASS", if (completed.isManual)
                        "Manual foreground duration fulfilled; functionality not automatically verified" else if (completed.gamePlayback)
                        "Game playback completed; tester verdict required" else "",
                        SystemClock.elapsedRealtime() - scenarioStartedAt)
                    scenarioCompletedCount++
                    addEvent((if (completed.isManual) "Manual duration completed: " else if (completed.gamePlayback) "Game playback completed: " else "Scenario PASS: ") + completed.name + " v" + completed.version)
                    scenarioPlayer?.stop()
                    scenarioPlayer = null
                    accumulateTime()
                    if (scenarioPosition + 1 < scenarioQueue.size &&
                        (target.executionMode != ExecutionMode.LOOP_TEST_CASES ||
                            appElapsedMs < target.durationSeconds * 1000L)) {
                        scenarioPosition++
                        startNextScenario()
                    } else if (ExecutionPolicy.repeat(target.executionMode, appElapsedMs, target.durationSeconds)) {
                        scenarioPosition = 0
                        scenarioIteration++
                        startNextScenario()
                    } else {
                        if (!scenarioFailed) recordTargetOutcome(index, "PASS", "")
                        advanceToNext()
                    }
                }
            }
        )
        scenarioPlayer = player
        addEvent("Executing " + (if (spec.isManual) "MANUAL TEST" else spec.suite) + ": " + spec.name +
            " (v" + spec.version + ", timeout " + timeout + "s)")
        player.start()
    }

    private fun failScenario(error: String, status: String) {
        if (phase != RunPhase.RUNNING) return
        handler.removeCallbacks(scenarioTimeout)
        scenarioPlayer?.interrupt(status, error)
        reports.scenarioEnded(index, status, error,
            if (scenarioStartedAt > 0) SystemClock.elapsedRealtime() - scenarioStartedAt else 0L)
        scenarioPlayer = null
        scenarioFailed = true
        reports.failure(index)
        recordTargetOutcome(index, status, error)
        addEvent(status + ": " + error)
        // Continue independent selected cases if the target is still available.
        // A local test error does not prevent scheduling subsequent applications.
        val target = plan?.targets?.getOrNull(index)
        if (status in listOf("FAIL", "TIMEOUT", "BLOCKED") &&
            target?.executionMode == ExecutionMode.RUN_TEST_CASES &&
            scenarioPosition + 1 < scenarioQueue.size &&
            rootInActiveWindow?.packageName?.toString() == target.packageName) {
            scenarioPosition++
            startNextScenario()
        } else {
            recordUnstartedCases(error)
            advanceToNext()
        }
    }

    private fun recordUnstartedCases(reason: String) {
        val target = plan?.targets?.getOrNull(index) ?: return
        for (position in scenarioPosition + 1 until scenarioQueue.size) {
            val spec = scenarioQueue[position]
            if (!reports.scenarioStarted(index, spec, completedCycles + 1, scenarioIteration,
                    spec.timeoutSeconds(target.scenarioTimeoutSeconds))) break
            reports.scenarioEnded(index, "NOT_EXECUTED", reason, 0L)
        }
    }

    private fun addEvent(message: String) {
        val event = RunEvent(System.currentTimeMillis(), message)
        events = (events + event).takeLast(60)
        lastMessage = message
        reports.event(message, event)
        publish()
    }

    fun refreshFloatingIndicator() { refreshIndicator() }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshIndicator()
    }

    /** Indicator is presentation only. Any platform overlay failure must not fail the run. */
    private fun refreshIndicator() {
        runCatching {
            val target = plan?.targets?.getOrNull(index)
            if (destroying || destroyed || indicatorSuppressed || !store.floatingIndicatorEnabled() ||
                !launchConfirmed || target == null ||
                phase !in listOf(RunPhase.RUNNING, RunPhase.PAUSED) ||
                !getSystemService(PowerManager::class.java).isInteractive ||
                getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                rootInActiveWindow?.packageName?.toString() != target.packageName) {
                indicator.hide()
                return
            }
            val player = scenarioPlayer
            val remaining = ((target.durationSeconds * 1000L - appElapsedMs).coerceAtLeast(0L) + 999L) / 1000L
            val manualRemaining = player?.manualRemainingSeconds
            val label = FloatingIndicatorPolicy.label(phase,
                if (manualRemaining != null) ExecutionMode.FIXED_DURATION else target.executionMode,
                manualRemaining ?: remaining,
                player?.currentStepNumber ?: 0, player?.stepCount ?: 0)
            if (label == null) indicator.hide() else indicator.render(label)
        }.onFailure {
            indicator.hide()
            Log.w("SequmioIndicator", "Indicator unavailable: " + it.javaClass.simpleName)
        }
    }

    private fun publish() {
        refreshIndicator()
        val target = plan?.targets?.getOrNull(index)
        val previous = RunnerRuntime.state.value
        if (phase == RunPhase.IDLE && previous.phase == RunPhase.FINISHED) {
            RunnerRuntime.publish(previous.copy(accessibilityReady = instance != null))
            return
        }
        RunnerRuntime.publish(RunSnapshot(
            phase = phase,
            accessibilityReady = instance != null,
            activeApp = if (phase == RunPhase.RUNNING || phase == RunPhase.PAUSED)
                target?.label else null,
            currentIndex = index,
            completedCycles = completedCycles,
            elapsedSeconds = elapsedMs / 1000L,
            remainingSeconds = if (target != null && (phase == RunPhase.RUNNING ||
                    phase == RunPhase.PAUSED))
                scenarioPlayer?.manualRemainingSeconds ?: ((if (target.executionMode == ExecutionMode.RUN_TEST_CASES)
                    (scenarioDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                else (target.durationSeconds * 1000L - appElapsedMs).coerceAtLeast(0L)) + 999L) / 1000L
                else 0L,
            message = lastMessage,
            success = success,
            events = events,
            terminalStatus = terminalStatus
        ))
    }
}
