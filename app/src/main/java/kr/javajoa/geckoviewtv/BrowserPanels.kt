package kr.javajoa.geckoviewtv

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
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
import androidx.core.view.ViewCompat

internal class BrowserPanels(
    private val root: FrameLayout,
    private val browser: FrameLayout,
    private val createButton: (String, () -> Unit) -> Button,
    private val createLabel: (String, Float) -> TextView,
    private val toolbarBottom: () -> Int,
) {
    enum class Placement { SIDE, MENU, ADDRESS, FIND }

    data class Section(val title: String, val actions: List<Pair<String, () -> Unit>>)

    private val context = root.context
    private var overlay: FrameLayout? = null
    private var previousFocus: View? = null
    private var editor: EditText? = null
    private var onCancel: (() -> Unit)? = null
    private val status = createLabel("", 14f).apply {
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = surface(0xff323232.toInt())
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    private val hideStatus = Runnable { status.visibility = View.GONE }

    init {
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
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
        anchor: View? = null,
        actionIcons: Map<String, Int> = emptyMap(),
        cancelAction: (() -> Unit)? = null,
    ) {
        dismiss()
        previousFocus = root.findFocus()
        browser.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        browser.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        editor = input
        onCancel = cancelAction

        val layer = FrameLayout(context).apply {
            setBackgroundColor(when (placement) {
                Placement.SIDE -> 0x66000000
                Placement.MENU, Placement.ADDRESS -> 0x26000000
                Placement.FIND -> 0x00000000
            })
            isClickable = true
            ViewCompat.setAccessibilityPaneTitle(this, title)
        }
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = surface(0xff222222.toInt(), bordered = true)
            setPadding(dp(6), dp(5), dp(6), dp(5))
            isClickable = true
        }
        val close = closeLabel?.let { name ->
            control("×") { dismiss() }.apply {
                textSize = 21f
                contentDescription = name
            }
        }
        val editorActions = if (input == null) emptyList() else actions.map { (label, callback) ->
            val symbol = when (label) {
                "이전 일치" -> "↑"
                "다음 일치" -> "↓"
                else -> label
            }
            control(symbol, callback).apply { contentDescription = label }
        }
        if (input == null) {
            val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            header.addView(createLabel(title, 17f).apply {
                setPadding(dp(8), 0, dp(4), 0)
                ViewCompat.setAccessibilityHeading(this, true)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (close != null) header.addView(close, LinearLayout.LayoutParams(dp(38), dp(38)))
            panel.addView(header)
        } else {
            val bar = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            input.id = View.generateViewId()
            input.setSingleLine(true)
            input.setSelectAllOnFocus(true)
            input.textSize = 15f
            input.setPadding(dp(10), 0, dp(8), 0)
            input.background = surface(0xff303030.toInt(), bordered = true)
            bar.addView(input, LinearLayout.LayoutParams(0, dp(38), 1f))
            editorActions.forEach { action ->
                val width = if (placement == Placement.ADDRESS) 54 else 38
                bar.addView(action, LinearLayout.LayoutParams(dp(width), dp(38)))
            }
            if (close != null) bar.addView(close, LinearLayout.LayoutParams(dp(38), dp(38)))
            panel.addView(bar)
        }
        feedback?.let {
            it.setPadding(dp(8), dp(3), dp(8), dp(3))
            it.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            panel.addView(it)
        }

        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val focusables = mutableListOf<View>()
        message?.let {
            rows.addView(createLabel(it, 14f).apply { setPadding(dp(8), dp(4), dp(8), dp(8)) })
        }
        fun addActions(entries: List<Pair<String, () -> Unit>>) {
            for ((text, callback) in entries) {
                val row = control(text) {
                    dismiss(cancelled = false)
                    callback()
                }
                actionIcons[text]?.let { icon ->
                    val glyph = context.getDrawable(icon)?.mutate()
                    glyph?.setBounds(0, 0, dp(17), dp(17))
                    row.setCompoundDrawablesRelative(glyph, null, null, null)
                    row.compoundDrawablePadding = dp(9)
                    row.compoundDrawableTintList = row.textColors
                }
                addRow(rows, row)
                focusables.add(row)
            }
        }
        if (input == null) addActions(actions)
        for (suggestion in suggestions) {
            styleControl(suggestion)
            addRow(rows, suggestion)
            focusables.add(suggestion)
        }
        for (section in sections) {
            if (rows.childCount > 0) {
                rows.addView(View(context).apply { setBackgroundColor(0xff414141.toInt()) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply {
                        setMargins(dp(8), dp(3), dp(8), dp(3))
                    })
            }
            rows.addView(createLabel(section.title, 12f).apply {
                setTextColor(0xffbdbdbd.toInt())
                setPadding(dp(8), dp(4), 0, dp(3))
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addActions(section.actions)
        }
        if (rows.childCount > 0) {
            panel.addView(ScrollView(context).apply { addView(rows) }, LinearLayout.LayoutParams(-1, -2))
        }
        wireFocus(input, editorActions, close, focusables, suggestions.isNotEmpty())

        val preferredWidth = when (placement) {
            Placement.SIDE -> 342
            Placement.MENU -> 268
            Placement.ADDRESS -> 568
            Placement.FIND -> 382
        }
        val side = maxOf(dp(8), browser.paddingLeft)
        val start = maxOf(dp(8), browser.paddingTop)
        val anchoredField = anchor?.takeIf { it.isShown && it.width > 0 }
        val location = anchoredField?.let { field ->
            IntArray(2).apply {
                val rootPosition = IntArray(2)
                field.getLocationInWindow(this)
                root.getLocationInWindow(rootPosition)
                this[0] -= rootPosition[0]
                this[1] -= rootPosition[1]
            }
        }
        val width = minOf(anchoredField?.width ?: dp(preferredWidth), (root.width - side * 2).coerceAtLeast(1))
        val gravity = Gravity.TOP or when {
            location != null -> Gravity.LEFT
            placement == Placement.ADDRESS -> Gravity.CENTER_HORIZONTAL
            else -> Gravity.END
        }
        layer.addView(panel, FrameLayout.LayoutParams(width, -2, gravity).apply {
            val left = location?.get(0)?.coerceIn(side, maxOf(side, root.width - width - side)) ?: side
            val top = when {
                location != null -> location[1].coerceIn(start, maxOf(start, root.height - dp(160)))
                placement == Placement.SIDE || root.height < dp(340) -> start
                else -> maxOf(start, toolbarBottom() + dp(4))
            }
            setMargins(left, top, side, maxOf(dp(8), browser.paddingBottom))
        })
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        status.bringToFront()
        overlay = layer
        val target = if (focusClose) close else input ?: focusables.getOrNull(focusIndex) ?: close
        target?.apply {
            isFocusableInTouchMode = true
            requestFocus()
        }
        input?.post {
            if (editor === input) keyboard()?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun wireFocus(
        input: EditText?,
        editorActions: List<Button>,
        close: Button?,
        rows: List<View>,
        dynamicRows: Boolean,
    ) {
        val topControls = editorActions + listOfNotNull(close)
        val rowEntry = editorActions.firstOrNull() ?: close
        for ((index, view) in topControls.withIndex()) {
            view.nextFocusLeftId = topControls.getOrNull(index - 1)?.id ?: input?.id ?: view.id
            view.nextFocusRightId = topControls.getOrNull(index + 1)?.id ?: view.id
            view.nextFocusUpId = input?.id ?: view.id
            if (!dynamicRows) view.nextFocusDownId = rows.firstOrNull()?.id ?: view.id
        }
        if (input != null) {
            input.nextFocusUpId = input.id
            if (!dynamicRows) input.nextFocusDownId = rowEntry?.id ?: input.id
        }
        for ((index, view) in rows.withIndex()) {
            if (!dynamicRows) {
                view.nextFocusUpId = rows.getOrNull(index - 1)?.id ?: rowEntry?.id ?: view.id
                view.nextFocusDownId = rows.getOrNull(index + 1)?.id ?: view.id
            }
            view.nextFocusLeftId = view.id
            view.nextFocusRightId = view.id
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

    private fun control(text: String, click: () -> Unit) = createButton(text, click).also(::styleControl)

    private fun styleControl(button: Button) = with(button) {
        id = View.generateViewId()
        textSize = 14f
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(6), 0, dp(6), 0)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), surface(0xffefefef.toInt()))
            addState(intArrayOf(android.R.attr.state_pressed), surface(0xffefefef.toInt()))
            addState(intArrayOf(), surface(0x00000000))
        }
    }

    private fun addRow(rows: LinearLayout, button: Button) {
        button.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        button.setPadding(dp(8), 0, dp(8), 0)
        rows.addView(button, LinearLayout.LayoutParams(-1, dp(40)))
    }

    private fun surface(color: Int, bordered: Boolean = false) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(7).toFloat()
        if (bordered) setStroke(dp(1), 0xff414141.toInt())
    }

    private fun keyboard() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    private fun dp(value: Int): Int = (context.resources.displayMetrics.density * value + 0.5f).toInt()
}
