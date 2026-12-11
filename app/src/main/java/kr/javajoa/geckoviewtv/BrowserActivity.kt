package kr.javajoa.geckoviewtv

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.net.URI

class BrowserActivity : Activity() {
    private class Tab(var page: Page? = null, val privateMode: Boolean = false) {
        var session: GeckoSession? = null
        var canBack = false
        var canForward = false
        var progress = 100
        var loading = false
        var secure: Boolean? = null
        var state: GeckoSession.SessionState? = null
        var desktop = false
        var fullscreen = false
        var activatedAt = 0L
        var pageBeforeNavigation: Page? = null
    }

    private val tabs = mutableListOf<Tab>()
    private var active = 0
    private var activationOrder = 0L
    private val tab get() = tabs[active]
    private var controlsVisible = true
    private var foreground = false
    private lateinit var root: FrameLayout
    private lateinit var browser: FrameLayout
    private lateinit var panels: BrowserPanels
    private var homeFavorites: List<Page>? = null
    private var homeHistory: List<Page>? = null
    private var homePrivate: Boolean? = null
    private var homeOpenTabs: List<Pair<Int, Page>> = emptyList()
    private var homeColumns = 0
    private var firstHomeAction = View.NO_ID
    private lateinit var downloads: BrowserDownloads
    private lateinit var updater: BrowserUpdater
    private lateinit var data: BrowserData
    private var blocker: ContentBlocker? = null
    private lateinit var viewport: FrameLayout
    private lateinit var engine: GeckoView
    private lateinit var pointer: RemotePointer
    private lateinit var chrome: LinearLayout
    private lateinit var home: ScrollView
    private lateinit var homeRows: LinearLayout
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabChips: LinearLayout
    private val tabButtons = mutableListOf<Button>()
    private val tabCells = mutableListOf<FrameLayout>()
    private lateinit var stripClose: ImageButton
    private lateinit var homeHeader: LinearLayout
    private lateinit var pageToolbar: LinearLayout
    private lateinit var masthead: TextView
    private lateinit var homeSearch: Button
    private lateinit var address: Button
    private lateinit var back: ImageButton
    private lateinit var forward: ImageButton
    private lateinit var reload: ImageButton
    private lateinit var siteInfo: ImageButton
    private lateinit var tabsButton: Button
    private lateinit var favorite: ImageButton
    private lateinit var progress: ProgressBar
    private val runtime by lazy { GeckoRuntime.getDefault(applicationContext) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        hideSystemBars()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        data = BrowserData(this)
        setup()
        downloads = BrowserDownloads(this, ::showStatus)
        tabs.addAll(data.restoreTabs().map { Tab(it) })
        if (tabs.isEmpty()) tabs.add(Tab())
        activate(data.restoredTabIndex(tabs.lastIndex))
        updater = BrowserUpdater(this, ::showStatus)
        updater.check()
    }

    private fun setup() {
        root = FrameLayout(this)
        browser = FrameLayout(this).apply { setBackgroundColor(CANVAS) }
        root.addView(browser, full())
        viewport = FrameLayout(this).apply { setBackgroundColor(CANVAS) }
        engine = GeckoView(this).apply {
            id = View.generateViewId()
            isFocusableInTouchMode = true
        }
        pointer = RemotePointer(this, engine)
        viewport.addView(engine, full())
        viewport.addView(pointer, full())
        engine.setOnFocusChangeListener { _, focused ->
            if (tabs.isNotEmpty()) pointer.showOnPage(focused && tab.page != null && data.pointerMode)
        }

        homeRows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(18), dp(28), dp(30))
        }
        home = ScrollView(this).apply {
            setBackgroundColor(CANVAS)
            isFillViewport = true
            clipToPadding = false
        }

        chrome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        tabStrip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(5), dp(12), 0)
            setBackgroundColor(TAB_RAIL)
        }
        tabChips = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBaselineAligned(false)
        }
        tabStrip.addView(tabChips, LinearLayout.LayoutParams(-2, -2))
        stripClose = iconButton(R.drawable.toolbar_close, "현재 탭 닫기", ::closeCurrent)
        val newTab = iconButton(R.drawable.toolbar_add, "새 탭 추가") { addTab(privateMode = tab.privateMode) }
        tabStrip.addView(newTab, LinearLayout.LayoutParams(dp(36), dp(38)))
        tabStrip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tabsButton = button("", ::tabMenu).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, 0, 0, 0)
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, radius = 7))
                addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS, radius = 7))
                addState(intArrayOf(), rounded(TAB_ACTIVE, divider = true, radius = 7))
            }
        }
        tabStrip.addView(tabsButton, tabCounterLayout())
        chrome.addView(tabStrip, LinearLayout.LayoutParams(-1, -2))

        masthead = label("GeckoViewTV", 29f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val mark = ImageView(this).apply {
            setImageResource(R.drawable.home_globe)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val wordmark = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(mark, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(9) })
            addView(masthead, LinearLayout.LayoutParams(-2, -2))
        }
        homeSearch = button("주소 또는 검색어", ::editAddress).apply {
            styleAddress(home = true)
        }
        homeHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(36), dp(14), dp(12))
            addView(wordmark, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            addView(homeSearch, LinearLayout.LayoutParams(-1, dp(43)))
        }

        pageToolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(3), dp(11), dp(3))
            setBackgroundColor(RAIL)
        }
        fun navButton(icon: Int, title: String, callback: () -> Unit) =
            iconButton(icon, title, callback).also {
                pageToolbar.addView(it, LinearLayout.LayoutParams(dp(39), dp(40)))
            }
        back = navButton(R.drawable.toolbar_back, "뒤로") { tab.session?.goBack() }
        forward = navButton(R.drawable.toolbar_forward, "앞으로") { tab.session?.goForward() }
        reload = navButton(R.drawable.toolbar_reload, "새로고침", ::reloadOrStop)
        navButton(R.drawable.toolbar_home, "홈", ::openHome)
        pageToolbar.addView(View(this), LinearLayout.LayoutParams(dp(7), 1))
        siteInfo = navButton(R.drawable.toolbar_site, "사이트 정보", ::showSiteInfo)
        address = button("주소 또는 검색어", ::editAddress).apply { styleAddress(home = false) }
        pageToolbar.addView(address, LinearLayout.LayoutParams(0, dp(36), 1f).apply {
            marginStart = dp(3)
            marginEnd = dp(3)
        })
        favorite = navButton(R.drawable.toolbar_star, "즐겨찾기 추가", ::toggleFavorite)
        pageToolbar.addView(View(this), LinearLayout.LayoutParams(dp(4), 1))
        navButton(R.drawable.toolbar_menu, "브라우저 메뉴", ::menu)
        chrome.addView(pageToolbar)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(INK)
        }
        chrome.addView(progress, LinearLayout.LayoutParams(-1, dp(2)))
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chrome, LinearLayout.LayoutParams(-1, -2))
            addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val startPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(homeHeader, LinearLayout.LayoutParams(-1, -2))
            addView(homeRows, LinearLayout.LayoutParams(-1, -2))
        }
        // Keep the new-tab page in one scrollable surface, including its search field.
        home.addView(startPage)
        viewport.addView(home, full())
        browser.addView(content, full())
        panels = BrowserPanels(root, browser, ::button, ::label) {
            if (chrome.isShown) browser.paddingTop + chrome.height else 0
        }
        setContentView(root)
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft && tabs.isNotEmpty()) {
                applySafeArea()
                if (tab.page == null) {
                    layoutHome()
                    populateHome()
                }
                refreshChrome()
            }
        }
    }

    private fun render() {
        val isHome = tab.page == null
        homeHeader.visibility = if (isHome) View.VISIBLE else View.GONE
        masthead.text = if (tab.privateMode) "비공개 탭" else "GeckoViewTV"
        val toolbarColor = if (tab.privateMode) PRIVATE_RAIL else RAIL
        chrome.setBackgroundColor(toolbarColor)
        pageToolbar.setBackgroundColor(toolbarColor)
        tabStrip.setBackgroundColor(TAB_RAIL)
        applySafeArea()
        chrome.visibility = if (isHome || controlsVisible && !tab.fullscreen) View.VISIBLE else View.GONE
        home.visibility = if (isHome) View.VISIBLE else View.GONE
        engine.visibility = if (isHome) View.INVISIBLE else View.VISIBLE
        if (isHome) {
            layoutHome()
            populateHome()
            homeSearch.nextFocusDownId = firstHomeAction
        }
        pointer.showOnPage(!isHome && engine.hasFocus() && data.pointerMode)
        refreshChrome()
    }

    private fun applySafeArea() {
        val inset = if (data.tvSafeArea && !tab.fullscreen) dp(16) else 0
        if (browser.paddingLeft != inset) browser.setPadding(inset, inset, inset, inset)
    }

    private fun layoutHome() {
        val width = root.width - browser.paddingLeft - browser.paddingRight
        val inset = maxOf(dp(14), (width - dp(560)) / 2)
        if (homeRows.paddingLeft != inset) homeRows.setPadding(inset, dp(10), inset, dp(22))
        val mastheadTop = (root.height / 12).coerceIn(dp(28), dp(72))
        if (homeHeader.paddingTop != mastheadTop) {
            homeHeader.setPadding(dp(14), mastheadTop, dp(14), dp(12))
        }
        val searchWidth = (width - dp(28)).coerceIn(dp(150), dp(560))
        val params = homeSearch.layoutParams as LinearLayout.LayoutParams
        if (params.width != searchWidth) {
            params.width = searchWidth
            homeSearch.layoutParams = params
        }
    }

    private fun tabCounterLayout() = LinearLayout.LayoutParams(dp(36), dp(34)).apply {
        marginStart = dp(3)
        marginEnd = dp(3)
    }

    private fun drawTabs() {
        if (tabStrip.visibility != View.VISIBLE) return
        val available = root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val tabSpace = available - dp(104) - browser.paddingLeft - browser.paddingRight
        val capacity = (tabSpace / dp(110)).coerceIn(1, MAX_TABS)
        val start = (active - capacity / 2).coerceIn(0, (tabs.size - capacity).coerceAtLeast(0))
        val shown = minOf(capacity, tabs.size)
        val chipWidth = (tabSpace / shown - dp(4)).coerceIn(dp(76), dp(176))
        while (tabButtons.size < shown) {
            val chip = button("") {}.apply {
                setOnClickListener {
                    val target = tabs.indexOf(tag as? Tab)
                    if (target >= 0) {
                        if (target == active) showPage() else activate(target)
                    }
                }
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textSize = 14f
                setPadding(dp(9), 0, dp(5), 0)
                val glyph = getDrawable(R.drawable.home_globe)?.mutate()
                glyph?.setBounds(0, 0, dp(14), dp(14))
                setCompoundDrawablesRelative(glyph, null, null, null)
                compoundDrawablePadding = dp(7)
                compoundDrawableTintList = addressColors()
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, radius = 7))
                    addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS, radius = 7))
                    addState(intArrayOf(), rounded(Color.TRANSPARENT, radius = 7))
                }
            }
            val cell = FrameLayout(this).apply { addView(chip, full()) }
            tabButtons.add(chip)
            tabCells.add(cell)
            tabChips.addView(cell, LinearLayout.LayoutParams(chipWidth, dp(38)).apply { marginEnd = dp(2) })
        }
        tabButtons.forEachIndexed { offset, chip ->
            val index = start + offset
            val item = tabs.getOrNull(index)?.takeIf { offset < shown }
            val cell = tabCells[offset]
            cell.visibility = if (item == null) View.GONE else View.VISIBLE
            if (item != null) {
                val title = item.page?.title ?: if (item.privateMode) "비공개 탭" else "새 탭"
                if (cell.layoutParams.width != chipWidth) {
                    cell.layoutParams = cell.layoutParams.apply { width = chipWidth }
                }
                val selected = index == active
                val chipParams = chip.layoutParams as FrameLayout.LayoutParams
                val closeWidth = if (selected) dp(32) else 0
                if (chipParams.marginEnd != closeWidth) {
                    chipParams.marginEnd = closeWidth
                    chip.layoutParams = chipParams
                }
                val raised = if (selected) {
                    if (tab.privateMode) PRIVATE_RAIL else RAIL
                } else Color.TRANSPARENT
                if (cell.tag != raised) {
                    cell.tag = raised
                    cell.background = tabSurface(raised)
                }
                if (selected && stripClose.parent !== cell) {
                    (stripClose.parent as? FrameLayout)?.removeView(stripClose)
                    cell.addView(stripClose, FrameLayout.LayoutParams(dp(32), dp(34), Gravity.END or Gravity.CENTER_VERTICAL))
                }
                val description = listOfNotNull(
                    "현재 탭".takeIf { selected }, "비공개".takeIf { item.privateMode && item.page != null }, title,
                ).joinToString(", ")
                if (chip.text != title) chip.text = title
                if (chip.contentDescription != description) chip.contentDescription = description
                chip.isSelected = selected
                chip.tag = item
            }
        }
    }

    private fun Button.styleAddress(home: Boolean) {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textSize = if (home) 16f else 15f
        isFocusableInTouchMode = home
        setPadding(dp(11), 0, dp(9), 0)
        compoundDrawablePadding = dp(7)
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.home_search, 0, 0, 0)
        compoundDrawableTintList = addressColors()
        setTextColor(addressColors())
        background = StateListDrawable().apply {
            val radius = if (home) 21 else 17
            addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, radius = radius))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS, radius = radius))
            addState(intArrayOf(), rounded(TAB_ACTIVE, divider = true, radius = radius))
        }
    }

    private fun addressColors() = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(CANVAS, CANVAS, INK),
    )

    private fun refreshChrome() {
        if (tabs.isEmpty() || chrome.visibility != View.VISIBLE) return
        val location = tab.page?.url ?: "주소 또는 검색어"
        if (address.text != location) address.text = location
        back.isEnabled = tab.canBack
        forward.isEnabled = tab.canForward
        reload.isEnabled = tab.page != null
        updateIcon(reload, if (tab.loading) R.drawable.toolbar_close else R.drawable.toolbar_reload,
            if (tab.loading) "로딩 중지" else "새로고침")
        siteInfo.visibility = if (tab.page != null) View.VISIBLE else View.GONE
        updateIcon(siteInfo, if (tab.secure == true) R.drawable.toolbar_lock else R.drawable.toolbar_site, "사이트 정보")
        favorite.visibility = if (tab.page != null && !tab.privateMode) View.VISIBLE else View.GONE
        val saved = data.favorites.any { it.url == tab.page?.url }
        updateIcon(favorite, if (saved) R.drawable.toolbar_star_filled else R.drawable.toolbar_star,
            if (saved) "즐겨찾기 삭제" else "즐겨찾기 추가")
        stripClose.isEnabled = tabs.size > 1 || tab.page != null || tab.privateMode
        val tabCount = tabs.size.toString()
        if (tabsButton.text != tabCount) {
            tabsButton.text = tabCount
            tabsButton.contentDescription = "탭 ${tabCount}개"
        }
        drawTabs()
        refreshProgress()
    }

    private fun refreshProgress() {
        if (chrome.visibility != View.VISIBLE) return
        progress.visibility = if (tab.progress < 100 && tab.page != null) View.VISIBLE else View.INVISIBLE
        if (progress.progress != tab.progress) progress.progress = tab.progress
    }

    private fun populateHome() {
        val privateMode = tab.privateMode
        val width = root.width - browser.paddingLeft - browser.paddingRight
        val columns = (width / dp(110)).coerceIn(2, 4)
        val openTabs = if (privateMode) emptyList() else tabs.withIndex()
            .filter { (index, item) -> index != active && !item.privateMode && item.page != null }
            .sortedByDescending { it.value.activatedAt }
            .mapNotNull { (index, item) -> item.page?.let { index to it } }
            .take(columns)
        if (homePrivate == privateMode && homeFavorites === data.favorites && homeHistory === data.history &&
            homeOpenTabs == openTabs && homeColumns == columns
        ) return

        homePrivate = privateMode
        homeFavorites = data.favorites
        homeHistory = data.history
        homeOpenTabs = openTabs
        homeColumns = columns
        homeRows.removeAllViews()
        firstHomeAction = View.NO_ID
        homeSearch.nextFocusDownId = View.NO_ID
        if (privateMode) {
            homeRows.addView(label("이 탭에서 연 페이지는 방문 기록과 탭 복원에 저장되지 않아요.", 17f))
            return
        }
        if (openTabs.isNotEmpty()) {
            addHomeShelf("열린 탭 이어보기", openTabs.map { (index, page) ->
                homeTile(page) { activate(index) }
            }, columns)
        }
        val favorites = data.favorites.take(columns * 2)
        if (favorites.isNotEmpty()) {
            addHomeShelf("즐겨찾기", favorites.map { page ->
                siteTile(page.title.ifBlank { page.url }, R.drawable.shortcut_book) { navigate(page) }
            }, columns)
        } else {
            addHomeShelf("바로가기", listOf(
                siteTile("YouTube", R.drawable.shortcut_play) { navigate(Page("https://www.youtube.com/", "YouTube")) },
                siteTile("네이버", R.drawable.home_search) { navigate(Page("https://www.naver.com/", "네이버")) },
                siteTile("위키백과", R.drawable.shortcut_book) { navigate(Page("https://ko.wikipedia.org/", "위키백과")) },
                siteTile("Twitch", R.drawable.shortcut_chat) { navigate(Page("https://www.twitch.tv/", "Twitch")) },
            ), columns)
        }
        val shownUrls = (openTabs.map { it.second.url } + favorites.map { it.url }).toSet()
        val recents = data.history.asSequence().filterNot { it.url in shownUrls }.take(5).toList()
        if (recents.isNotEmpty()) {
            addHomeHeading("최근 방문")
            for (page in recents) {
                val row = homeTile(page) { navigate(page) }
                homeRows.addView(row, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(3) })
            }
        }
    }

    private fun addHomeHeading(title: String) {
        homeRows.addView(label(title, 15f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, if (homeRows.childCount == 0) 0 else dp(12), 0, dp(6))
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    private fun addHomeShelf(title: String, tiles: List<Button>, columns: Int) {
        addHomeHeading(title)
        for (items in tiles.chunked(columns)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBaselineAligned(false)
            }
            for (column in 0 until columns) {
                val params = LinearLayout.LayoutParams(0, dp(66), 1f).apply {
                    if (column > 0) marginStart = dp(8)
                }
                row.addView(items.getOrNull(column) ?: View(this), params)
            }
            homeRows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun homeTile(page: Page, onClick: () -> Unit): Button {
        val host = runCatching { URI(page.url).host }.getOrNull()
        val title = page.title.ifBlank { host ?: page.url }
        val caption = if (host == null || title == host || title == page.url) title else "$title\n$host"
        return homeAction(caption, onClick).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            textSize = 14f
            maxLines = 2
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }
    }

    private fun siteTile(title: String, icon: Int, onClick: () -> Unit) = homeAction(title, onClick).apply {
        val glyph = requireNotNull(getDrawable(icon)).mutate().apply { setTint(INK) }
        val badge = LayerDrawable(arrayOf(rounded(TILE, divider = true, radius = 11), glyph)).apply {
            setLayerSize(0, dp(34), dp(34))
            setLayerSize(1, dp(20), dp(20))
            setLayerGravity(1, Gravity.CENTER)
            setBounds(0, 0, dp(34), dp(34))
        }
        setCompoundDrawablesRelative(null, badge, null, null)
        compoundDrawablePadding = dp(4)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, radius = 10))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS, radius = 10))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, radius = 10))
        }
        setPadding(dp(5), dp(4), dp(5), dp(4))
        textSize = 13f
    }

    private fun homeAction(title: String, onClick: () -> Unit) = button(title, onClick).apply {
        id = View.generateViewId()
        if (firstHomeAction == View.NO_ID) {
            firstHomeAction = id
            homeSearch.nextFocusDownId = id
        }
    }

    private fun editAddress() {
        val input = EditText(this).apply {
            setSingleLine(true)
            hint = "주소 또는 검색어"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setText(tab.page?.url.orEmpty())
            selectAll()
        }
        fun submit() {
            val url = addressFor(input.text.toString()) ?: return
            panels.dismiss()
            navigate(Page(url))
        }
        input.setOnEditorActionListener { _, action, event ->
            val keyboardEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER
            if (action != EditorInfo.IME_ACTION_GO && !keyboardEnter) return@setOnEditorActionListener false
            if (event == null || event.action == KeyEvent.ACTION_UP) submit()
            true
        }
        val openPages = if (tab.privateMode) emptyList() else tabs.filter { it !== tab && !it.privateMode }
        val entries = if (tab.privateMode) emptyList() else buildList {
            openPages.forEach { candidate ->
                candidate.page?.let { page ->
                    add(AddressMatch(page, "탭") {
                        val index = tabs.indexOf(candidate)
                        if (index >= 0) activate(index)
                    })
                }
            }
            data.favorites.forEach { page -> add(AddressMatch(page, "즐겨찾기") { navigate(page) }) }
            data.history.forEach { page -> add(AddressMatch(page, "방문 기록") { navigate(page) }) }
        }.distinctBy { it.page.url }

        val matches = arrayOfNulls<AddressMatch>(5)
        val suggestions = matches.indices.map { i ->
            button("") {
                matches[i]?.let {
                    panels.dismiss()
                    it.open()
                }
            }
        }
        fun updateSuggestions() {
            val query = input.text.toString().trim()
            val results = entries.asSequence().filter {
                query.isEmpty() || it.page.title.contains(query, ignoreCase = true) ||
                    it.page.url.contains(query, ignoreCase = true)
            }.take(matches.size).toList()
            suggestions.forEachIndexed { i, button ->
                val item = results.getOrNull(i)
                matches[i] = item
                button.visibility = if (item == null) View.GONE else View.VISIBLE
                if (item != null) button.text = item.kind + ": " + item.page.title.ifBlank { item.page.url }
            }
        }
        input.doAfterTextChanged { updateSuggestions() }
        updateSuggestions()
        panels.show(
            "주소 또는 검색어",
            actions = listOf("열기" to ::submit),
            input = input,
            suggestions = suggestions,
            closeLabel = "취소",
            placement = BrowserPanels.Placement.ADDRESS,
            anchor = if (currentFocus === homeSearch) homeSearch else address,
        )
    }

    private data class AddressMatch(val page: Page, val kind: String, val open: () -> Unit)

    private fun navigate(page: Page) {
        tab.pageBeforeNavigation = tab.page
        tab.page = page
        tab.progress = 0
        tab.loading = true
        tab.secure = null
        val session = attach(load = false)
        render()
        engine.requestFocus()
        session.loadUri(page.url)
    }

    private fun newSession(owner: Tab): GeckoSession {
        val session = GeckoSession(
            GeckoSessionSettings.Builder()
                .usePrivateMode(owner.privateMode)
                .userAgentMode(if (owner.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                    else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .viewportMode(if (owner.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                    else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                .build(),
        )
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission?>,
                hasUserGesture: Boolean,
            ) {
                if (url != null && webUrl(url) && url != owner.page?.url) {
                    owner.page = Page(url)
                    owner.secure = null
                }
                if (owner === tab) refreshChrome()
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                owner.canBack = canGoBack
                if (owner === tab) refreshChrome()
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                owner.canForward = canGoForward
                if (owner === tab) refreshChrome()
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                if (request.uri == "about:blank") return null
                if (!webUrl(request.uri)) return GeckoResult.fromValue(AllowOrDeny.DENY)
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    if (request.hasUserGesture && owner === tab) engine.post {
                        if (owner === tab && owner.session === session) openLinkInTab(Page(request.uri), owner.privateMode)
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return null
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                if (owner === tab) showStatus("페이지를 열지 못했어요. 주소와 연결을 확인하세요.")
                return null
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                owner.progress = 0
                owner.loading = true
                owner.secure = null
                if (owner === tab) refreshChrome()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                owner.progress = progress
                if (owner === tab) refreshProgress()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                owner.progress = 100
                owner.loading = false
                if (success) {
                    owner.pageBeforeNavigation = null
                    if (!owner.privateMode) owner.page?.let(data::remember)
                }
                if (owner === tab) refreshChrome()
            }

            override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
                owner.secure = securityInfo.isSecure
                if (owner === tab) refreshChrome()
            }

            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                if (owner.session === session) owner.state = sessionState
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val page = owner.page ?: return
                if (title.isNullOrBlank() || page.title == title) return
                owner.page = page.copy(title = title.take(260))
                if (chrome.visibility == View.VISIBLE) drawTabs()
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                owner.fullscreen = fullScreen
                if (owner === tab) updateFullscreen()
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val request = downloads.request(response) ?: return
                val previous = owner.pageBeforeNavigation
                owner.pageBeforeNavigation = null
                if (previous != null && owner.page?.url == response.uri) owner.page = previous
                if (owner !== tab || panels.isOpen || downloads.busy) {
                    downloads.discard(request)
                    if (owner === tab && downloads.busy) showStatus("다운로드 중인 파일이 있어요.")
                    return
                }
                panels.show(
                    "파일 다운로드",
                    message = request.filename,
                    actions = listOf("저장" to { downloads.save(request) }),
                    closeLabel = "취소",
                    focusClose = true,
                    cancelAction = { downloads.discard(request) },
                )
            }

            override fun onCrash(session: GeckoSession) = onKill(session)

            override fun onKill(session: GeckoSession) {
                if (owner.session !== session) return
                if (owner === tab) detach()
                owner.session = null
                owner.fullscreen = false
                owner.loading = false
                owner.progress = 100
                if (session.isOpen) session.close()
                if (owner === tab) {
                    showControls()
                    showStatus("페이지가 중단됐어요. 새로고침하거나 아래로 이동해 다시 여세요.")
                }
            }
        }
        return session
    }

    private fun attach(load: Boolean): GeckoSession {
        val owner = tab
        owner.session?.takeIf { it.isOpen }?.let {
            if (engine.session !== it) {
                detach()
                engine.setSession(it)
                it.setActive(foreground)
            }
            return it
        }
        detach()
        val session = newSession(owner)
        owner.session = session
        prepareBlocker()
        session.open(runtime)
        engine.setSession(session)
        session.setActive(foreground)
        if (load) {
            val state = owner.state
            if (state != null) session.restoreState(state)
            else owner.page?.let { session.loadUri(it.url) }
        }
        return session
    }

    private fun detach() {
        engine.session?.let {
            if (it.isOpen) it.setActive(false)
            engine.releaseSession()
        }
        pointer.reset()
    }

    private fun activate(index: Int) {
        if (active != index) detach()
        active = index
        tab.activatedAt = ++activationOrder
        controlsVisible = true
        if (tab.page != null) attach(load = true)
        render()
        if (tab.page == null) homeSearch.requestFocus() else engine.requestFocus()
    }

    private fun showPage() {
        if (tab.page == null) return
        attach(load = true)
        render()
        engine.requestFocus()
    }

    private fun openHome() {
        if (tab.page != null) {
            val blank = tabs.indexOfFirst { it.page == null && it.privateMode == tab.privateMode }
            if (blank >= 0) activate(blank) else addTab(privateMode = tab.privateMode)
        } else {
            homeSearch.requestFocus()
        }
    }

    private fun showControls() {
        pointer.reset()
        controlsVisible = true
        render()
        if (tab.page == null) homeSearch.requestFocus() else address.requestFocusFromTouch()
    }

    private fun addTab(privateMode: Boolean = false) {
        if (tabs.size >= MAX_TABS) {
            showStatus("열린 탭을 닫은 뒤 새 탭을 열 수 있어요.")
            return
        }
        tabs.add(Tab(privateMode = privateMode))
        activate(tabs.lastIndex)
    }

    private fun openLinkInTab(page: Page, privateMode: Boolean) {
        if (tabs.size >= MAX_TABS) {
            showStatus("열린 탭을 닫은 뒤 링크를 다시 여세요.")
            return
        }
        tabs.add(Tab(page, privateMode))
        activate(tabs.lastIndex)
    }

    private fun closeCurrent() {
        detach()
        val closed = tabs.removeAt(active)
        if (!closed.privateMode) closed.page?.let(data::rememberClosed)
        closed.session?.let { if (it.isOpen) it.close() }
        if (tabs.isEmpty()) tabs.add(Tab())
        activate(active.coerceAtMost(tabs.lastIndex))
    }

    private fun tabMenu() {
        val entries = tabs.mapIndexed { index, item ->
            val title = item.page?.title ?: "홈"
            val label = if (item.privateMode) "비공개: $title" else title
            (if (index == active) "현재 탭: $label" else label) to { activate(index) }
        }
        val commands = mutableListOf<Pair<String, () -> Unit>>(
            "새 탭" to { addTab() },
            "새 비공개 탭" to { addTab(privateMode = true) },
            "현재 탭 닫기" to ::closeCurrent,
        )
        if (data.recentlyClosed.isNotEmpty()) commands.add("최근 닫은 탭" to ::showClosedTabs)
        panels.show(
            "탭",
            sections = listOf(
                BrowserPanels.Section("열린 탭", entries),
                BrowserPanels.Section("탭 관리", commands),
            ),
            placement = BrowserPanels.Placement.MENU,
            focusIndex = active,
        )
    }

    private fun showClosedTabs() {
        panels.show("최근 닫은 탭", actions = data.recentlyClosed.map { page ->
            page.title to { reopenClosed(page) }
        })
    }

    private fun reopenClosed(page: Page) {
        if (tabs.size >= MAX_TABS) {
            showStatus("열린 탭을 닫은 뒤 다시 시도하세요.")
            return
        }
        data.forgetClosed(page)
        tabs.add(Tab(page))
        activate(tabs.lastIndex)
    }

    private fun menu() {
        val icons = mutableMapOf<String, Int>()
        fun action(title: String, icon: Int, callback: () -> Unit): Pair<String, () -> Unit> {
            icons[title] = icon
            return title to callback
        }
        val actions = buildList {
            add(action("새 탭", R.drawable.toolbar_add) { addTab() })
            add(action("새 비공개 탭", R.drawable.menu_private) { addTab(privateMode = true) })
            if (tab.page != null) {
                add(action("페이지에서 찾기", R.drawable.home_search, ::findInPage))
                add(action("페이지 도구", R.drawable.menu_tools, ::showPageTools))
            }
        }
        val library = BrowserPanels.Section("보관함", listOf(
            action("즐겨찾기", R.drawable.toolbar_star) { showPages("즐겨찾기", data.favorites) },
            action("방문 기록", R.drawable.menu_history) { showPages("방문 기록", data.history) },
            action("다운로드", R.drawable.menu_download, ::showDownloads),
        ))
        val browser = BrowserPanels.Section("브라우저", listOf(
            action("설정", R.drawable.menu_settings, ::settings),
            action(updater.label, R.drawable.toolbar_reload, updater::click),
        ))
        panels.show("브라우저 메뉴", actions = actions, sections = listOf(library, browser),
            placement = BrowserPanels.Placement.MENU, actionIcons = icons)
    }

    private fun showPageTools() {
        val actions = buildList {
            add("사이트 정보" to ::showSiteInfo)
            add((if (tab.desktop) "모바일 사이트" else "데스크톱 사이트") to ::toggleDesktop)
            add((if (controlsVisible) "전체 화면" else "도구 모음 표시") to ::toggleBrowserFullscreen)
            add((if (data.pointerMode) "웹 키 입력으로 전환" else "커서로 전환") to ::togglePointer)
            add("홈" to ::openHome)
            if (!tab.privateMode) {
                val saved = data.favorites.any { it.url == tab.page?.url }
                add((if (saved) "즐겨찾기 삭제" else "즐겨찾기 추가") to ::toggleFavorite)
            }
        }
        panels.show("페이지 도구", actions = actions, placement = BrowserPanels.Placement.MENU)
    }

    private val blockerLabel: String
        get() = blocker?.label ?: if (data.blockingEnabled) "uBO Lite 켜짐" else "uBO Lite 꺼짐"

    private fun settings() {
        panels.show("설정", sections = listOf(
            BrowserPanels.Section("화면 및 리모컨", listOf(
                ("웹페이지 글자 크기: " + data.textScale + "%") to ::showTextScale,
                (if (data.tvSafeArea) "TV 화면 여백 켜짐" else "TV 화면 여백 꺼짐") to {
                    data.tvSafeArea = !data.tvSafeArea
                    render()
                    settings()
                },
                (if (data.pointerMode) "방향키 동작: 커서" else "방향키 동작: 웹 키 입력") to {
                    data.pointerMode = !data.pointerMode
                    settings()
                },
            )),
            BrowserPanels.Section("개인정보", listOf(
                blockerLabel to {
                    val current = blocker
                    if (current == null) data.blockingEnabled = !data.blockingEnabled else current.toggle()
                    settings()
                },
                "방문 기록 지우기" to ::confirmClear,
            )),
            BrowserPanels.Section("앱", listOf(updater.label to updater::click, "정보" to ::about)),
        ))
    }

    private fun showTextScale() {
        panels.show("웹페이지 글자 크기", actions = TEXT_SCALES.map { scale ->
            val title = if (data.textScale == scale) "$scale% (사용 중)" else "$scale%"
            title to {
                data.textScale = scale
                if (blocker != null) applyTextScale()
                settings()
            }
        }, focusIndex = TEXT_SCALES.indexOf(data.textScale).coerceAtLeast(0))
    }

    private fun applyTextScale() {
        val scale = data.textScale
        val config = runtime.settings
        config.automaticFontSizeAdjustment = scale == 100
        if (scale != 100) config.fontSizeFactor = (scale / 100f) * resources.configuration.fontScale
    }

    private fun prepareBlocker() {
        if (blocker != null) return
        applyTextScale()
        blocker = ContentBlocker(runtime, data, ::refreshChrome).also { it.prepare() }
    }

    private fun toggleFavorite() {
        val page = tab.page ?: return
        if (tab.privateMode) return
        data.toggle(page)
        refreshChrome()
        showStatus(if (data.favorites.any { it.url == page.url }) "즐겨찾기에 저장했어요." else "즐겨찾기에서 삭제했어요.")
    }

    private fun reloadOrStop() {
        if (tab.page == null) return
        val session = tab.session?.takeIf { it.isOpen }
        if (session == null) showPage()
        else if (tab.loading) session.stop()
        else session.reload()
    }

    private fun showSiteInfo() {
        val page = tab.page ?: return
        val uri = runCatching { URI(page.url) }.getOrNull()
        val connection = when {
            uri?.scheme.equals("http", true) || tab.secure == false -> "보안 연결이 아니에요."
            tab.secure == true -> "보안 연결 (HTTPS)"
            else -> "연결 보안 상태를 확인하지 못했어요."
        }
        panels.show("사이트 정보", message = listOfNotNull(uri?.host, connection).joinToString("\n"),
            placement = BrowserPanels.Placement.MENU)
    }

    private fun toggleBrowserFullscreen() {
        if (tab.page == null) return
        if (controlsVisible) {
            controlsVisible = false
            showPage()
        } else showControls()
    }

    private fun togglePointer() {
        data.pointerMode = !data.pointerMode
        showStatus(if (data.pointerMode) "방향키로 커서를 움직입니다." else "방향키를 웹페이지로 전달합니다.")
        showPage()
    }

    private fun toggleDesktop() {
        if (tab.page == null) return
        tab.desktop = !tab.desktop
        val settings = tab.session?.settings
        settings?.userAgentMode = if (tab.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        settings?.viewportMode = if (tab.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
            else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        showPage()
        tab.session?.reload()
    }

    private fun findInPage() {
        if (tab.page == null) return
        val owner = tab
        val finder = attach(load = true).finder
        val input = EditText(this).apply {
            setSingleLine(true)
            hint = "찾을 단어"
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        val result = label("", 13f).apply { visibility = View.GONE }
        var previous = ""
        var request = 0
        val search: (Boolean) -> Unit = { backwards ->
            val query = input.text.toString().trim()
            if (query.isNotEmpty()) {
                val id = ++request
                val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0
                finder.find(query.takeUnless { it == previous }, flags).accept({ match ->
                    if (owner === tab && id == request && result.isAttachedToWindow) {
                        result.visibility = View.VISIBLE
                        result.text = when {
                            match == null || !match.found -> "일치하는 텍스트가 없어요."
                            match.total <= 0 -> "${match.current}번째 일치"
                            else -> "${match.current} / ${match.total}"
                        }
                    }
                }, {
                    if (id == request && result.isAttachedToWindow) {
                        result.visibility = View.VISIBLE
                        result.text = "페이지에서 찾지 못했어요."
                    }
                })
                previous = query
            }
        }
        input.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            search(false)
            true
        }
        panels.show(
            "페이지에서 찾기",
            actions = listOf("이전 일치" to { search(true) }, "다음 일치" to { search(false) }),
            input = input,
            feedback = result,
            placement = BrowserPanels.Placement.FIND,
            cancelAction = { finder.clear() },
        )
    }

    private fun showDownloads() = showDownloadPage(0)

    private fun showDownloadPage(page: Int) {
        val files = downloads.files()
        val lastPage = ((files.size - 1).coerceAtLeast(0)) / 12
        val current = page.coerceIn(0, lastPage)
        val message = when {
            downloads.busy -> "파일을 내려받고 있어요."
            files.isEmpty() -> "저장된 파일이 없어요."
            else -> null
        }
        val actions = files.drop(current * 12).take(12).map { file ->
            "${file.name} (${downloads.size(file)})" to { showDownload(file, current) }
        }.toMutableList()
        if (current > 0) actions.add("이전 페이지" to { showDownloadPage(current - 1) })
        if (current < lastPage) actions.add("다음 페이지" to { showDownloadPage(current + 1) })
        panels.show("다운로드", message = message, actions = actions)
    }

    private fun showDownload(file: File, page: Int) {
        panels.show(
            file.name,
            actions = listOf(
                (if (downloads.isApk(file)) "설치 요청" else "파일 열기") to { downloads.open(file) },
                "삭제" to { confirmDownloadDelete(file, page) },
                "목록으로" to { showDownloadPage(page) },
            ),
        )
    }

    private fun confirmDownloadDelete(file: File, page: Int) {
        panels.show(
            "다운로드 파일을 지울까요?",
            message = file.name,
            actions = listOf("지우기" to {
                downloads.delete(file)
                showDownloadPage(page)
            }),
            closeLabel = "취소",
            focusClose = true,
        )
    }

    private fun showPages(title: String, pages: List<Page>, index: Int = 0) {
        val last = (pages.size - 1).coerceAtLeast(0) / 12
        val actions = buildList {
            pages.drop(index * 12).take(12).forEach { page ->
                add(page.title.ifBlank { page.url } to { navigate(page) })
            }
            if (index > 0) add("이전 페이지" to { showPages(title, pages, index - 1) })
            if (index < last) add("다음 페이지" to { showPages(title, pages, index + 1) })
        }
        panels.show(title, message = when {
            pages.isEmpty() -> "저장된 페이지가 없어요."
            last > 0 -> "페이지 " + (index + 1) + " / " + (last + 1)
            else -> null
        }, actions = actions)
    }

    private fun confirmClear() {
        panels.show(
            "방문 기록을 지울까요?",
            message = "열린 탭과 로그인 정보는 유지돼요.",
            actions = listOf("지우기" to {
                data.clearHistory()
                if (tab.page == null) populateHome()
            }),
            closeLabel = "취소",
            focusClose = true,
        )
    }

    private fun about() {
        panels.show(
            "GeckoViewTV",
            message = "GeckoView 기반 Android TV 브라우저\n${blockerLabel}\n\nuBlock Origin Lite (Raymond Hill, GPL-3.0)",
            actions = listOf("확장 소스" to {
                navigate(Page("https://github.com/uBlockOrigin/uBOL-home"))
            }),
        )
    }

    private fun updateFullscreen() {
        render()
        if (tab.fullscreen) engine.requestFocus()
    }

    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun keyboardVisible() =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && !keyboardVisible()) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                when {
                    panels.isOpen -> panels.dismiss()
                    tab.fullscreen -> tab.session?.exitFullScreen()
                    tab.page != null -> showControls()
                }
            }
            return true
        }
        if (panels.isOpen) {
            if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
                if (event.action == KeyEvent.ACTION_UP) panels.dismiss()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (browserShortcut(event) || handleChannelScroll(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) menu()
            return true
        }
        if (tab.page != null && currentFocus?.parent === pageToolbar && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
            event.action == KeyEvent.ACTION_DOWN
        ) {
            showPage()
            return true
        }
        if (engine.hasFocus() && tab.page != null && !keyboardVisible() && data.pointerMode && pointer.key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun handleChannelScroll(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP -> -1
            KeyEvent.KEYCODE_CHANNEL_DOWN -> 1
            else -> return false
        }
        if (tab.page == null || keyboardVisible()) return false
        val session = engine.session ?: return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            val step = if (event.repeatCount == 0) 0.52 else 0.20
            session.panZoomController.scrollBy(
                ScreenLength.fromPixels(0.0),
                ScreenLength.fromPixels(engine.height * step * direction),
            )
        }
        return true
    }

    private fun browserShortcut(event: KeyEvent): Boolean {
        if (event.isAltPressed || event.isMetaPressed) return false
        val shortcut: () -> Unit = when {
            event.keyCode == KeyEvent.KEYCODE_F6 -> {
                { if (engine.hasFocus() || tab.page == null) showControls() else showPage() }
            }
            event.keyCode == KeyEvent.KEYCODE_F5 -> ::reloadOrStop
            event.keyCode == KeyEvent.KEYCODE_F11 -> ::toggleBrowserFullscreen
            !event.isCtrlPressed -> return false
            event.keyCode == KeyEvent.KEYCODE_L -> ::editAddress
            event.keyCode == KeyEvent.KEYCODE_T -> if (event.isShiftPressed) {
                { data.recentlyClosed.firstOrNull()?.let(::reopenClosed) }
            } else {
                { addTab(privateMode = tab.privateMode) }
            }
            event.keyCode == KeyEvent.KEYCODE_W -> ::closeCurrent
            event.keyCode == KeyEvent.KEYCODE_F -> ::findInPage
            event.keyCode == KeyEvent.KEYCODE_R -> ::reloadOrStop
            event.keyCode == KeyEvent.KEYCODE_TAB -> {
                { activate(Math.floorMod(active + if (event.isShiftPressed) -1 else 1, tabs.size)) }
            }
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) shortcut()
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!panels.isOpen && engine.hasFocus() && tab.page != null && !keyboardVisible() &&
            data.pointerMode && pointer.motion(event)
        ) return true
        return super.dispatchGenericMotionEvent(event)
    }

    @Deprecated("Activity handles Android TV’s BACK key")
    override fun onBackPressed() {
        when {
            panels.isOpen -> panels.dismiss()
            tab.fullscreen -> tab.session?.exitFullScreen()
            !controlsVisible || (tab.page != null && engine.hasFocus()) -> showControls()
            tab.canBack -> tab.session?.goBack()
            tab.page != null || tabs.size > 1 -> closeCurrent()
            else -> super.onBackPressed()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
            if (::pointer.isInitialized && tabs.isNotEmpty()) {
                pointer.showOnPage(!panels.isOpen && engine.hasFocus() && tab.page != null && data.pointerMode)
            }
        } else if (::pointer.isInitialized) pointer.reset()
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        engine.session?.takeIf { it.isOpen }?.setActive(true)
        updater.resume()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (tabs.isEmpty() || level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) return
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        tabs.filter { it !== tab && !it.privateMode && !it.fullscreen && it.state != null }
            .forEach { owner ->
                val session = owner.session?.takeIf { it.isOpen } ?: return@forEach
                if (session === engine.session || owner.loading) return@forEach
                owner.session = null
                owner.secure = null
                session.close()
            }
    }

    override fun onPause() {
        if (tabs.isNotEmpty()) {
            val pages = tabs.filterNot { it.privateMode }.mapNotNull { it.page }
            data.storeTabs(tab.takeUnless { it.privateMode }?.page, pages)
        }
        foreground = false
        engine.session?.takeIf { it.isOpen }?.setActive(false)
        pointer.reset()
        super.onPause()
    }

    override fun onDestroy() {
        panels.close()
        pointer.reset()
        downloads.close()
        updater.close()
        detach()
        tabs.forEach { item -> item.session?.let { if (it.isOpen) it.close() } }
        super.onDestroy()
    }

    private fun full() = FrameLayout.LayoutParams(-1, -1)
    private fun dp(value: Int): Int = (resources.displayMetrics.density * value + 0.5f).toInt()
    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(INK)
    }

    private fun button(value: String, click: () -> Unit) = Button(this).apply {
        text = value
        textSize = 15f
        isAllCaps = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), 0, dp(10), 0)
        minimumHeight = 0
        minHeight = 0
        isFocusable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), rounded(CANVAS))
            addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, divider = true))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS))
            addState(intArrayOf(), rounded(PANEL, divider = true))
        }
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(MUTED, CANVAS, CANVAS, INK),
        ))
        setOnClickListener { click() }
    }

    private fun iconButton(icon: Int, title: String, click: () -> Unit) = ImageButton(this).apply {
        isFocusable = true
        scaleType = ImageView.ScaleType.CENTER
        setPadding(0, 0, 0, 0)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, radius = 22))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS, radius = 22))
            addState(intArrayOf(), rounded(Color.TRANSPARENT, radius = 22))
        }
        imageTintList = ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_focused),
                intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(MUTED, CANVAS, CANVAS, INK),
        )
        updateIcon(this, icon, title)
        setOnClickListener { click() }
    }

    private fun updateIcon(button: ImageButton, icon: Int, title: String) {
        if (button.tag != icon) {
            button.tag = icon
            button.setImageResource(icon)
        }
        if (button.contentDescription != title) button.contentDescription = title
    }

    private fun rounded(color: Int, divider: Boolean = false, radius: Int = 9) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (divider) setStroke(dp(1), if (color == FOCUS) INK else STROKE)
    }

    private fun tabSurface(color: Int) = GradientDrawable().apply {
        setColor(color)
        val top = dp(10).toFloat()
        cornerRadii = floatArrayOf(top, top, top, top, 0f, 0f, 0f, 0f)
    }

    private fun showStatus(message: String) = panels.showStatus(message)

    private companion object {
        const val MAX_TABS = 8
        val TEXT_SCALES = listOf(100, 115, 130, 150)
        val CANVAS = Color.rgb(25, 25, 25)
        val PRIVATE_RAIL = Color.rgb(53, 53, 53)
        val TAB_RAIL = Color.rgb(19, 19, 19)
        val TAB_ACTIVE = Color.rgb(24, 24, 24)
        val RAIL = Color.rgb(40, 40, 40)
        val PANEL = Color.rgb(36, 36, 36)
        val TILE = Color.rgb(43, 43, 43)
        val FOCUS = Color.rgb(239, 239, 239)
        val STROKE = Color.rgb(53, 53, 53)
        val INK = Color.rgb(245, 245, 245)
        val MUTED = Color.rgb(189, 189, 189)
    }
}
