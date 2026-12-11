package kr.javajoa.geckoviewtv

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal class BrowserPanels(
    private val root: FrameLayout,
    private val browser: FrameLayout,
    private val createButton: (String, () -> Unit) -> Button,
    private val createLabel: (String, Float) -> TextView,
) {
    enum class Placement { SIDE, MENU, ADDRESS }

    data class Section(val title: String, val actions: List<Pair<String, () -> Unit>>)

    private val context = root.context
    private var overlay: FrameLayout? = null
    private var previousFocus: View? = null
    private var editor: EditText? = null
    private var onCancel: (() -> Unit)? = null
    private val status = createLabel("", 15f).apply {
        setPadding(dp(16), dp(10), dp(16), dp(10))
        background = surface(0xff323232.toInt())
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    private val hideStatus = Runnable { status.visibility = View.GONE }

    init {
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(20), 0, dp(20), dp(18))
        })
    }

    val isOpen: Boolean get() = overlay != null

    fun show(
        title: String,
        message: String? = null,
        actions: List<Pair<String, () -> Unit>> = emptyList(),
        input: EditText? = null,
        feedback: TextView? = null,
        suggestions: List<Button> = emptyList(),
        placement: Placement = Placement.SIDE,
        closeLabel: String? = "닫기",
        focusClose: Boolean = false,
        sections: List<Section> = emptyList(),
        focusIndex: Int = 0,
        cancelAction: (() -> Unit)? = null,
    ) {
        dismiss()
        previousFocus = root.findFocus()
        browser.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        browser.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        editor = input
        onCancel = cancelAction

        val layer = FrameLayout(context).apply {
            setBackgroundColor(if (placement == Placement.SIDE) 0x98000000.toInt() else 0x40000000)
            isClickable = true
            accessibilityPaneTitleCompat(title)
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(0xff222222.toInt())
            setPadding(dp(18), dp(18), dp(18), dp(14))
            isClickable = true
            addView(createLabel(title, 24f).apply {
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
        }
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            addView(rows)
        }
        panel.addView(scroll, if (placement == Placement.SIDE) {
            LinearLayout.LayoutParams(-1, 0, 1f)
        } else LinearLayout.LayoutParams(-1, -2))
        message?.let {
            rows.addView(createLabel(it, 15f).apply { setPadding(0, dp(4), 0, dp(12)) })
        }

        val focusables = mutableListOf<View>()
        if (input != null) {
            input.id = View.generateViewId()
            input.setSelectAllOnFocus(true)
            input.setPadding(dp(12), 0, dp(12), 0)
            rows.addView(input, LinearLayout.LayoutParams(-1, dp(50)))
            focusables.add(input)
        }
        feedback?.let {
            it.setPadding(0, dp(8), 0, dp(8))
            it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            rows.addView(it)
        }
        fun addActions(entries: List<Pair<String, () -> Unit>>) {
            for ((text, callback) in entries) {
                focusables.add(addAction(rows, text) {
                    if (input == null) dismiss(cancelled = false)
                    callback()
                })
            }
        }
        addActions(actions)
        suggestions.forEach { suggestion ->
            addActionView(rows, suggestion)
            focusables.add(suggestion)
        }
        for (section in sections) {
            rows.addView(createLabel(section.title, 13f).apply {
                setTextColor(0xffc2c2c2.toInt())
                setPadding(dp(4), dp(10), 0, dp(5))
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
            addActions(section.actions)
        }
        val close = closeLabel?.let { addAction(rows, it) { dismiss() }.also(focusables::add) }
        for ((index, view) in focusables.withIndex()) {
            if (suggestions.isEmpty()) {
                view.nextFocusUpId = focusables.getOrElse(index - 1) { view }.id
                view.nextFocusDownId = focusables.getOrElse(index + 1) { view }.id
            }
            view.nextFocusLeftId = view.id
            view.nextFocusRightId = view.id
        }

        val preferredWidth = when (placement) {
            Placement.SIDE -> 430
            Placement.MENU -> if (feedback == null) 350 else 390
            Placement.ADDRESS -> 740
        }
        val width = dp(preferredWidth).coerceAtMost((root.width - dp(32)).coerceAtLeast(dp(140)))
        val gravity = Gravity.TOP or if (placement == Placement.ADDRESS) Gravity.CENTER_HORIZONTAL else Gravity.END
        val height = if (placement == Placement.SIDE) -1 else -2
        layer.addView(panel, FrameLayout.LayoutParams(width, height, gravity).apply {
            val top = when {
                placement == Placement.SIDE -> 16
                root.height < dp(380) -> 10
                else -> 66
            }
            setMargins(dp(16), dp(top), dp(16), dp(16))
        })
        layer.setOnClickListener { dismiss() }
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        status.bringToFront()
        overlay = layer
        (if (focusClose) close else focusables.getOrNull(focusIndex))?.apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
        input?.post {
            if (editor === input) keyboard()?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun dismiss(cancelled: Boolean = true) {
        val layer = overlay ?: return
        val cancel = onCancel
        onCancel = null
        editor?.let { keyboard()?.hideSoftInputFromWindow(it.windowToken, 0) }
        editor = null
        root.removeView(layer)
        overlay = null
        browser.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        browser.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        previousFocus?.takeIf { it.isShown }?.requestFocus()
        previousFocus = null
        if (cancelled) cancel?.invoke()
    }

    fun close() {
        dismiss()
        status.removeCallbacks(hideStatus)
    }

    fun showStatus(message: String) {
        status.text = message
        status.visibility = View.VISIBLE
        status.bringToFront()
        status.removeCallbacks(hideStatus)
        status.postDelayed(hideStatus, 4000)
    }

    private fun addAction(rows: LinearLayout, text: String, click: () -> Unit): Button =
        createButton(text, click).also { addActionView(rows, it) }

    private fun addActionView(rows: LinearLayout, button: Button) = button.apply {
        id = View.generateViewId()
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setPadding(dp(13), 0, dp(11), 0)
        rows.addView(this, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(5) })
    }

    private fun surface(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(10).toFloat()
    }

    private fun View.accessibilityPaneTitleCompat(title: String) {
        androidx.core.view.ViewCompat.setAccessibilityPaneTitle(this, title)
    }

    private fun keyboard() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    private fun dp(value: Int): Int = (context.resources.displayMetrics.density * value + 0.5f).toInt()
}
