package com.suppa.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * AndroidCraft's one window. Layers, bottom to top:
 *   the bar (ui.html, fills the screen) -> the page (covers the bar's #hole)
 *   -> the tabs screen -> menus and dialogs -> a full-screen video.
 */
class MainActivity : Activity() {
    companion object {
        lateinit var act: MainActivity

        /** AndroidCraft's window exists (its tabs can be used). */
        fun isRunning() = ::act.isInitialized && !act.isDestroyed

        /** A window of AndroidCraft was made in this process already. */
        private var made = false
    }

    /** Only here to start AndroidCraft again cleanly (see onCreate): does nothing else. */
    private var stale = false

    lateinit var root: FrameLayout
    lateinit var stage: FrameLayout
    private lateinit var pages: FrameLayout
    private var fullscreenView: View? = null
    private var fullscreen = false
    private var holeTop = 0f
    private var holeBottom = 0f
    private var keyboardUp = false
    /** Below the stage: the gesture line or the navigation buttons (or the keyboard). */
    private var navInset = 0
    /** Of that, what the page must stay above: buttons and the keyboard (not the gesture line). */
    private var navReserve = 0
    /** The address bar slid away while scrolling down. */
    private var barHidden = false
    /** Typing in the address bar: the bar shows its suggestions where the page was. */
    private var typing = false
    private var barAnim: android.animation.ValueAnimator? = null
    /** When the bar last slid: the page's own resize right after is not scrolling. */
    var barMovedAt = 0L
        private set

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // Android closed AndroidCraft's window but kept its process (swiped away, low memory,
        // a link app still connected...). Its tabs, menus, tabs screen and bar still belong to
        // the old window: restoring the tabs again doubled them (33 -> 66), the tabs button and
        // ≡ answered no more, the bar could be gone. So: the tabs are saved, and AndroidCraft
        // starts again in a new process, with the link it was opened for (if any).
        if (made) {
            stale = true
            restarting = true
            if (Tabs.tabs.isNotEmpty()) Tabs.saveSession(sync = true)
            CookieManager.getInstance().flush()
            startActivity(
                Intent(this, Restarter::class.java).putExtra("pid", android.os.Process.myPid())
                    .putExtra("next", Intent(intent).setComponent(android.content.ComponentName(this, MainActivity::class.java)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            finish()
            return
        }
        made = true
        act = this
        U.ctx = applicationContext
        Prefs.load()
        WebView.setWebContentsDebuggingEnabled(true)
        CookieManager.getInstance().setAcceptCookie(true)

        root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor(Prefs.color("bg")))
        stage = FrameLayout(this)
        root.addView(stage, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        edgeToEdge()

        // The bar
        val bar = makeBar()
        stage.addView(bar, FrameLayout.LayoutParams(-1, -1))

        // The page
        pages = FrameLayout(this)
        pages.setBackgroundColor(Color.parseColor(Prefs.color("bg")))
        stage.addView(pages, FrameLayout.LayoutParams(-1, -1).apply { topMargin = U.dp(52f) })
        Tabs.container = pages
        // The page's new size takes effect a frame later: its offset follows in that same frame.
        pages.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyBar() }

        Gestures.init(stage)
        Switcher.init(stage)
        Popup.init(stage)

        bar.loadUrl("https://suppa.ui/ui.html")

        // Started again from the recent apps after Android closed it: the link that
        // first opened it is already one of the restored tabs.
        val fromHistory = saved != null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (fromHistory || !handleIntent(intent)) {
            if (!Tabs.restore()) Tabs.newTab()
        }
        if (Tabs.tabs.isEmpty()) Tabs.newTab()

        AdBlock.init()
        Links.init()
        Scripts.watch()
        // The tabs screen and the menus are made once the first page is shown (it loads alone, quicker).
        U.later(4000) { warm() }
        U.later(60_000) { Tabs.sleepTick() }
        Updater.onStart()
        U.later(2500) { askDefault() }
    }

    /** The bar's web view (made again if the web engine's process goes away). */
    @SuppressLint("SetJavaScriptEnabled")
    private fun makeBar(): WebView {
        val bar = WebView(this)
        bar.settings.javaScriptEnabled = true
        bar.setBackgroundColor(Color.parseColor(Prefs.color("bg")))
        bar.isVerticalScrollBarEnabled = false
        bar.isHorizontalScrollBarEnabled = false
        bar.overScrollMode = View.OVER_SCROLL_NEVER
        bar.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = Bridge.serve(r.url.toString(), true)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
            override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                U.log("bar: web engine process gone (crash=${d.didCrash()})")
                if (v === Bar.view && !stale) rebuildBar()
                return true
            }
        }
        Bar.view = bar
        Bar.ready = false
        Bar.initTouch()
        Bridge.attach(bar) { _, _, text -> Bar.onMessage(text) }
        return bar
    }

    /**
     * The web engine's process went away (a page used too much memory, or Android needed it
     * back): all of AndroidCraft's web views stop with it. Without this, Android closed
     * AndroidCraft; now the bar is made again, and the tabs load again by themselves.
     */
    private fun rebuildBar() {
        val old = Bar.view
        val at = stage.indexOfChild(old).coerceAtLeast(0)
        stage.removeView(old)
        val bar = makeBar()
        bar.visibility = old.visibility
        bar.translationY = old.translationY
        try { bar.setBackgroundColor(Color.parseColor(Bar.bg)) } catch (_: Exception) { }
        stage.addView(bar, at, old.layoutParams)
        old.destroy()
        // (Typing in the old bar: the new one is not.)
        if (typing) setTyping(false)
        bar.loadUrl("https://suppa.ui/ui.html")
    }

    /** A view of the stage made later (the tabs screen): laid out like the others. */
    fun relayout() = layoutStage()

    private var warmed = false

    /** Makes the tabs screen and the menus (a frame apart), so they open at once later. */
    fun warm() {
        if (warmed) return
        warmed = true
        U.later(300) {
            Switcher.ensure()
            U.later(300) { Popup.ensure() }
        }
    }

    // ---- layout ------------------------------------------------------------------------

    private fun edgeToEdge() {
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        root.setOnApplyWindowInsetsListener { _, ins ->
            if (fullscreen) {
                stage.setPadding(0, 0, 0, 0)
                navInset = 0
                navReserve = 0
            } else {
                val bars = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = ins.getInsets(WindowInsets.Type.ime())
                // Navigation buttons (not the thin gesture line) must not cover the page.
                val tappable = ins.getInsets(WindowInsets.Type.tappableElement())
                // The page goes all the way down, behind the gesture line (like Chrome):
                // no empty strip at the bottom of the screen.
                stage.setPadding(bars.left, bars.top, bars.right, 0)
                navInset = maxOf(bars.bottom, ime.bottom)
                navReserve = maxOf(tappable.bottom, ime.bottom)
                // Keyboard closed (Back): the address field stops typing, its buttons come back.
                val up = ime.bottom > 0
                if (keyboardUp && !up) Bar.post("{\"type\":\"keyboard_closed\"}")
                if (up != keyboardUp) U.log("bar: keyboard ${if (up) "up" else "down"} (ime=${ime.bottom})")
                if (up) showBar(false)
                keyboardUp = up
            }
            layoutStage()
            WindowInsets.CONSUMED
        }
    }

    /** Where the page goes: below the rows at the top, above the rows at the bottom (bar px). */
    fun setHole(top: Float, bottom: Float) {
        holeTop = top
        holeBottom = bottom
        layoutStage()
    }

    fun isFullscreen() = fullscreen || fullscreenView != null

    /** The navigation bar (or keyboard) height under the stage: menus and screens stay above it. */
    fun bottomInset() = navInset

    /** The page's top inside the stage (the pull-to-reload circle comes out of it). */
    fun pageTop(): Float = (pages.layoutParams as FrameLayout.LayoutParams).topMargin + pages.translationY

    /**
     * The bar fills the stage above the navigation bar (its bottom rows stay
     * above the gesture line or buttons); the page covers its #hole, or the
     * whole stage while the bar is hidden.
     */
    private fun layoutStage() {
        if (!::pages.isInitialized) return
        val blp = Bar.view.layoutParams as FrameLayout.LayoutParams
        if (blp.bottomMargin != navInset) {
            blp.bottomMargin = navInset
            Bar.view.layoutParams = blp
        }
        // The tabs screen too: its buttons stay above the navigation bar.
        if (Switcher.ready()) {
            val slp = Switcher.view.layoutParams as FrameLayout.LayoutParams
            if (slp.bottomMargin != navInset) {
                slp.bottomMargin = navInset
                Switcher.view.layoutParams = slp
            }
        }
        if (fullscreen) return
        // Hiding the bar on: the page is always laid out over the whole stage and only slid
        // below the bar (never resized while you scroll, so it never jumps).
        val expanded = expandedLayout()
        val t = if (expanded) 0 else Math.round(holeTop)
        val b = when {
            expanded -> navReserve
            holeBottom > 0.5f -> Math.round(holeBottom) + navInset
            else -> navReserve
        }
        val lp = pages.layoutParams as FrameLayout.LayoutParams
        if (lp.topMargin != t || lp.bottomMargin != b) {
            lp.topMargin = t
            lp.bottomMargin = b
            pages.layoutParams = lp
        }
        applyBar()
    }

    // ---- the address bar that hides while you scroll -------------------------------------
    // The bar follows your finger: scrolling down, the bar and the page move up together
    // until the bar is gone, then the page scrolls; scrolling up brings it back the same way.
    // Let go part way and it finishes. The page keeps one size the whole time: laid out over
    // the whole stage, slid down below the bar while it shows.

    /** How far the bar is hidden: 0 = shown, 1 = hidden. */
    private var barF = 0f
    /** Where the bar is going: 0 = shown, 1 = hidden. */
    private var barTarget = 0f

    private fun bottomFull(): Float = if (holeBottom > 0.5f) holeBottom + navInset else navReserve.toFloat()

    private fun canHideBar() = Prefs.hideBar && !fullscreen && !typing && !keyboardUp && !Find.isOpen() &&
        !Switcher.isOpen() && !Popup.isShown() && (holeTop >= 1f || holeBottom >= 1f)

    fun barShown() = barTarget == 0f
    private var barLogAt = 0L

    /** The page over the whole stage (slid below the bar): hiding on, not typing an address, no keyboard. */
    private fun expandedLayout() = Prefs.hideBar && !typing && !keyboardUp

    /** Hiding turned on or off in Settings: the page's layout changes once. */
    fun barSettingChanged() {
        barAnim?.cancel(); barGen++
        barF = 0f
        barTarget = 0f
        barHidden = false
        layoutStage()
    }

    /** Puts the page where barF says: below the top rows, above the bottom rows, as far as they show. */
    private fun applyBar() {
        if (fullscreen || pages.height == 0 || !expandedLayout()) {
            pages.translationY = 0f
            pages.clipBounds = null
            Bar.view.translationY = 0f
            return
        }
        val shown = 1f - barF
        val top = stage.paddingTop + holeTop * shown
        pages.translationY = Math.round(top - pages.top).toFloat()
        // The top rows slide up with the page, the whole bar at once, under the status bar
        // (not covered from the bottom up by the page). With rows at the bottom too, they stay.
        Bar.view.translationY = if (holeBottom > 0.5f) 0f else -Math.round(holeTop * barF).toFloat()
        // Rows at the bottom: the page stops above them. Without any, it just runs off the
        // bottom of the screen (no cutting, so nothing to redraw).
        if (holeBottom > 0.5f) {
            val inner = stage.height - stage.paddingTop - stage.paddingBottom
            val bottomReserve = navReserve + (bottomFull() - navReserve) * shown
            val visible = Math.round(stage.paddingTop + inner - bottomReserve - top)
            pages.clipBounds = if (visible < pages.height - 1) android.graphics.Rect(0, 0, pages.width, maxOf(0, visible)) else null
        } else if (pages.clipBounds != null) pages.clipBounds = null
        syncPageViewport()
    }

    /** The page was last told it hangs below the window by nothing (as with the bar hidden). */
    private var toldNoOverhang = false

    /**
     * The page's engine (Android 11 and later) makes the part of the page you can see as tall as
     * the part above the window's bottom: while the bar shows, the page hangs below the window by
     * the bar's height, and the engine leaves that strip out. But it only looks again 200 ms after
     * the page moves. On a fast swipe the page was already scrolling with the bar gone, and the
     * first bar's height of the scroll went into the too-short visible part; when the engine looked
     * again, that part grew back and the page jumped back by exactly the bar's height.
     * So it is told at once (window insets make it look right away): from the moment the bar starts
     * to hide, as if it were hidden (the page can only scroll once it is: until then the bar
     * takes the finger); once the bar is all the way back, where the page really is.
     */
    private fun syncPageViewport() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val v = Tabs.activeView() ?: return
        if (barF <= 0f) {
            if (toldNoOverhang) { toldNoOverhang = false; v.dispatchApplyWindowInsets(WindowInsets.CONSUMED) }
            return
        }
        // (Every move: the engine's own late look, while the bar was part way, may have told it otherwise.)
        val now = pages.translationY
        val hidden = (stage.paddingTop - pages.top).toFloat()
        if (now != hidden) pages.translationY = hidden
        v.dispatchApplyWindowInsets(WindowInsets.CONSUMED)
        if (now != hidden) pages.translationY = now
        toldNoOverhang = true
    }

    /** Which animation is running (a cancelled one's late frames are dropped). */
    private var barGen = 0

    private fun animateBar(to: Float, force: Boolean = false) {
        // Already on its way there: let it finish.
        if (barTarget == to && (barAnim?.isRunning == true || Math.abs(barF - to) < 0.001f)) return
        // Just moved the other way: it stays a moment (never back and forth).
        if (!force && System.currentTimeMillis() - barMovedAt < 500) { U.log("bar: too soon, stays"); return }
        barTarget = to
        barHidden = to == 1f
        barMovedAt = System.currentTimeMillis()
        barAnim?.cancel()
        // The bar and the page slide together: one movement, the page never scrolls (no shaking).
        barAnim = android.animation.ValueAnimator.ofFloat(barF, to).apply {
            duration = (Math.abs(barF - to) * 250).toLong().coerceAtLeast(60)
            interpolator = android.view.animation.DecelerateInterpolator(1.5f)
            val gen = ++barGen
            addUpdateListener { if (gen == barGen) { barF = it.animatedValue as Float; applyBar() } }
            start()
        }
    }

    /**
     * Your finger moved [dy] px on screen (+ = down) while scrolling: the bar and the page
     * move with it first (up to hide, down to show), like Chrome. Returns how far the page
     * moved, so that much of the move is taken from the page (it doesn't scroll as well).
     */
    fun dragBar(dy: Float): Float {
        if (dy == 0f || holeTop < 1f || !expandedLayout() || fullscreen) return 0f
        if (dy < 0 && !canHideBar()) return 0f
        val f = (barF - dy / holeTop).coerceIn(0f, 1f)
        if (f == barF) return 0f
        barAnim?.cancel(); barGen++
        val before = pages.translationY
        barF = f
        barTarget = f
        barHidden = f >= 1f
        barMovedAt = System.currentTimeMillis()
        applyBar()
        return pages.translationY - before
    }

    /** A finger is down: a slide still running stops where it is (the finger takes over). */
    fun holdBar() {
        if (barAnim?.isRunning == true) { barAnim?.cancel(); barGen++; barTarget = barF }
    }

    /** The finger let go with the bar part way: more than half hidden (or thrown up), it hides; else it comes back. */
    fun settleBar(hide: Boolean = barF >= 0.5f) {
        if (barF <= 0f || barF >= 1f) return
        animateBar(if (hide && canHideBar()) 1f else 0f, force = true)
    }

    fun barPartway() = barF > 0f && barF < 1f

    /** The bar is all the way hidden ([hiding]) or all the way shown. */
    fun barAtEnd(hiding: Boolean) = if (hiding) barF >= 1f else barF <= 0f

    /** The bar can move with your finger: it has rows at the top and the page slides under them. */
    fun barFollows() = holeTop >= 1f && expandedLayout() && !fullscreen

    /** Hides the bar (a fling, or asked for). */
    fun hideBar() {
        if (!canHideBar()) {
            if (System.currentTimeMillis() - barLogAt > 3000) { barLogAt = System.currentTimeMillis(); U.log("bar: can't hide (setting=${Prefs.hideBar} full=$fullscreen typing=$typing kb=$keyboardUp find=${Find.isOpen()} tabs=${Switcher.isOpen()} popup=${Popup.isOpen()} hole=$holeTop/$holeBottom)") }
            return
        }
        animateBar(1f)
    }

    /** Swiped down, at the top, a new page, another tab...: the bar comes back. */
    fun showBar(animate: Boolean, force: Boolean = false) {
        if (barTarget == 0f && barF == 0f) return
        if (animate) animateBar(0f, force)
        else {
            barAnim?.cancel(); barGen++
            barF = 0f
            barTarget = 0f
            barHidden = false
            applyBar()
        }
    }

    /** Address field focused: the suggestions list (in the bar) takes the page's place. */
    /** The address field stops typing (a link from another app, a notification): the page comes back. */
    fun endTyping() {
        if (typing) Bar.post("{\"type\":\"keyboard_closed\"}")
        setTyping(false)
    }

    fun setTyping(on: Boolean) {
        if (typing == on) return
        typing = on
        if (on) showBar(false)
        pages.visibility = if (on) View.INVISIBLE else View.VISIBLE
        layoutStage()
    }

    /** The bar's theme: the window around it, and dark or light system icons. */
    fun applyTheme(dark: Boolean, bg: String) {
        val c = try { Color.parseColor(bg) } catch (_: Exception) { Color.BLACK }
        root.setBackgroundColor(c)
        Bar.view.setBackgroundColor(c)
        window.insetsController?.setSystemBarsAppearance(
            if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        applyPageBackground()
    }

    fun applyPageBackground() {
        val c = Color.parseColor(Prefs.color("bg"))
        pages.setBackgroundColor(c)
        Tabs.tabs.forEach { it.view?.setBackgroundColor(c) }
    }

    fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(root.windowToken, 0)
        currentFocus?.clearFocus()
    }

    // ---- full screen (≡ -> Full screen, and videos) ----------------------------------------

    private fun systemBars(show: Boolean) {
        val c = window.insetsController ?: return
        if (show) c.show(WindowInsets.Type.systemBars())
        else {
            c.hide(WindowInsets.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    fun toggleFullscreen() {
        showBar(false)
        fullscreen = !fullscreen
        Bar.view.visibility = if (fullscreen) View.INVISIBLE else View.VISIBLE
        val lp = pages.layoutParams as FrameLayout.LayoutParams
        if (fullscreen) {
            lp.topMargin = 0
            lp.bottomMargin = 0
            pages.layoutParams = lp
        } else {
            layoutStage()
        }
        systemBars(!fullscreen)
        root.requestApplyInsets()
        if (fullscreen) Popup.message("Full screen", "Swipe from the edge of the screen and tap Back to leave full screen.")
    }

    fun showFullscreenView(v: View) {
        fullscreenView = v
        v.setBackgroundColor(Color.BLACK)
        root.addView(v, FrameLayout.LayoutParams(-1, -1))
        systemBars(false)
    }

    fun hideFullscreenView() {
        fullscreenView?.let { root.removeView(it) }
        fullscreenView = null
        if (!fullscreen) systemBars(true)
    }

    // ---- back ----------------------------------------------------------------------------

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val t = Tabs.activeTab()
        when {
            fullscreenView != null -> Tabs.exitVideo()
            Popup.isOpen() -> Popup.close()
            typing -> { hideKeyboard(); Bar.post("{\"type\":\"keyboard_closed\"}") }
            Find.isOpen() -> Find.close()
            Switcher.isOpen() -> Switcher.close()
            fullscreen -> toggleFullscreen()
            t?.reader == true -> Reader.close(t)
            t?.view?.canGoBack() == true -> t.view?.goBack()
            // Opened by a link from another app: back closes it and returns to that app (like Chrome).
            t != null && t.fromApp -> { Tabs.closeTab(Tabs.active); moveTaskToBack(true) }
            // Opened from another tab: closing it goes back there (like Chrome).
            t != null && t.openerId != 0 && Tabs.byId(t.openerId) != null -> Tabs.closeTab(Tabs.active)
            // No page to go back to: the tab closes and a new main page takes its place.
            t != null && !NewTab.isNewTab(t.url) && t.url != Prefs.home -> {
                val i = Tabs.active
                Tabs.newTab(null, true, t.incognito, i + 1)
                Tabs.closeTab(i)
            }
            // Already on an empty main page: AndroidCraft goes to the background.
            else -> moveTaskToBack(true)
        }
    }

    // ---- links from other apps -------------------------------------------------------------

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?): Boolean {
        i ?: return false
        // A website's notification was tapped: its tab.
        if (i.hasExtra(Notify.EXTRA_TAB)) {
            if (Tabs.tabs.isEmpty()) Tabs.restore(activateSaved = false)
            endTyping()
            return Notify.opened(i)
        }
        val text = { s: String? -> s?.trim()?.takeIf { it.isNotEmpty() }?.let { t -> Regex("https?://\\S+").find(t)?.value ?: U.normalizeInput(t, Prefs.searchBase()) } }
        var url: String? = when (i.action) {
            Intent.ACTION_VIEW -> i.dataString?.trim()
            Intent.ACTION_WEB_SEARCH, Intent.ACTION_SEARCH -> i.getStringExtra("query")?.let { U.normalizeInput(it, Prefs.searchBase()) }
            Intent.ACTION_SEND -> text(i.getStringExtra(Intent.EXTRA_TEXT))
            // Text selected in any app (and in pages here): "AndroidCraft" in its menu searches for it.
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.let { U.normalizeInput(it, Prefs.searchBase()) }
            else -> null
        }
        if (url.isNullOrEmpty()) return false
        val scheme = url.substringBefore(':').lowercase()
        if (scheme == "file" || scheme == "content" || scheme == "javascript") return false
        // A web link without a scheme ("example.com/page") from apps that send it like that.
        if (!url.contains("://") && scheme != "about" && scheme != "data") url = U.normalizeInput(url, Prefs.searchBase())
        url = Links.clean(url)
        if (Tabs.tabs.isEmpty()) Tabs.restore(activateSaved = false)
        // Whatever covers the page goes away, so the link is seen right away.
        if (fullscreenView != null) Tabs.exitVideo()
        Popup.close()
        Find.close()
        Switcher.close()
        hideKeyboard()
        // Left while typing an address: the field could stay in typing mode, with the page
        // hidden behind it (a black screen under the bar).
        endTyping()
        showBar(false)
        // Opened from another app (not shared or searched here): Back returns to that app.
        val fromApp = i.action == Intent.ACTION_VIEW && i.getStringExtra("com.android.browser.application_id") != packageName
        // Already open: that tab comes up (Back then works as it did in it).
        val open = Tabs.findOpen(url, false)
        if (open >= 0) { Tabs.activate(open); i.action = null; return true }
        val t = Tabs.newTab(url, true, false)
        t.fromApp = fromApp
        i.action = null
        return true
    }

    // ---- files, permissions, results -----------------------------------------------------

    private var nextReq = 100
    private val results = HashMap<Int, (Int, Intent?) -> Unit>()
    private val permResults = HashMap<Int, (Boolean) -> Unit>()

    private fun startForResult(i: Intent, cb: (Int, Intent?) -> Unit) {
        val code = nextReq++
        results[code] = cb
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, code)
        } catch (e: Exception) {
            results.remove(code)
            cb(RESULT_CANCELED, null)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        results.remove(requestCode)?.invoke(resultCode, data)
    }

    /** A page's <input type=file>. */
    fun pickFiles(i: Intent, cb: (Array<Uri>?) -> Unit) {
        startForResult(i) { code, data ->
            if (code != RESULT_OK || data == null) { cb(null); return@startForResult }
            val clip = data.clipData
            val list = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
            cb(list.toTypedArray())
        }
    }

    fun openDocument(mimes: Array<String>, cb: (Uri?) -> Unit) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, mimes)
        startForResult(i) { code, data -> cb(if (code == RESULT_OK) data?.data else null) }
    }

    fun createDocument(name: String, mime: String, cb: (Uri?) -> Unit) {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name)
        startForResult(i) { code, data -> cb(if (code == RESULT_OK) data?.data else null) }
    }

    fun requestPerms(perms: Array<String>, cb: (Boolean) -> Unit) {
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { cb(true); return }
        val code = nextReq++
        permResults[code] = cb
        requestPermissions(missing.toTypedArray(), code)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, grants: IntArray) {
        super.onRequestPermissionsResult(code, perms, grants)
        permResults.remove(code)?.invoke(grants.any { it == PackageManager.PERMISSION_GRANTED })
    }

    // ---- default browser -------------------------------------------------------------------

    fun makeDefault() {
        val rm = getSystemService(ROLE_SERVICE) as RoleManager
        if (rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            startForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER)) { _, _ -> PagesHost.broadcast() }
        } else {
            try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) { }
        }
    }

    private fun askDefault() {
        if (!Prefs.askDefault || PagesHost.isDefault() || Popup.isOpen()) return
        Popup.dialog("Make AndroidCraft your default browser?", "Links from other apps then open in AndroidCraft.", listOf("Make default", "Not now", "Don't ask again")) { i ->
            when (i) {
                0 -> makeDefault()
                2 -> { Prefs.askDefault = false; Prefs.save() }
            }
        }
    }

    // ---- life --------------------------------------------------------------------------

    /** Leaving the app while a video plays full screen: it keeps playing in a small window. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (fullscreenView != null && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            try {
                enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build())
            } catch (e: Exception) {
                U.log("picture in picture: $e")
            }
        }
    }

    /** Incognito tabs: no screenshots, and the recent apps screen shows no picture of them (like Chrome). */
    fun secure(on: Boolean) {
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onPause() {
        super.onPause()
        if (stale) return
        resumedNow = false
        if (!restarting) Tabs.saveSession()
        CookieManager.getInstance().flush()
        // A video going on in its small window (picture in picture) keeps playing: a paused page
        // would stop it. It is paused when that window closes.
        if (!isInPictureInPictureMode) Tabs.activeView()?.onPause()
    }

    /** The small video window ended, and it is not known yet whether it was closed or opened to full size. */
    private var pipEnded = false
    private var resumedNow = false

    override fun onPictureInPictureModeChanged(inPip: Boolean, cfg: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(inPip, cfg)
        if (inPip || stale || resumedNow) return
        // Closed (stopped already, or next), or opened to full size (resumed next).
        if (stopped) closedPip() else pipEnded = true
    }

    /**
     * The small video window was closed: the video leaves full screen (coming back to AndroidCraft
     * shows the page, as in Chrome), and the page stops like any page in the background.
     */
    private fun closedPip() {
        pipEnded = false
        if (fullscreenView != null) Tabs.exitVideo()
        Tabs.activeView()?.onPause()
        pauseIfIdle()
    }

    private var timersPaused = false
    private var stopped = false

    /** A new page while pages are paused and on screen again: they run (nothing else would resume them). */
    fun timersFor(v: WebView) {
        if (timersPaused && !stopped) { v.resumeTimers(); timersPaused = false }
    }

    override fun onStop() {
        super.onStop()
        if (stale) return
        stopped = true
        // A bookmark change still being written is written now (Android may close AndroidCraft soon).
        Saved.flush()
        if (pipEnded) closedPip() else pauseIfIdle()
        // The launcher icon takes the accent colour (only while AndroidCraft is not on screen).
        if (!restarting) Icons.apply()
    }

    /**
     * In the background, pages stop running (no battery used), unless a tab plays sound,
     * is kept awake, may show notifications, or a video plays in its small window.
     */
    private fun pauseIfIdle() {
        if (timersPaused || isInPictureInPictureMode) return
        if (Tabs.tabs.any { it.playing || it.keepAwake || (it.view != null && Notify.allowed(it)) }) return
        // (One call pauses every page; any loaded tab can make it.)
        (Tabs.activeView() ?: Tabs.tabs.firstNotNullOfOrNull { it.view })?.let { it.pauseTimers(); timersPaused = true }
    }

    override fun onResume() {
        super.onResume()
        if (stale) return
        stopped = false
        pipEnded = false
        resumedNow = true
        if (timersPaused) { (Tabs.activeView() ?: Tabs.tabs.firstNotNullOfOrNull { it.view })?.resumeTimers(); timersPaused = false }
        Tabs.activeView()?.onResume()
        // Waze installed or removed meanwhile: its item in the text menu follows.
        U.bg { WazeActivity.sync(applicationContext) }
        // What BrowserCraft wrote to the shared passwords file meanwhile.
        Sync.onResume()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (stale) return
        when {
            // Short of memory (before Android 14 only), or among the first apps Android would
            // close: every background tab.
            level >= TRIM_MEMORY_MODERATE || level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL -> Tabs.trimForMemory(0)
            // Kept in the background (the level Android 14 and later send): the tabs not looked at
            // for a while. One you just left keeps its page as it is (a form half filled in).
            // Not for just leaving the screen (UI_HIDDEN).
            level >= TRIM_MEMORY_BACKGROUND -> Tabs.trimForMemory(5 * 60_000L)
        }
    }

    /** Update / restore: AndroidCraft starts again with the same tabs. */
    fun restart(saveSession: Boolean = true) {
        if (saveSession) Tabs.saveSession(sync = true)
        // A restored backup's session.txt must not be overwritten on the way out.
        restarting = true
        CookieManager.getInstance().flush()
        startActivity(Intent(this, Restarter::class.java).putExtra("pid", android.os.Process.myPid()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private var restarting = false

    override fun onDestroy() {
        if (stale) { super.onDestroy(); return }
        if (isFinishing && !restarting) Tabs.saveSession()
        super.onDestroy()
    }
}
