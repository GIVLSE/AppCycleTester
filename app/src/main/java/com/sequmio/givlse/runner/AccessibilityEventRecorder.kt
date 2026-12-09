package com.sequmio.givlse.runner

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import com.sequmio.givlse.data.SmartScenarioSteps
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.sequmio.givlse.model.InstalledApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class RecorderState(
    val recording: Boolean = false,
    val paused: Boolean = false,
    val stepCount: Int = 0,
    val message: String = ""
)

object RecorderRuntime {
    private val stateFlow = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = stateFlow
    fun set(state: RecorderState) { stateFlow.value = state }
}

/**
 * Explicit opt-in UI event recorder using Accessibility overlay.
 * Captures selector/geometry information, not passwords or raw touch streams.
 * Text entry is intentionally saved as a placeholder to prevent accidental
 * collection of typed sensitive values. User must edit before publishing.
 */
class AccessibilityEventRecorder(
    private val service: AccessibilityService,
    private val app: InstalledApp,
    private val gameMode: Boolean = false,
    private val onStopped: (String?) -> String
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val steps = JSONArray()
    private var overlay: LinearLayout? = null
    private var picker: VisualElementPicker? = null
    private var positionTapPending = false
    private var initialGamePick = gameMode
    private fun openInitialGamePick(attempt: Int = 0) {
        if (stopped || !initialGamePick) return
        if (service.rootInActiveWindow?.packageName?.toString() == app.packageName) {
            initialGamePick = false
            pickPosition()
        } else if (attempt < 30) {
            handler.postDelayed({ openInitialGamePick(attempt + 1) }, 200L)
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var paused = false
    private var stopped = false
    private var lastEventAt = 0L
    private var startedAt = 0L
    private var pausedAt = 0L
    private var totalPausedMs = 0L
    private var lastTextResource = ""
    private var labelView: TextView? = null
    private var pauseButton: Button? = null

    fun start(): String? = try {
        showOverlay()
        startedAt = SystemClock.uptimeMillis()
        RecorderRuntime.set(RecorderState(recording = true, message = "Recording " + app.label))
        val intent = Intent.makeMainActivity(ComponentName(app.packageName, app.activityClass))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        service.startActivity(intent)
        if (gameMode) handler.postDelayed({ openInitialGamePick() }, 250L)
        null
    } catch (error: Exception) {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        RecorderRuntime.set(RecorderState(message = "Recorder start failed"))
        error.javaClass.simpleName
    }

    private fun showOverlay() {
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(14, 8, 14, 8)
            setBackgroundColor(Color.rgb(22, 35, 55))
            gravity = Gravity.CENTER_VERTICAL
        }
        val text = TextView(service).apply {
            this.text = "REC ● 0"
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        labelView = text
        val pause = Button(service).apply {
            this.text = "Pause"
            setOnClickListener { togglePause() }
        }
        pauseButton = pause
        val stop = Button(service).apply {
            this.text = "Stop"
            setOnClickListener { stop() }
        }
        root.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        val check = Button(service).apply {
            this.text = "Pick Element"
            isAllCaps = false
            setOnClickListener { pickVerification() }
        }
        val tap = Button(service).apply {
            this.text = if (gameMode) "Pick position" else "Position"
            isAllCaps = false
            setOnClickListener { pickPosition() }
        }
        for (control in if (gameMode) listOf(tap, pause, stop) else listOf(tap, check, pause, stop)) {
            control.minWidth = 0
            control.minimumWidth = 0
            control.setPadding(4, 0, 4, 0)
            control.textSize = 12f
            root.addView(control, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val args = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = 55
        }
        wm.addView(root, args)
        overlay = root
    }

    /** Explicit one-shot position pick; no raw touch monitoring. Replay once while recording. */
    private fun pickPosition() {
        if (stopped || paused || picker != null || positionTapPending || steps.length() >= 50) return
        initialGamePick = false
        val pickedAt = SystemClock.uptimeMillis()
        togglePause()
        overlay?.visibility = android.view.View.GONE
        fun restore() {
            positionTapPending = false
            if (stopped) return
            overlay?.visibility = android.view.View.VISIBLE
            if (paused) togglePause()
            RecorderRuntime.set(RecorderState(recording = true, paused = paused,
                stepCount = steps.length(), message = "Recording " + app.label))
        }
        val session = VisualElementPicker(service, app, false, positionOnly = true, directPosition = gameMode) { element, _ ->
            picker = null
            if (stopped || element == null) { restore(); return@VisualElementPicker }
            positionTapPending = true
            var completed = false
            fun finish(success: Boolean) {
                if (completed) return
                completed = true
                if (!stopped && success && steps.length() < 50) {
                    val step = SmartScenarioSteps.replacePosition(SmartScenarioSteps.newStep(SmartScenarioSteps.TAP_POSITION), element.x, element.y)
                        .put("order", steps.length() + 1)
                        .put("delay_before_ms", if (lastEventAt == 0L) 500L else (pickedAt - lastEventAt).coerceIn(0L, 30_000L))
                    steps.put(step)
                    lastEventAt = pickedAt
                    labelView?.text = "REC ● " + steps.length()
                } else if (!stopped && !success) {
                    android.widget.Toast.makeText(service, "Tap was not delivered to the target app.", android.widget.Toast.LENGTH_SHORT).show()
                }
                restore()
            }
            // Remove picker/recorder overlay before sending the user-selected gesture.
            handler.postDelayed({
                if (stopped || !positionTapPending) { finish(false); return@postDelayed }
                val root = service.rootInActiveWindow
                val metrics = service.resources.displayMetrics
                val x = (element.x * metrics.widthPixels).toFloat()
                val y = (element.y * metrics.heightPixels).toFloat()
                val bounds = Rect()
                root?.getBoundsInScreen(bounds)
                if (root?.packageName?.toString() != app.packageName || !bounds.contains(x.toInt(), y.toInt())) {
                    finish(false); return@postDelayed
                }
                val accepted = runCatching {
                    val path = Path().apply { moveTo(x, y) }
                    val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 90L)).build()
                    service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) { finish(true) }
                        override fun onCancelled(gestureDescription: GestureDescription?) { finish(false) }
                    }, handler)
                }.getOrDefault(false)
                if (!accepted) finish(false)
                else handler.postDelayed({ finish(false) }, 2000L)
            }, 100L)
        }
        picker = session
        if (!session.showSelection()) session.cancel()
    }

    private fun pickVerification() {
        if (gameMode) return
        if (stopped || picker != null || positionTapPending || steps.length() >= 50) return
        val wasPaused = paused
        val pickedAt = SystemClock.uptimeMillis()
        if (!paused) togglePause()
        overlay?.visibility = android.view.View.GONE
        val session = VisualElementPicker(service, app, true) { element, action ->
            picker = null
            if (!stopped) {
                overlay?.visibility = android.view.View.VISIBLE
                if (element != null && action != null && element.hasSelector() && steps.length() < 50) {
                    val params = JSONObject().put("timeout_ms", 5000L)
                    if (action == "ASSERT_TEXT") params.put("expected", element.expectedText)
                    val step = JSONObject().put("order", steps.length() + 1)
                        .put("action", action).put("selector", element.selector())
                        .put("label", element.label).put("params", params)
                        .put("delay_before_ms", if (lastEventAt == 0L) 500L
                            else ((if (wasPaused) pausedAt else pickedAt) - lastEventAt).coerceIn(0L, 30_000L))
                    steps.put(step)
                    // Exclude time spent inspecting the element from replay delays.
                    lastEventAt = if (wasPaused) pausedAt else pickedAt
                    labelView?.text = "REC ● " + steps.length()
                }
                if (!wasPaused && paused) togglePause()
                RecorderRuntime.set(RecorderState(recording = true, paused = paused,
                    stepCount = steps.length(), message = "Recording " + app.label))
            }
        }
        picker = session
        if (!session.showSelection()) {
            session.cancel()
            android.widget.Toast.makeText(service,
                "No accessible elements. Open the target app and try Check again.",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun togglePause() {
        val now = SystemClock.uptimeMillis()
        if (paused) {
            totalPausedMs += now - pausedAt
            if (lastEventAt != 0L) lastEventAt += now - pausedAt
        } else pausedAt = now
        paused = !paused
        pauseButton?.text = if (paused) "Resume" else "Pause"
        RecorderRuntime.set(RecorderState(recording = true, paused = paused,
            stepCount = steps.length(), message = if (paused) "Recorder paused" else "Recording"))
    }

    fun onEvent(event: AccessibilityEvent) {
        if (gameMode) return // Explicit position picks are the only recorded game actions.
        if (stopped || paused || picker != null || positionTapPending || event.packageName?.toString() != app.packageName) return
        if (steps.length() >= 50) { stop(); return }
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            type != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            type != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return
        val now = SystemClock.uptimeMillis()
        val debounce = if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) 700 else 200
        if (now - lastEventAt < debounce) return
        val source = event.source ?: return
        if (source.isPassword) return
        val step = JSONObject()
        val selector = JSONObject()
        val viewId = source.viewIdResourceName.orEmpty()
        val description = if (source.isEditable) "" else source.contentDescription?.toString().orEmpty()
        if (viewId.isNotBlank()) selector.put("view_id", viewId)
        else if (description.isNotBlank() && description.length <= 100)
            selector.put("content_desc", description)
        val bounds = Rect()
        source.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return
        val metrics = service.resources.displayMetrics
        val x = if (metrics.widthPixels > 0)
            (bounds.centerX().toDouble() / metrics.widthPixels).coerceIn(0.0, 1.0)
            else 0.5
        val y = if (metrics.heightPixels > 0)
            (bounds.centerY().toDouble() / metrics.heightPixels).coerceIn(0.0, 1.0)
            else 0.5

        when (type) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                step.put("action", "CLICK")
                    .put("selector", selector)
                    .put("fallback_coords", JSONObject()
                        .put("x_percent", x).put("y_percent", y))
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val down = Build.VERSION.SDK_INT < 28 || event.scrollDeltaY >= 0
                step.put("action", "SWIPE")
                    .put("params", JSONObject()
                        .put("start_x_percent", x)
                        .put("start_y_percent", if (down) 0.75 else 0.25)
                        .put("end_x_percent", x)
                        .put("end_y_percent", if (down) 0.25 else 0.75)
                        .put("duration_ms", 450))
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                // Never capture actual typed characters or password values.
                if (viewId.isBlank() && description.isBlank()) return
                val textKey = viewId.ifBlank { description }
                if (textKey == lastTextResource) return
                lastTextResource = textKey
                step.put("action", "INPUT_TEXT")
                    .put("selector", selector)
                    .put("params", JSONObject()
                        .put("text", "REPLACE_WITH_TEST_TEXT")
                        .put("clear_before", true))
            }
        }
        if (type != AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            val title = description.take(100).ifBlank { viewId.substringAfterLast('/').replace('_', ' ') }
            if (title.isNotBlank()) step.put("label", title.take(100))
        }
        step.put("order", steps.length() + 1)
            .put("delay_before_ms", if (lastEventAt == 0L) 500L
                else (now - lastEventAt).coerceIn(0L, 30_000L))
        steps.put(step)
        lastEventAt = now
        labelView?.text = "REC ● " + steps.length()
        RecorderRuntime.set(RecorderState(recording = true, paused = paused,
            stepCount = steps.length(), message = "Recording " + app.label))
    }

    fun stop() {
        if (stopped) return
        stopped = true
        picker?.cancel(false)
        picker = null
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
        val endedAt = if (paused) pausedAt else SystemClock.uptimeMillis()
        val duration = ((endedAt - startedAt - totalPausedMs + 999L) / 1000L)
            .coerceIn(5L, 7200L).toInt()
        val json = if (steps.length() == 0) null else JSONObject()
            .put("schema_version", 1)
            .put("meta", JSONObject().put("name", "Recorded " + app.label)
                .apply { if (gameMode) put("game_playback", true).put("suite", "FEATURE") })
            .put("target", JSONObject().put("package_name", app.packageName))
            .put("execution", JSONObject().put("total_duration_sec", duration)
                .put("loop_steps", false))
            .put("steps", steps).toString(2)
        val result = onStopped(json)
        RecorderRuntime.set(RecorderState(
            message = result,
            stepCount = steps.length()
        ))
    }
}
