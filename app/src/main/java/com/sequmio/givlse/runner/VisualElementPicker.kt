package com.sequmio.givlse.runner

import com.sequmio.givlse.AppLanguage
import com.sequmio.givlse.R

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowInsets
import android.widget.ScrollView
import kotlin.math.roundToInt
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sequmio.givlse.model.InstalledApp
import org.json.JSONObject

/** A single explicitly selected, visible accessibility element; no screenshots or typed values. */
data class PickedElement(
    val viewId: String = "", val text: String = "", val description: String = "",
    val label: String, val x: Double, val y: Double,
    val expectedText: String = "", val enabled: Boolean = false, val editable: Boolean = false
) {
    fun selector() = JSONObject().apply {
        if (viewId.isNotBlank()) put("view_id", viewId)
        if (text.isNotBlank()) put("text", text)
        if (description.isNotBlank()) put("content_desc", description)
    }
    fun hasSelector() = viewId.isNotBlank() || text.isNotBlank() || description.isNotBlank()
    fun canCheckText() = expectedText.isNotBlank() && expectedText.length <= 200
}

/**
 * The overlay consumes the pick gesture rather than sending it to the target.
 * Only the selected element leaves this local, ephemeral tree snapshot.
 * Never read password or editable-field text, and never capture other packages.
 */
internal class VisualElementPicker(
    private val service: AccessibilityService,
    private val app: InstalledApp,
    private val verification: Boolean,
    private val positionOnly: Boolean = false,
    private val directPosition: Boolean = false,
    private val onResult: (PickedElement?, String?) -> Unit
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var window: View? = null
    private var finished = false
    private var anchorX: Int? = null
    private var anchorY: Int? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private data class Candidate(val bounds: Rect, val id: String, val text: String,
        val desc: String, val enabled: Boolean, val editable: Boolean)
    private fun dp(v: Int) = (v * service.resources.displayMetrics.density).toInt()
    @Suppress("DEPRECATION")
    private fun safeBounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val b = Rect(metrics.bounds)
            val inset = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            b.left += inset.left; b.top += inset.top
            b.right -= inset.right; b.bottom -= inset.bottom
            return b
        }
        val m = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return Rect(0, dp(24), m.widthPixels, (m.heightPixels - dp(48)).coerceAtLeast(dp(25)))
    }
    private fun button(label: String, action: () -> Unit) = Button(service).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        minWidth = 0; minimumWidth = 0
        minHeight = dp(44); minimumHeight = dp(44)
        setPadding(dp(7), 0, dp(7), 0)
        setOnClickListener { action() }
    }
    private fun label(value: String) = TextView(service).apply {
        text = value; textSize = 12f; setTextColor(Color.WHITE)
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    private fun panel() = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(Color.rgb(22, 35, 55))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.rgb(65, 102, 125))
        }
        elevation = dp(6).toFloat()
        setPadding(dp(5), dp(3), dp(5), dp(3))
        isClickable = true
    }
    // A dedicated grip consumes only its own drag touches; buttons remain normal clicks.
    private fun grip(move: (Int, Int) -> Unit) = TextView(service).apply {
        text = "⠿"
        textSize = 20f
        setTextColor(Color.rgb(56, 220, 205))
        gravity = Gravity.CENTER
        contentDescription = AppLanguage.activityContext(service).getString(R.string.extra_drag_picker)
        minHeight = dp(44)
        var lastX = 0f
        var lastY = 0f
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.rawX; lastY = e.rawY
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - lastX).roundToInt()
                    val dy = (e.rawY - lastY).roundToInt()
                    lastX = e.rawX; lastY = e.rawY
                    move(dx, dy)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    parent?.requestDisallowInterceptTouchEvent(false)
            }
            true
        }
    }
    private fun moveNavigation(root: View, dx: Int, dy: Int) {
        val p = windowParams ?: return
        if (window !== root || root.width <= 0 || root.height <= 0) return
        val safe = safeBounds()
        p.x = (p.x + dx).coerceIn(safe.left, (safe.right - root.width).coerceAtLeast(safe.left))
        p.y = (p.y + dy).coerceIn(safe.top, (safe.bottom - root.height).coerceAtLeast(safe.top))
        anchorX = p.x; anchorY = p.y
        runCatching { wm.updateViewLayout(root, p) }.onFailure { cancel() }
    }
    private fun attach(view: View, full: Boolean) {
        removeWindow()
        val safe = safeBounds()
        val width = if (full) WindowManager.LayoutParams.MATCH_PARENT else minOf(dp(252), safe.width().coerceAtLeast(1))
        val params = WindowManager.LayoutParams(
            width,
            if (full) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (full) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (!full) {
                x = (anchorX ?: safe.left + dp(8)).coerceIn(safe.left, (safe.right - width).coerceAtLeast(safe.left))
                y = (anchorY ?: safe.top + dp(8)).coerceIn(safe.top, safe.bottom.coerceAtLeast(safe.top))
            }
        }
        wm.addView(view, params)
        window = view
        windowParams = params
        if (!full) {
            view.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r-l != or-ol || b-t != ob-ot) view.post { moveNavigation(view, 0, 0) }
            }
            view.post { moveNavigation(view, 0, 0) }
        }
    }
    private fun removeWindow() {
        window?.let { runCatching { wm.removeView(it) } }
        window = null
        windowParams = null
    }
    fun cancel(notify: Boolean = true) {
        if (finished) return
        finished = true
        removeWindow()
        if (notify) onResult(null, null)
    }
    private fun complete(element: PickedElement, action: String?) {
        if (finished) return
        finished = true
        removeWindow()
        onResult(element, action)
    }
    /** For an editor selection, allow normal navigation until the user presses Pick. */
    fun startNavigation(): String? = try {
        val root = panel()
        val row = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val status = label(if (positionOnly) AppLanguage.activityContext(service).getString(R.string.extra_navigate_drag) else AppLanguage.activityContext(service).getString(R.string.extra_choose_drag))
        root.addView(status)
        row.addView(grip { dx, dy -> moveNavigation(root, dx, dy) }, LinearLayout.LayoutParams(dp(28), dp(44)))
        row.addView(button(if (positionOnly) AppLanguage.activityContext(service).getString(R.string.extra_pick_position) else AppLanguage.activityContext(service).getString(R.string.extra_pick_element)) {
            if (!showSelection() && !finished) status.text = AppLanguage.activityContext(service).getString(R.string.extra_open_retry, app.label)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        row.addView(button(AppLanguage.activityContext(service).getString(R.string.ui_cancel)) { cancel() }, LinearLayout.LayoutParams(dp(68), dp(44)))
        root.addView(row)
        attach(root, false)
        service.startActivity(Intent.makeMainActivity(ComponentName(app.packageName, app.activityClass))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        null
    } catch (e: Exception) {
        cancel(false)
        "Could not open element picker: " + e.javaClass.simpleName
    }
    private fun candidates(): List<Candidate> {
        val root = service.rootInActiveWindow ?: return emptyList()
        if (root.packageName?.toString() != app.packageName) return emptyList()
        val result = mutableListOf<Candidate>()
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Boolean>>()
        queue.addLast(root to false)
        var seen = 0
        while (queue.isNotEmpty() && seen++ < 1000) {
            val (node, inheritedSensitive) = queue.removeFirst()
            val sensitive = inheritedSensitive || node.isPassword
            if (node.packageName?.toString() == app.packageName && !sensitive) {
                val bounds = Rect()
                node.getBoundsInScreen(bounds)
                val id = node.viewIdResourceName.orEmpty().take(200)
                val editable = node.isEditable
                val text = if (editable) "" else node.text?.toString().orEmpty().takeIf { it.length <= 200 }.orEmpty()
                val desc = if (editable) "" else node.contentDescription?.toString().orEmpty().takeIf { it.length <= 200 }.orEmpty()
                if (node.isVisibleToUser && !bounds.isEmpty &&
                    (id.isNotBlank() || text.isNotBlank() || desc.isNotBlank() || node.isClickable))
                    result.add(Candidate(bounds, id, text, desc, node.isEnabled, editable))
                for (i in 0 until node.childCount) node.getChild(i)?.let {
                    queue.addLast(it to sensitive)
                }
            }
        }
        return result
    }
    private fun select(c: Candidate, all: List<Candidate>): PickedElement {
        // Match the existing player: use only a unique identifier, then unique text or description.
        // A duplicate ID must not silently select the first item of a RecyclerView.
        val id = c.id.takeIf { it.isNotBlank() && all.count { n -> n.id == it } == 1 }.orEmpty()
        val text = if (id.isBlank()) c.text.takeIf { it.isNotBlank() &&
            all.count { n -> n.text.equals(it, true) } == 1 }.orEmpty() else ""
        val desc = if (id.isBlank() && text.isBlank()) c.desc.takeIf { it.isNotBlank() &&
            all.count { n -> n.desc.equals(it, true) } == 1 }.orEmpty() else ""
        val metrics = service.resources.displayMetrics
        val title = c.text.ifBlank { c.desc.ifBlank { c.id.substringAfterLast('/').replace('_', ' ') } }
            .ifBlank { "Screen position" }.take(100)
        return PickedElement(id, text, desc, title,
            (c.bounds.centerX().toDouble() / metrics.widthPixels.coerceAtLeast(1)).coerceIn(0.0, 1.0),
            (c.bounds.centerY().toDouble() / metrics.heightPixels.coerceAtLeast(1)).coerceIn(0.0, 1.0),
            c.text, c.enabled, c.editable)
    }
    private fun targetBounds(): Rect? = runCatching {
        val root = service.rootInActiveWindow ?: return@runCatching null
        if (root.packageName?.toString() != app.packageName) return@runCatching null
        Rect().apply { root.getBoundsInScreen(this) }.takeUnless { it.isEmpty }
    }.getOrNull()

    private fun positionAt(rawX: Float, rawY: Float): PickedElement? {
        val bounds = targetBounds() ?: return null
        val metrics = service.resources.displayMetrics
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0 ||
            rawX < 0f || rawY < 0f || rawX >= metrics.widthPixels || rawY >= metrics.heightPixels ||
            !bounds.contains(rawX.toInt(), rawY.toInt())) return null
        return PickedElement(label = "Screen position", x = rawX.toDouble() / metrics.widthPixels,
            y = rawY.toDouble() / metrics.heightPixels)
    }

    fun showSelection(): Boolean {
        if (finished) return false
        val all = if (positionOnly) emptyList() else runCatching { candidates() }.getOrDefault(emptyList())
        if (positionOnly) { if (targetBounds() == null) return false }
        else if (all.isEmpty()) return false
        return try {
            val frame = FrameLayout(service)
            val controls = panel()
            val placement = FrameLayout.LayoutParams(minOf(dp(272), safeBounds().width().coerceAtLeast(1)), -2, Gravity.TOP or Gravity.LEFT)
            fun moveControls(dx: Int, dy: Int) {
                if (frame.width <= 0 || frame.height <= 0) return
                val loc = IntArray(2); frame.getLocationOnScreen(loc)
                val safe = safeBounds()
                val left = (safe.left - loc[0]).coerceIn(0, frame.width)
                val top = (safe.top - loc[1]).coerceIn(0, frame.height)
                val right = (safe.right - loc[0]).coerceIn(left, frame.width)
                val bottom = (safe.bottom - loc[1]).coerceIn(top, frame.height)
                val width = minOf(dp(272), (right - left).coerceAtLeast(1))
                val x = ((anchorX ?: loc[0] + left + dp(8)) - loc[0] + dx)
                    .coerceIn(left, (right - width).coerceAtLeast(left))
                val y = ((anchorY ?: loc[1] + top + dp(8)) - loc[1] + dy)
                    .coerceIn(top, (bottom - controls.height).coerceAtLeast(top))
                anchorX = x + loc[0]; anchorY = y + loc[1]
                if (placement.leftMargin != x || placement.topMargin != y || placement.width != width) {
                    placement.leftMargin = x; placement.topMargin = y; placement.width = width
                    controls.layoutParams = placement
                }
            }
            var picked: PickedElement? = null
            var highlight: Rect? = null
            lateinit var options: LinearLayout
            val canvas = object : View(service) {
                private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(c: Canvas) {
                    c.drawColor(Color.argb(20, 0, 0, 0))
                    val rect = highlight ?: return
                    val loc = IntArray(2); getLocationOnScreen(loc)
                    val local = Rect(rect).apply { offset(-loc[0], -loc[1]) }
                    paint.color = Color.rgb(56, 220, 205)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = dp(3).toFloat()
                    if (positionOnly) {
                        c.drawCircle(local.exactCenterX(), local.exactCenterY(), dp(14).toFloat(), paint)
                        c.drawLine(local.centerX() - dp(20).toFloat(), local.exactCenterY(), local.centerX() + dp(20).toFloat(), local.exactCenterY(), paint)
                        c.drawLine(local.exactCenterX(), local.centerY() - dp(20).toFloat(), local.exactCenterX(), local.centerY() + dp(20).toFloat(), paint)
                    } else c.drawRect(local, paint)
                }
                override fun onTouchEvent(e: MotionEvent): Boolean {
                    if (e.action == MotionEvent.ACTION_UP) {
                        if (positionOnly && directPosition) {
                            positionAt(e.rawX, e.rawY)?.let { complete(it, null) }
                            return true
                        }
                        val candidate = all.filter { it.bounds.contains(e.rawX.toInt(), e.rawY.toInt()) }
                            .minByOrNull { it.bounds.width().toLong() * it.bounds.height() }
                        picked = if (positionOnly) positionAt(e.rawX, e.rawY) else candidate?.let { select(it, all) }
                        highlight = if (positionOnly) picked?.let {
                            Rect(e.rawX.toInt() - 1, e.rawY.toInt() - 1, e.rawX.toInt() + 1, e.rawY.toInt() + 1)
                        } else candidate?.bounds
                        invalidate()
                        options.removeAllViews()
                        options.visibility = View.VISIBLE
                        (options.parent as? View)?.visibility = View.VISIBLE
                        val element = picked
                        options.addView(label(if (element == null) {
                            if (positionOnly) AppLanguage.activityContext(service).getString(R.string.extra_point_inside, app.label) else AppLanguage.activityContext(service).getString(R.string.extra_no_element)
                        } else if (positionOnly) AppLanguage.activityContext(service).getString(R.string.extra_selected_position, (element.x * 100).toInt(), (element.y * 100).toInt())
                        else AppLanguage.activityContext(service).getString(R.string.extra_selected_value, element.label)))
                        if (element != null) {
                            if (verification) {
                                if (!element.hasSelector()) {
                                    options.addView(label(AppLanguage.activityContext(service).getString(R.string.extra_no_unique_selector)))
                                } else {
                                    options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_element_visible)) { complete(element, "ASSERT_EXISTS") })
                                    if (element.canCheckText()) options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_text_equals, element.expectedText.take(45))) {
                                        complete(element, "ASSERT_TEXT")
                                    })
                                    options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_element_enabled)) { complete(element, "ASSERT_ENABLED") })
                                    options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_marker_visible)) { complete(element, "ASSERT_SCREEN") })
                                }
                            } else if (positionOnly) options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_use_position)) {
                                val metrics = service.resources.displayMetrics
                                val checked = positionAt((element.x * metrics.widthPixels).toFloat(), (element.y * metrics.heightPixels).toFloat())
                                if (checked == null) cancel() else complete(element, null)
                            }) else options.addView(button(AppLanguage.activityContext(service).getString(R.string.extra_use_element)) { complete(element, null) })
                        }
                        controls.post { moveControls(0, 0) }
                    }
                    return true
                }
            }
            frame.addView(canvas, FrameLayout.LayoutParams(-1, -1))
            val row = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(grip { dx, dy -> moveControls(dx, dy) }, LinearLayout.LayoutParams(dp(28), dp(44)))
            row.addView(label(if (positionOnly) AppLanguage.activityContext(service).getString(R.string.extra_tap_point) else AppLanguage.activityContext(service).getString(R.string.extra_tap_element)), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(button(AppLanguage.activityContext(service).getString(R.string.ui_cancel)) { cancel() }, LinearLayout.LayoutParams(dp(68), dp(44)))
            controls.addView(row)
            options = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
            // Bound expanded verification controls in landscape; the grip and Cancel stay visible.
            val scroll = object : ScrollView(service) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val cap = (safeBounds().height() - dp(64)).coerceAtLeast(dp(48))
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(cap, View.MeasureSpec.AT_MOST))
                }
            }.apply {
                visibility = View.GONE
                addView(options, FrameLayout.LayoutParams(-1, -2))
            }
            controls.addView(scroll, LinearLayout.LayoutParams(-1, -2))
            frame.addView(controls, placement)
            val reclamp = View.OnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r-l != or-ol || b-t != ob-ot) controls.post { moveControls(0, 0) }
            }
            frame.addOnLayoutChangeListener(reclamp)
            controls.addOnLayoutChangeListener(reclamp)
            attach(frame, true)
            controls.post { moveControls(0, 0) }
            true
        } catch (_: Exception) { cancel(); false }
    }
}
