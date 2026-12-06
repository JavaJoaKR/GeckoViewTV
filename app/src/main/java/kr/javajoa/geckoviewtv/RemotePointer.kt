package kr.javajoa.geckoviewtv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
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
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private var x = 0f
    private var y = 0f
    private var dx = 0f
    private var dy = 0f
    private var heldAt = 0L
    private var lastFrame = 0L
    private var visible = false
    private val density = resources.displayMetrics.density
    private val frame = Runnable { advance() }
    private val held = linkedSetOf<Int>()

    fun key(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code !in setOf(
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            )
        ) return select(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> held.add(code)
            KeyEvent.ACTION_UP -> held.remove(code)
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

    fun reset() {
        held.clear()
        removeCallbacks(frame)
        dx = 0f
        dy = 0f
        visible = false
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        x = w / 2f
        y = h / 2f
    }

    private fun steer(horizontal: Float, vertical: Float) {
        val wasStill = dx == 0f && dy == 0f
        val length = hypot(horizontal, vertical).coerceAtLeast(1f)
        dx = horizontal / length
        dy = vertical / length
        if (dx == 0f && dy == 0f) {
            removeCallbacks(frame)
            return
        }
        if (wasStill) {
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
        val step = density * (120f + acceleration * 810f) * elapsed / 1000f
        lastFrame = now
        val margin = 9 * density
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
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled && width > 0 && height > 0) {
                    val time = SystemClock.uptimeMillis()
                    visible = true
                    invalidate()
                    sendTouch(time, MotionEvent.ACTION_DOWN)
                    sendTouch(time, MotionEvent.ACTION_UP)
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
        if (!visible) return
        ink.color = Color.BLACK
        canvas.drawCircle(x, y, 8 * density, ink)
        ink.color = Color.WHITE
        canvas.drawCircle(x, y, 5 * density, ink)
    }
}
