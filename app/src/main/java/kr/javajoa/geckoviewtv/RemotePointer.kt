package kr.javajoa.geckoviewtv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength
import kotlin.math.abs
import kotlin.math.hypot

internal class RemotePointer(
    context: Context,
    private val web: GeckoView,
) : View(context) {
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(224, 16, 16, 16)
    }
    private val rainbow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        shader = SweepGradient(0f, 0f, intArrayOf(
            0xffffb8d1.toInt(), 0xffffc2a7.toInt(), 0xffffe6a3.toInt(),
            0xffc5efbc.toInt(), 0xff9ae9e6.toInt(), 0xffafc8ff.toInt(),
            0xffd6b7ff.toInt(), 0xffffb8d1.toInt(),
        ), null)
    }
    private var x = 0f
    private var y = 0f
    private var dx = 0f
    private var dy = 0f
    private var heldAt = 0L
    private var lastFrame = 0L
    private var visible = false
    private var animateUntil = 0L
    private var selectDown = false
    private val density = resources.displayMetrics.density
    private val frame = Runnable { advance() }
    private val animateRing = Runnable { invalidate() }

    init {
        setWillNotDraw(false)
        visibility = GONE
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        outline.strokeWidth = 5f * density
        rainbow.strokeWidth = 2.8f * density
    }
    private val held = linkedSetOf<Int>()

    fun key(event: KeyEvent): Boolean {
        val code = event.keyCode
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> Unit
            else -> return select(event)
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (!held.add(code)) return true
            KeyEvent.ACTION_UP -> if (!held.remove(code)) return true
            else -> return false
        }
        val horizontal = held.lastOrNull { it == KeyEvent.KEYCODE_DPAD_LEFT || it == KeyEvent.KEYCODE_DPAD_RIGHT }
        val vertical = held.lastOrNull { it == KeyEvent.KEYCODE_DPAD_UP || it == KeyEvent.KEYCODE_DPAD_DOWN }
        steer(
            if (horizontal == null) 0f else if (horizontal == KeyEvent.KEYCODE_DPAD_RIGHT) 1f else -1f,
            if (vertical == null) 0f else if (vertical == KeyEvent.KEYCODE_DPAD_DOWN) 1f else -1f,
        )
        return true
    }

    fun motion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.actionMasked != MotionEvent.ACTION_MOVE) return false
        if (held.isNotEmpty()) return true
        val xAxis = event.getAxisValue(MotionEvent.AXIS_X)
        val yAxis = event.getAxisValue(MotionEvent.AXIS_Y)
        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        steer(
            if (abs(hatX) > 0.5f) hatX else xAxis.takeIf { abs(it) > 0.22f } ?: 0f,
            if (abs(hatY) > 0.5f) hatY else yAxis.takeIf { abs(it) > 0.22f } ?: 0f,
        )
        return true
    }

    fun showOnPage(show: Boolean) {
        if (show) {
            visibility = VISIBLE
            if (!visible) showRing()
        } else if (visibility != GONE || visible) {
            visibility = GONE
            reset()
        }
    }

    private fun showRing() {
        visible = true
        animateUntil = SystemClock.uptimeMillis() + 900
        invalidate()
    }

    fun reset() {
        held.clear()
        selectDown = false
        animateUntil = 0L
        removeCallbacks(frame)
        removeCallbacks(animateRing)
        dx = 0f
        dy = 0f
        visible = false
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        // Preserve the relative pointer position when browser chrome or safe insets change.
        x = if (oldW > 0) x * w / oldW else w / 2f
        y = if (oldH > 0) y * h / oldH else h / 2f
    }

    private fun steer(horizontal: Float, vertical: Float) {
        val wasStill = dx == 0f && dy == 0f
        val length = hypot(horizontal, vertical).coerceAtLeast(1f)
        dx = horizontal / length
        dy = vertical / length
        if (dx == 0f && dy == 0f) {
            removeCallbacks(frame)
            if (!wasStill) showRing()
            return
        }
        if (wasStill) {
            removeCallbacks(animateRing)
            heldAt = SystemClock.uptimeMillis()
            lastFrame = heldAt - 16
            advance()
        }
    }

    private fun advance() {
        if (width <= 0 || height <= 0 || (dx == 0f && dy == 0f)) return
        val now = SystemClock.uptimeMillis()
        val elapsed = (now - lastFrame).coerceIn(1L, 35L)
        val acceleration = ((now - heldAt) / 550f).coerceAtMost(1f)
        val speed = if (held.isEmpty()) 1f else 0.5f
        val step = density * (120f + acceleration * 810f) * elapsed / 1000f * speed
        lastFrame = now
        val margin = 11 * density
        val nextX = x + dx * step
        val nextY = y + dy * step
        x = nextX.coerceIn(margin, (width - margin).coerceAtLeast(margin))
        y = nextY.coerceIn(margin, (height - margin).coerceAtLeast(margin))
        val scrollX = nextX - x
        val scrollY = nextY - y
        if (abs(scrollX) > 0.1f || abs(scrollY) > 0.1f) {
            web.session?.panZoomController?.scrollBy(
                ScreenLength.fromPixels(scrollX.toDouble()), ScreenLength.fromPixels(scrollY.toDouble()),
            )
        }
        visible = true
        invalidate()
        postOnAnimation(frame)
    }

    private fun select(event: KeyEvent): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) selectDown = true
                if (event.action == KeyEvent.ACTION_UP) {
                    val tap = selectDown && !event.isCanceled && width > 0 && height > 0
                    selectDown = false
                    if (tap) {
                        val time = SystemClock.uptimeMillis()
                        showRing()
                        sendTouch(time, MotionEvent.ACTION_DOWN)
                        sendTouch(time, MotionEvent.ACTION_UP)
                    }
                }
                return true
            }
        }
        return false
    }

    private fun sendTouch(time: Long, action: Int) {
        val event = MotionEvent.obtain(time, time, action, x, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            web.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible || !isShown) return
        val moving = dx != 0f || dy != 0f
        val animated = ValueAnimator.areAnimatorsEnabled()
        val now = SystemClock.uptimeMillis()
        val angle = if (animated) (minOf(now, animateUntil).takeUnless { moving } ?: now) % 3600L / 10f else 0f
        canvas.save()
        canvas.translate(x, y)
        canvas.drawCircle(0f, 0f, 8f * density, outline)
        canvas.rotate(angle)
        canvas.drawCircle(0f, 0f, 8f * density, rainbow)
        canvas.restore()
        if (animated && !moving && now < animateUntil && hasWindowFocus()) {
            removeCallbacks(animateRing)
            postDelayed(animateRing, 42L)
        }
    }
}
