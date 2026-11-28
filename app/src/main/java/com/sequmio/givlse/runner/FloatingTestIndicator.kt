package com.sequmio.givlse.runner

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.sequmio.givlse.data.SettingsStore
import kotlin.math.roundToInt

/** Small, non-focusable accessibility overlay. Never covers the entire display. */
internal class FloatingTestIndicator(private val service: AccessibilityService, private val store: SettingsStore) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: LinearLayout? = null
    private var title: TextView? = null
    private var detail: TextView? = null
    private var grip: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var label: IndicatorLabel? = null
    private var bounds: Rect? = null
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var disabledForRun = false
    private fun dp(v: Int) = (v * service.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

    @Suppress("DEPRECATION")
    private fun safeBounds(): Rect {
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.currentWindowMetrics
            val b = Rect(metrics.bounds)
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            b.left += insets.left; b.top += insets.top
            b.right -= insets.right; b.bottom -= insets.bottom
            return b
        }
        val m=DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return Rect(0,dp(24),m.widthPixels,(m.heightPixels-dp(48)).coerceAtLeast(dp(25)))
    }

    private fun text(size: Float, bold: Boolean = false) = TextView(service).apply {
        textSize = size
        setTextColor(Color.WHITE)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        includeFontPadding = false
        ellipsize = android.text.TextUtils.TruncateAt.END
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun create(): LinearLayout {
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9),dp(5),dp(8),dp(5))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            isFocusable = false
            elevation = dp(6).toFloat()
        }
        grip = text(19f,true).apply {
            text = "⠿"
            gravity = Gravity.CENTER
        }
        row.addView(grip,LinearLayout.LayoutParams(dp(17),-1))
        val column = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6),0,0,0)
        }
        title = text(12f,true)
        detail = text(10f).apply { setTextColor(0xffb9c2d8.toInt()) }
        column.addView(title,LinearLayout.LayoutParams(-1,-2))
        column.addView(detail,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(3) })
        row.addView(column,LinearLayout.LayoutParams(0,-1,1f))
        row.setOnTouchListener { _,event -> drag(event) }
        return row
    }

    private fun drag(event: MotionEvent): Boolean {
        val p=params ?: return false
        val row=view ?: return false
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging=true
                downX=event.rawX;downY=event.rawY;startX=p.x;startY=p.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if(!dragging) return true
                val b=bounds ?: return true
                p.x=(startX+(event.rawX-downX).roundToInt()).coerceIn(b.left,(b.right-p.width).coerceAtLeast(b.left))
                p.y=(startY+(event.rawY-downY).roundToInt()).coerceIn(b.top,(b.bottom-p.height).coerceAtLeast(b.top))
                runCatching { wm.updateViewLayout(row,p) }.onFailure { hide() }
                return true
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                savePosition()
                dragging=false
                return true
            }
        }
        return true
    }
    private fun savePosition() {
        val p=params ?: return
        val b=bounds ?: return
        store.setFloatingIndicatorPosition(
            FloatingIndicatorPolicy.fraction(b.left,b.right-p.width,p.x),
            FloatingIndicatorPolicy.fraction(b.top,b.bottom-p.height,p.y))
    }

    private fun style(row: LinearLayout, value: IndicatorLabel) {
        val accent=when(value.mode) {
            IndicatorMode.AUTO -> 0xff54e2d4.toInt()
            IndicatorMode.MANUAL -> 0xffbda1ff.toInt()
            IndicatorMode.PAUSED -> 0xffffd166.toInt()
        }
        val edge=when(value.mode) {
            IndicatorMode.AUTO -> 0xff69d9ce.toInt()
            IndicatorMode.MANUAL -> 0xffb88fff.toInt()
            IndicatorMode.PAUSED -> 0xffe6b957.toInt()
        }
        row.background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xf20b202b.toInt(),0xf21e1734.toInt())).apply {
            cornerRadius=dp(13).toFloat()
            setStroke(dp(1),edge)
        }
        grip?.setTextColor(accent)
        title?.setTextColor(accent)
    }

    fun render(value: IndicatorLabel) {
        if(disabledForRun) return
        try {
            val safe=safeBounds()
            val width=minOf(dp(148),safe.width())
            val height=minOf(dp(50),safe.height())
            if(width<dp(104) || height<dp(40)) { hide(); return }
            val existing=view
            val row=existing ?: create()
            val p=params ?: WindowManager.LayoutParams(width,height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT).apply {
                    gravity=Gravity.TOP or Gravity.LEFT
                    title="Sequmio test indicator"
                }
            val oldBounds=bounds
            val changed=oldBounds!=safe || p.width!=width || p.height!=height
            if(existing==null || changed) {
                if(dragging) { savePosition(); dragging=false }
                p.width=width;p.height=height
                val (x,y)=store.floatingIndicatorPosition()
                p.x=FloatingIndicatorPolicy.coordinate(safe.left,safe.right-width,x)
                p.y=FloatingIndicatorPolicy.coordinate(safe.top,safe.bottom-height,y)
                bounds=Rect(safe)
            }
            if(existing==null || label?.mode!=value.mode) style(row,value)
            if(label?.title!=value.title || existing==null) title?.text=value.title
            if(label?.detail!=value.detail || existing==null) detail?.text=value.detail
            label=value
            if(existing==null) {
                params=p
                view=row
                wm.addView(row,p)
            } else if(changed) wm.updateViewLayout(row,p)
        } catch(e: Exception) {
            Log.w("SequmioIndicator","Overlay cannot be displayed",e)
            hide()
            // Avoid repeated add failures while this accessibility connection survives.
            disabledForRun=true
        }
    }

    /** Returns true if a window existed: the gesture player waits briefly before injecting input. */
    fun hide(): Boolean {
        val row=view ?: return false
        if(dragging) runCatching { savePosition() }
        dragging=false
        // Fail closed on touch even if the window manager is already disconnecting.
        runCatching { row.visibility=View.GONE }
        runCatching { wm.removeViewImmediate(row) }.onFailure {
            runCatching {
                params?.let { p ->
                    p.flags=p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    wm.updateViewLayout(row,p)
                }
            }
            runCatching { wm.removeView(row) }
        }
        view=null;params=null;title=null;detail=null;grip=null;bounds=null;label=null
        return true
    }

    fun reset() { hide(); disabledForRun=false }
}
