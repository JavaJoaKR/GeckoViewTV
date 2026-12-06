package kr.javajoa.geckoviewtv

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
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

class BrowserActivity : Activity() {
    private class Tab(var page: Page? = null) {
        var session: GeckoSession? = null
        var canBack = false
        var canForward = false
        var progress = 100
        var desktop = false
        var fullscreen = false
    }

    private val tabs = mutableListOf<Tab>()
    private var active = 0
    private val tab get() = tabs[active]
    private var controlsVisible = true
    private var orientationStateFromPage = false
    private lateinit var root: FrameLayout
    private lateinit var browser: FrameLayout
    private lateinit var panels: BrowserPanels
    private var homeFavorites: List<Page>? = null
    private var homeHistory: List<Page>? = null
    private lateinit var updater: BrowserUpdater
    private lateinit var data: BrowserData
    private lateinit var blocker: ContentBlocker
    private lateinit var engine: GeckoView
    private lateinit var pointer: RemotePointer
    private lateinit var chrome: LinearLayout
    private lateinit var home: ScrollView
    private lateinit var homeRows: LinearLayout
    private lateinit var address: Button
    private lateinit var back: Button
    private lateinit var forward: Button
    private lateinit var resume: Button
    private lateinit var tabsButton: Button
    private lateinit var favorite: Button
    private lateinit var progress: ProgressBar
    private val runtime by lazy { GeckoRuntime.getDefault(applicationContext) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        data = BrowserData(this)
        setup()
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
            setPadding(dp(48), dp(20), dp(48), dp(32))
        }
        home = ScrollView(this).apply {
            addView(homeRows)
            setBackgroundColor(CANVAS)
            isFillViewport = true
            clipToPadding = false
        }

        chrome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(RAIL)
            setPadding(dp(36), dp(12), dp(36), dp(10))
        }
        address = button("주소 또는 검색어", ::editAddress)
        chrome.addView(address, LinearLayout.LayoutParams(-1, dp(46)))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(title: String, callback: () -> Unit) = button(title, callback).also {
            val params = LinearLayout.LayoutParams(0, dp(44), 1f)
            params.setMargins(dp(4), dp(6), dp(4), 0)
            actions.addView(it, params)
        }
        action("홈") { openHome() }
        back = action("뒤로") { tab.session?.goBack() }
        forward = action("앞으로") { tab.session?.goForward() }
        resume = action("페이지", ::showPage)
        favorite = action("즐겨찾기") {
            tab.page?.let {
                data.toggle(it)
                refreshChrome()
            }
        }
        tabsButton = action("탭", ::tabMenu)
        action("메뉴", ::menu)
        chrome.addView(actions)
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
    }

    private fun render() {
        val isHome = tab.page == null
        chrome.visibility = if (isHome || controlsVisible) View.VISIBLE else View.GONE
        home.visibility = if (isHome) View.VISIBLE else View.GONE
        engine.visibility = if (isHome) View.INVISIBLE else View.VISIBLE
        pointer.visibility = if (isHome || controlsVisible) View.GONE else View.VISIBLE
        if (isHome) populateHome()
        else if (!controlsVisible) engine.requestFocus()
        refreshChrome()
    }

    private fun refreshChrome() {
        if (tabs.isEmpty() || chrome.visibility != View.VISIBLE) return
        address.text = tab.page?.url ?: "주소 또는 검색어"
        back.isEnabled = tab.canBack
        forward.isEnabled = tab.canForward
        favorite.isEnabled = tab.page != null
        favorite.text = if (data.favorites.any { it.url == tab.page?.url }) "저장됨" else "즐겨찾기"
        resume.isEnabled = tab.page != null
        tabsButton.text = "탭 · ${tabs.size}"
        refreshProgress()
    }

    private fun refreshProgress() {
        if (chrome.visibility != View.VISIBLE) return
        progress.visibility = if (tab.progress < 100 && tab.page != null) View.VISIBLE else View.INVISIBLE
        if (progress.progress != tab.progress) progress.progress = tab.progress
    }

    private fun populateHome() {
        if (homeFavorites === data.favorites && homeHistory === data.history) return
        homeFavorites = data.favorites
        homeHistory = data.history
        homeRows.removeAllViews()
        homeRows.addView(label("GeckoViewTV", 29f))
        addHomeSection("즐겨찾기", data.favorites, "페이지 메뉴에서 즐겨찾기를 추가할 수 있어요.")
        addHomeSection("최근 방문", data.history, "최근에 방문한 페이지가 여기에 표시돼요.")
    }

    private fun addHomeSection(title: String, pages: List<Page>, empty: String) {
        val heading = label(title, 19f).apply { setPadding(0, dp(16), 0, dp(6)) }
        homeRows.addView(heading)
        if (pages.isEmpty()) {
            homeRows.addView(label(empty, 14f).apply { setTextColor(MUTED) })
            return
        }
        pages.take(10).forEach { page ->
            val row = button(page.title.ifBlank { page.url }) { navigate(page) }
            val params = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(5) }
            homeRows.addView(row, params)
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
            val keyboardEnter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP
            if (action != EditorInfo.IME_ACTION_GO && !keyboardEnter) return@setOnEditorActionListener false
            submit()
            true
        }
        panels.show("주소 또는 검색어", actions = listOf("열기" to ::submit, "취소" to { panels.dismiss() }), input = input, closeLabel = null)
    }

    private fun navigate(page: Page) {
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
                if (success) owner.page?.let(data::remember)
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
        controlsVisible = tab.page == null
        if (tab.page != null) attach(load = true)
        updateFullscreen()
        render()
        if (controlsVisible) address.requestFocus()
    }

    private fun showPage() {
        if (tab.page == null) return
        attach(load = true)
        controlsVisible = false
        render()
    }

    private fun openHome() {
        if (tab.page != null) {
            val blank = tabs.indexOfFirst { it.page == null }
            if (blank >= 0) activate(blank) else addTab()
        } else {
            address.requestFocus()
        }
    }

    private fun showControls() {
        pointer.reset()
        controlsVisible = true
        render()
        address.requestFocus()
    }

    private fun addTab() {
        if (tabs.size >= MAX_TABS) {
            showStatus("열린 탭을 닫은 뒤 새 탭을 열 수 있어요.")
            return
        }
        tabs.add(Tab())
        activate(tabs.lastIndex)
    }

    private fun closeCurrent() {
        detach()
        tabs.removeAt(active).session?.let { if (it.isOpen) it.close() }
        if (tabs.isEmpty()) tabs.add(Tab())
        activate(active.coerceAtMost(tabs.lastIndex))
    }

    private fun tabMenu() {
        val entries = tabs.mapIndexed { index, item ->
            (item.page?.title ?: "홈") to { activate(index) }
        }
        panels.show("탭", actions = entries + listOf("새 탭" to ::addTab, "현재 탭 닫기" to ::closeCurrent))
    }

    private fun menu() {
        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "새로고침" to { tab.session?.reload() },
            (if (tab.desktop) "모바일 사이트" else "데스크톱 사이트") to ::toggleDesktop,
            "즐겨찾기" to { showPages("즐겨찾기", data.favorites) },
            "방문 기록" to { showPages("방문 기록", data.history) },
            blocker.label to {
                blocker.toggle()
                showStatus(blocker.label)
            },
            updater.label to updater::click,
            "방문 기록 지우기" to ::confirmClear,
            "정보" to ::about,
        )
        if (tab.page == null) actions.subList(0, 2).clear()
        panels.show("브라우저 메뉴", actions = actions)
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
        window.decorView.systemUiVisibility = if (tab.fullscreen) (
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        ) else 0
        render()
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
        if (handleChannelScroll(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
            if (tab.page != null && !controlsVisible) showControls() else menu()
            return true
        }
        if (tab.page != null && controlsVisible && event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
            event.action == KeyEvent.ACTION_DOWN && currentFocus?.parent !== chrome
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
        if (!hasFocus && ::pointer.isInitialized) pointer.reset()
    }

    override fun onResume() {
        super.onResume()
        updater.resume()
    }

    override fun onPause() {
        if (tabs.isNotEmpty()) data.storeTabs(tab.page, tabs.mapNotNull { it.page })
        pointer.reset()
        super.onPause()
    }

    override fun onDestroy() {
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
            addState(intArrayOf(android.R.attr.state_focused), rounded(FOCUS))
            addState(intArrayOf(android.R.attr.state_pressed), rounded(FOCUS))
            addState(intArrayOf(), rounded(PANEL))
        }
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(MUTED, INK)))
        setOnClickListener { click() }
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(6).toFloat()
    }

    private fun showStatus(message: String) = panels.showStatus(message)

    private companion object {
        const val MAX_TABS = 8
        val CANVAS = Color.rgb(18, 18, 18)
        val RAIL = Color.rgb(27, 27, 27)
        val PANEL = Color.rgb(34, 34, 34)
        val FOCUS = Color.rgb(92, 92, 92)
        val INK = Color.rgb(245, 245, 245)
        val MUTED = Color.rgb(189, 189, 189)
    }
}
