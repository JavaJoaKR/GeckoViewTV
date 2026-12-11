package kr.javajoa.geckoviewtv

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    private var orientationStateFromPage = false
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
    private lateinit var blocker: ContentBlocker
    private lateinit var engine: GeckoView
    private lateinit var pointer: RemotePointer
    private lateinit var chrome: LinearLayout
    private lateinit var home: ScrollView
    private lateinit var homeRows: LinearLayout
    private lateinit var tabStrip: LinearLayout
    private lateinit var tabChips: LinearLayout
    private var drawnTabLabels: List<Pair<Int, String>> = emptyList()
    private var drawnActive = -1
    private lateinit var homeHeader: LinearLayout
    private lateinit var pageToolbar: LinearLayout
    private lateinit var masthead: TextView
    private lateinit var homeSearch: Button
    private lateinit var address: Button
    private lateinit var back: ImageButton
    private lateinit var forward: ImageButton
    private lateinit var resume: Button
    private lateinit var tabsButton: Button
    private lateinit var favorite: Button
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
        blocker = ContentBlocker(runtime, data, ::refreshChrome)
        blocker.prepare()
        activate(0)
        updater = BrowserUpdater(this, ::showStatus)
        updater.check()
    }

    private fun setup() {
        root = FrameLayout(this)
        browser = FrameLayout(this).apply { setBackgroundColor(CANVAS) }
        root.addView(browser, full())
        engine = GeckoView(this).apply {
            id = View.generateViewId()
            isFocusableInTouchMode = true
        }
        pointer = RemotePointer(this, engine)
        browser.addView(engine, full())
        browser.addView(pointer, full())

        homeRows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(18), dp(28), dp(30))
        }
        home = ScrollView(this).apply {
            addView(homeRows)
            setBackgroundColor(CANVAS)
            isFillViewport = true
            clipToPadding = false
        }

        chrome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        tabStrip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(7), dp(16), dp(7))
            setBackgroundColor(TAB_RAIL)
        }
        tabChips = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        tabStrip.addView(tabChips)
        val newTab = iconButton(R.drawable.toolbar_add, "새 탭 추가") { addTab(privateMode = tab.privateMode) }
        tabStrip.addView(newTab, LinearLayout.LayoutParams(dp(44), dp(43)).apply { marginStart = dp(5) })
        tabStrip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        tabsButton = button("탭", ::tabMenu)
        val menu = button("메뉴", ::menu)
        tabStrip.addView(tabsButton, LinearLayout.LayoutParams(dp(78), dp(43)))
        tabStrip.addView(menu, LinearLayout.LayoutParams(dp(67), dp(43)).apply { marginStart = dp(5) })
        chrome.addView(tabStrip, LinearLayout.LayoutParams(-1, -2))

        masthead = label("GeckoViewTV", 38f).apply {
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
            addView(mark, LinearLayout.LayoutParams(dp(60), dp(60)).apply { marginEnd = dp(14) })
            addView(masthead, LinearLayout.LayoutParams(-2, -2))
        }
        homeSearch = button("주소 또는 검색어", ::editAddress).apply {
            styleAddress(home = true)
        }
        homeHeader = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(40), dp(20), dp(18))
            addView(wordmark, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(23) })
            addView(homeSearch, LinearLayout.LayoutParams(-1, dp(58)))
        }
        chrome.addView(homeHeader, LinearLayout.LayoutParams(-1, -2))

        pageToolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(RAIL)
        }
        fun <T : View> addToolbarButton(control: T, width: Int): T {
            val params = LinearLayout.LayoutParams(dp(width), dp(45)).apply { marginEnd = dp(5) }
            pageToolbar.addView(control, params)
            return control
        }
        back = addToolbarButton(iconButton(R.drawable.toolbar_back, "뒤로") { tab.session?.goBack() }, 46)
        forward = addToolbarButton(iconButton(R.drawable.toolbar_forward, "앞으로") { tab.session?.goForward() }, 46)
        addToolbarButton(iconButton(R.drawable.toolbar_home, "홈", ::openHome), 47)
        address = button("주소 또는 검색어", ::editAddress).apply { styleAddress(home = false) }
        pageToolbar.addView(address, LinearLayout.LayoutParams(0, dp(47), 1f).apply { marginEnd = dp(6) })
        favorite = addToolbarButton(button("즐겨찾기") {
            tab.page?.let {
                data.toggle(it)
                refreshChrome()
            }
        }, 79)
        resume = addToolbarButton(button("페이지", ::showPage), 75)
        chrome.addView(pageToolbar)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(INK)
        }
        chrome.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(chrome)
            addView(home, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        browser.addView(overlay, full())
        panels = BrowserPanels(root, browser, ::button, ::label)
        setContentView(root)
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) {
                val onHome = tab.page == null
                layoutInsets(onHome)
                if (onHome) populateHome()
            }
        }
    }

    private fun render() {
        val isHome = tab.page == null
        homeHeader.visibility = if (isHome) View.VISIBLE else View.GONE
        pageToolbar.visibility = if (isHome) View.GONE else View.VISIBLE
        masthead.text = if (tab.privateMode) "비공개 탭" else "GeckoViewTV"
        layoutInsets(isHome)
        chrome.visibility = if (isHome || controlsVisible) View.VISIBLE else View.GONE
        home.visibility = if (isHome) View.VISIBLE else View.GONE
        engine.visibility = if (isHome) View.INVISIBLE else View.VISIBLE
        pointer.showOnPage(!isHome && !controlsVisible)
        if (isHome) populateHome()
        homeSearch.nextFocusDownId = if (isHome) firstHomeAction else View.NO_ID
        if (!isHome && !controlsVisible) engine.requestFocus()
        refreshChrome()
    }

    private fun layoutInsets(onHome: Boolean) {
        if (!onHome) return
        val inset = maxOf(dp(24), (root.width - dp(940)) / 2)
        if (homeRows.paddingLeft != inset) homeRows.setPadding(inset, dp(12), inset, dp(30))
        val searchWidth = (root.width - dp(40)).coerceIn(dp(180), dp(660))
        val params = homeSearch.layoutParams as LinearLayout.LayoutParams
        if (params.width != searchWidth) {
            params.width = searchWidth
            homeSearch.layoutParams = params
        }
    }

    private fun drawTabs() {
        val viewport = resources.configuration.screenWidthDp
        val capacity = if (viewport >= 740) 4 else if (viewport >= 520) 2 else 1
        val start = (active - 1).coerceIn(0, (tabs.size - capacity).coerceAtLeast(0))
        val shown = tabs.withIndex().drop(start).take(capacity).map { (index, item) ->
            val title = item.page?.title ?: if (item.privateMode) "비공개 탭" else "새 탭"
            index to title
        }
        if (drawnTabLabels == shown && drawnActive == active) return
        val restoreFocus = tabChips.findFocus() != null
        drawnTabLabels = shown
        drawnActive = active
        tabChips.removeAllViews()
        val width = if (viewport >= 740) 149 else if (viewport >= 520) 115 else 91
        for ((index, title) in shown) {
            val selected = index == active
            val chip = button(title) { if (!selected) activate(index) }.apply {
                isSelected = selected
                contentDescription = if (selected) "현재 탭 · $title" else title
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS))
                    addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS))
                    addState(intArrayOf(), rounded(if (selected) TAB_ACTIVE else TAB_RAIL))
                }
            }
            tabChips.addView(chip, LinearLayout.LayoutParams(dp(width), dp(43)).apply { marginEnd = dp(5) })
            if (selected && restoreFocus) chip.requestFocus()
        }
    }

    private fun Button.styleAddress(home: Boolean) {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textSize = if (home) 19f else 17f
        isFocusableInTouchMode = true
        setPadding(dp(17), 0, dp(15), 0)
        compoundDrawablePadding = dp(11)
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.home_search, 0, 0, 0)
        compoundDrawableTintList = addressColors()
        setTextColor(addressColors())
        background = StateListDrawable().apply {
            val radius = if (home) 28 else 18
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
        address.text = tab.page?.url ?: "주소 또는 검색어"
        back.isEnabled = tab.canBack
        forward.isEnabled = tab.canForward
        favorite.isEnabled = tab.page != null && !tab.privateMode
        favorite.text = if (data.favorites.any { it.url == tab.page?.url }) "저장됨" else "즐겨찾기"
        resume.isEnabled = tab.page != null
        tabsButton.text = "탭 · ${tabs.size}"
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
        val columns = when {
            home.width >= dp(760) -> 4
            home.width >= dp(440) -> 3
            else -> 2
        }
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
                homeRows.addView(row, LinearLayout.LayoutParams(-1, dp(55)).apply { bottomMargin = dp(6) })
            }
        }
    }

    private fun addHomeHeading(title: String) {
        homeRows.addView(label(title, 21f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(4), 0, dp(10))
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
                val params = LinearLayout.LayoutParams(0, dp(78), 1f).apply {
                    if (column > 0) marginStart = dp(8)
                }
                row.addView(items.getOrNull(column) ?: View(this), params)
            }
            homeRows.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun homeTile(page: Page, onClick: () -> Unit): Button {
        val host = runCatching { URI(page.url).host }.getOrNull()
        val title = page.title.ifBlank { host ?: page.url }
        val caption = if (host == null || title == host || title == page.url) title else "$title\n$host"
        return homeAction(caption, onClick).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            textSize = 16f
            maxLines = 2
            setPadding(dp(13), dp(5), dp(11), dp(5))
        }
    }

    private fun siteTile(title: String, icon: Int, onClick: () -> Unit) = homeAction(title, onClick).apply {
        val glyph = getDrawable(icon)?.mutate()
        glyph?.setBounds(0, 0, dp(30), dp(30))
        setCompoundDrawablesRelative(null, glyph, null, null)
        compoundDrawableTintList = addressColors()
        compoundDrawablePadding = dp(5)
        setPadding(dp(8), dp(9), dp(8), dp(8))
        textSize = 16f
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
        val suggestions = if (tab.page == null && !tab.privateMode) data.quickLinks().map { page ->
            page.title to {
                panels.dismiss()
                navigate(page)
            }
        } else emptyList()
        panels.show(
            "주소 또는 검색어",
            actions = listOf("열기" to ::submit) + suggestions,
            input = input,
            closeLabel = "취소",
        )
    }

    private fun navigate(page: Page) {
        tab.pageBeforeNavigation = tab.page
        tab.page = page
        tab.progress = 0
        controlsVisible = false
        val session = attach(load = false)
        render()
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
                if (url != null && webUrl(url) && url != owner.page?.url) owner.page = Page(url)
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
                    if (request.hasUserGesture && owner === tab) engine.post { if (owner === tab) navigate(Page(request.uri)) }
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
                if (owner === tab) refreshProgress()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                owner.progress = progress
                if (owner === tab) refreshProgress()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                owner.progress = 100
                if (success) {
                    owner.pageBeforeNavigation = null
                    if (!owner.privateMode) owner.page?.let(data::remember)
                }
                if (owner === tab) refreshProgress()
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) owner.page = owner.page?.copy(title = title.take(260))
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
                if (owner === tab) {
                    detach()
                    controlsVisible = true
                    render()
                    address.requestFocus()
                    showStatus("페이지가 중단됐어요. 페이지 버튼을 눌러 다시 여세요.")
                }
                owner.session = null
                owner.fullscreen = false
                if (session.isOpen) session.close()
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
                it.setActive(true)
            }
            return it
        }
        detach()
        val session = newSession(owner)
        owner.session = session
        session.open(runtime)
        engine.setSession(session)
        if (load) owner.page?.let { session.loadUri(it.url) }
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
        detach()
        active = index
        tab.activatedAt = ++activationOrder
        controlsVisible = tab.page == null
        if (tab.page != null) attach(load = true)
        updateFullscreen()
        render()
        if (controlsVisible) homeSearch.requestFocus()
    }

    private fun showPage() {
        if (tab.page == null) return
        attach(load = true)
        controlsVisible = false
        render()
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
        address.requestFocus()
    }

    private fun addTab(privateMode: Boolean = false) {
        if (tabs.size >= MAX_TABS) {
            showStatus("열린 탭을 닫은 뒤 새 탭을 열 수 있어요.")
            return
        }
        tabs.add(Tab(privateMode = privateMode))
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
            val label = if (item.privateMode) "비공개 · $title" else title
            (if (index == active) "현재 탭 · $label" else label) to { activate(index) }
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
        val groups = buildList {
            if (tab.page != null) {
                add(BrowserPanels.Section("현재 페이지", listOf(
                    "새로고침" to { tab.session?.reload() },
                    "페이지에서 찾기" to ::findInPage,
                    (if (tab.desktop) "모바일 사이트" else "데스크톱 사이트") to ::toggleDesktop,
                )))
            }
            add(BrowserPanels.Section("보관함", listOf(
                "즐겨찾기" to { showPages("즐겨찾기", data.favorites) },
                "방문 기록" to { showPages("방문 기록", data.history) },
                "다운로드" to ::showDownloads,
            )))
            add(BrowserPanels.Section("설정", listOf(
                blocker.label to {
                    blocker.toggle()
                    showStatus(blocker.label)
                },
                "방문 기록 지우기" to ::confirmClear,
                updater.label to updater::click,
                "정보" to ::about,
            )))
        }
        panels.show("브라우저 메뉴", sections = groups)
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
        val result = label("", 15f)
        var previous = ""
        var request = 0
        val search: (Boolean) -> Unit = { backwards ->
            val query = input.text.toString().trim()
            if (query.isNotEmpty()) {
                val id = ++request
                val flags = if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0
                finder.find(query.takeUnless { it == previous }, flags).accept({ match ->
                    if (owner === tab && id == request && result.isAttachedToWindow) {
                        result.text = when {
                            match == null || !match.found -> "일치하는 텍스트가 없어요."
                            match.total <= 0 -> "${match.current}번째 일치"
                            else -> "${match.current} / ${match.total}"
                        }
                    }
                }, {
                    if (id == request && result.isAttachedToWindow) result.text = "페이지에서 찾지 못했어요."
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
            actions = listOf("다음 일치" to { search(false) }, "이전 일치" to { search(true) }),
            input = input,
            feedback = result,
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
            "${file.name} · ${downloads.size(file)}" to { showDownload(file, current) }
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

    private fun showPages(title: String, pages: List<Page>) {
        panels.show(title, message = if (pages.isEmpty()) "저장된 페이지가 없어요." else null,
            actions = pages.map { page -> page.title to { navigate(page) } })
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
            message = "GeckoView 기반 Android TV 브라우저\n${blocker.label}\n\nuBlock Origin Lite · Raymond Hill · GPL-3.0",
            actions = listOf("확장 소스" to {
                navigate(Page("https://github.com/uBlockOrigin/uBOL-home"))
            }),
        )
    }

    private fun updateFullscreen() {
        if (orientationStateFromPage == tab.fullscreen) return
        orientationStateFromPage = tab.fullscreen
        if (tab.fullscreen) controlsVisible = false
        render()
    }

    private fun hideSystemBars() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun keyboardVisible() =
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (panels.isOpen) {
            if (event.keyCode == KeyEvent.KEYCODE_MENU) {
                if (event.action == KeyEvent.ACTION_UP) panels.dismiss()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (browserShortcut(event) || handleChannelScroll(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
            if (tab.page != null && !controlsVisible) showControls() else menu()
            return true
        }
        if (tab.page != null && controlsVisible && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
            event.action == KeyEvent.ACTION_DOWN && currentFocus !== address && currentFocus?.parent === pageToolbar
        ) {
            showPage()
            return true
        }
        if (!controlsVisible && tab.page != null && !keyboardVisible() && pointer.key(event)) return true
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
        if (!event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
        val shortcut: () -> Unit = when (event.keyCode) {
            KeyEvent.KEYCODE_L -> ::editAddress
            KeyEvent.KEYCODE_T -> if (event.isShiftPressed) {
                { data.recentlyClosed.firstOrNull()?.let(::reopenClosed) }
            } else {
                { addTab(privateMode = tab.privateMode) }
            }
            KeyEvent.KEYCODE_W -> ::closeCurrent
            KeyEvent.KEYCODE_F -> ::findInPage
            else -> return false
        }
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) shortcut()
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!panels.isOpen && !controlsVisible && tab.page != null && !keyboardVisible() && pointer.motion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    @Deprecated("Activity handles Android TV’s BACK key")
    override fun onBackPressed() {
        when {
            panels.isOpen -> panels.dismiss()
            tab.fullscreen -> tab.session?.exitFullScreen()
            !controlsVisible -> showControls()
            tab.canBack -> tab.session?.goBack()
            tab.page != null || tabs.size > 1 -> closeCurrent()
            else -> super.onBackPressed()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
        else if (::pointer.isInitialized) pointer.reset()
    }

    override fun onResume() {
        super.onResume()
        updater.resume()
    }

    override fun onPause() {
        if (tabs.isNotEmpty()) {
            val pages = tabs.filterNot { it.privateMode }.mapNotNull { it.page }
            data.storeTabs(tab.takeUnless { it.privateMode }?.page, pages)
        }
        pointer.reset()
        super.onPause()
    }

    override fun onDestroy() {
        panels.dismiss()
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
        background = controlBackground()
        setTextColor(controlColors())
        setOnClickListener { click() }
    }

    private fun iconButton(icon: Int, label: String, click: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        contentDescription = label
        scaleType = ImageView.ScaleType.CENTER
        setPadding(0, 0, 0, 0)
        isFocusable = true
        background = controlBackground()
        imageTintList = controlColors()
        setOnClickListener { click() }
    }

    private fun controlBackground() = StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), rounded(CANVAS))
        addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS, divider = true))
        addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS))
        addState(intArrayOf(), rounded(PANEL, divider = true))
    }

    private fun controlColors() = ColorStateList(
        arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_focused),
            intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(MUTED, CANVAS, CANVAS, INK),
    )

    private fun rounded(color: Int, divider: Boolean = false, radius: Int = 9) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (divider) setStroke(dp(1), if (color == FOCUS) INK else STROKE)
    }

    private fun showStatus(message: String) = panels.showStatus(message)

    private companion object {
        const val MAX_TABS = 8
        val CANVAS = Color.rgb(14, 14, 14)
        val TAB_RAIL = Color.rgb(21, 21, 21)
        val TAB_ACTIVE = Color.rgb(45, 45, 45)
        val RAIL = Color.rgb(22, 22, 22)
        val PANEL = Color.rgb(32, 32, 32)
        val FOCUS = Color.rgb(239, 239, 239)
        val STROKE = Color.rgb(53, 53, 53)
        val INK = Color.rgb(245, 245, 245)
        val MUTED = Color.rgb(189, 189, 189)
    }
}
