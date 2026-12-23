package com.suppa.browser

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Message
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File

class Tab(val id: Int, var url: String, val incognito: Boolean) {
    var view: WebView? = null
    var title = ""
    var favicon = ""
    var loading = false
    var progress = 100
    var group = 0
    var blocked = 0
    var openerId = 0
    /** Its back/forward pages from last time (saved WebView state), until its page loads again. */
    var history: ByteArray?
        @Synchronized get() {
            historySrc?.let { f ->
                historySrc = null
                historyBytes = Tabs.readHistory(f, url)
            }
            return historyBytes
        }
        @Synchronized set(v) { historySrc = null; historyBytes = v }
    private var historyBytes: ByteArray? = null
    /** Its saved pages' file, read only when needed (at start, no tab's file is read). */
    private var historySrc: File? = null
    @Synchronized fun historyFrom(f: File) { historySrc = f; historyBytes = null }
    /** Its saved pages are still only in their file (not read yet). */
    @Synchronized fun historyPending() = historySrc != null
    /** Plays sound now (page.js): pages keep running while AndroidCraft is in the background. */
    var playing = false
    var lastActive = System.currentTimeMillis()
    var desktop = false
    /** Its view was made for dark pages (Dark websites on, dark theme). */
    var darkView = false
    /** Its picture (read from [thumbFile] the first time it is needed: not every tab's at start). */
    var thumb: ByteArray?
        @Synchronized get() {
            thumbSrc?.let { f ->
                thumbSrc = null
                thumbBytes = try { f.readBytes() } catch (_: Exception) { null }
            }
            return thumbBytes
        }
        @Synchronized set(v) { thumbSrc = null; thumbBytes = v }
    private var thumbBytes: ByteArray? = null
    private var thumbSrc: File? = null
    @Synchronized fun thumbFrom(f: File) { thumbSrc = f; thumbBytes = null }
    /** It has a picture (without reading its file). */
    val hasThumb: Boolean @Synchronized get() = thumbSrc != null || thumbBytes != null
    /** Its picture's file in files/thumbs (kept when the tab is unloaded or AndroidCraft restarts). */
    var thumbFile = ""
    var thumbVer = 0
    /** Opened by a link from another app: Back with no page to go back to returns there. */
    var fromApp = false
    /** Never unloaded in the background (tab menu -> Keep this tab awake). */
    var keepAwake = false
    /** Reader mode is on for this page. */
    var reader = false
    /** When its page last crashed the web engine (uptime ms; 0 = not lately). */
    var crashedAt = 0L
    val scripts = mutableListOf<ScriptHandler>()
}

class Group(val id: Int, var name: String, var color: String, var collapsed: Boolean)

/** Open tabs, the active one, tab groups, closed tabs, the session (tabs.rs + groups.rs). */
object Tabs {
    val tabs = mutableListOf<Tab>()
    var active = 0
    val groups = mutableListOf<Group>()
    private var nextId = 1
    private var nextGroup = 1
    private data class Closed(val url: String, val index: Int, val incognito: Boolean, val title: String)
    private val closed = ArrayDeque<Closed>()
    lateinit var container: FrameLayout

    /** At most this many pages stay loaded (phones have little memory). */
    private const val MAX_LIVE = 6

    val GROUP_COLORS = listOf(
        "Purple" to "#b07cff", "Green" to "#4cd37b", "Cyan" to "#3cd6e0", "Yellow" to "#ffd43b",
        "Red" to "#ff8a8a", "Blue" to "#5b9dff", "Orange" to "#ff9a3c", "Pink" to "#ff6fb5",
    )

    fun activeTab(): Tab? = tabs.getOrNull(active)
    fun activeView(): WebView? = activeTab()?.view
    fun indexOf(t: Tab) = tabs.indexOf(t)
    fun byId(id: Int) = tabs.firstOrNull { it.id == id }
    fun hasClosed() = closed.isNotEmpty()
    /** History deleted: the closed tabs' list goes too (it is history). */
    fun forgetClosed() = closed.clear()
    private fun tabOf(v: WebView) = tabs.firstOrNull { it.view === v }

    // ---- open / close / switch ------------------------------------------------------------

    fun newTab(url: String? = null, activate: Boolean = true, incognito: Boolean = false, at: Int = -1, opener: Tab? = null): Tab {
        val t = Tab(nextId++, url ?: Prefs.home, incognito)
        if (opener != null) t.openerId = opener.id
        val idx = if (at in 0..tabs.size) at else tabs.size
        tabs.add(idx, t)
        if (opener != null) inheritGroup(idx, opener)
        if (activate) activate(idx) else {
            if (idx <= active && tabs.size > 1) active++
            // A link opened in the background starts loading right away (like Chrome).
            if (url != null) {
                load(t, createView(t))
                trimLive()
            }
            changed()
        }
        return t
    }

    fun newIncognito(url: String? = null) = openOrSwitch(url, true, incognito = true)

    /** A link without what doesn't change the page: the #part, a / at the end, capitals in the host. */
    private fun pageKey(url: String): String = try {
        val u = Uri.parse(url.trim())
        val host = u.host?.lowercase()
        if (host == null) url.trim().substringBefore('#')
        else (u.scheme ?: "").lowercase() + "://" + host + (if (u.port >= 0) ":${u.port}" else "") +
            (u.encodedPath ?: "").trimEnd('/') + (u.encodedQuery?.let { "?$it" } ?: "")
    } catch (_: Exception) { url }

    private val GOOGLE_HOST = Regex("^(www\\.)?google\\.[a-z.]+$")
    private var homeFor: String? = null
    private var homeKey = ""

    /** An empty start page: AndroidCraft's new tab, the home page, or Google's own start page (no search). */
    fun isStartPage(url: String): Boolean {
        if (NewTab.isNewTab(url)) return true
        // (Asked for every tab at once: the home page's key is made once, not each time.)
        val home = Prefs.home
        if (home != homeFor) { homeKey = pageKey(home); homeFor = home }
        if (pageKey(url) == homeKey) return true
        return try {
            val u = Uri.parse(url)
            val host = u.host?.lowercase() ?: return false
            GOOGLE_HOST.matches(host) && (u.path ?: "").trimEnd('/').let { it == "" || it == "/webhp" } &&
                u.getQueryParameter("q").isNullOrEmpty()
        } catch (_: Exception) { false }
    }

    /** The open tab with this page (null: an empty start page), the same kind (incognito or not), or -1. */
    fun findOpen(url: String?, incognito: Boolean): Int {
        val start = url == null || isStartPage(url)
        val key = if (start) "" else pageKey(url!!)
        val i = activeTab()?.let { t -> if (t.incognito == incognito && (if (start) isStartPage(t.url) else pageKey(t.url) == key)) active else -1 } ?: -1
        if (i >= 0) return i
        return tabs.indices.filter { j ->
            val t = tabs[j]
            t.incognito == incognito && (if (start) isStartPage(t.url) else pageKey(t.url) == key)
        }.maxByOrNull { tabs[it].lastActive } ?: -1
    }

    /** Tabs that show the same page as another (or a second empty start page), of the same kind: all but one. */
    fun duplicates(): List<Int> {
        val keep = HashMap<String, Int>()
        val extra = ArrayList<Int>()
        // The one kept: the tab you're on, else the one used last.
        val order = tabs.indices.sortedWith(compareByDescending<Int> { it == active }.thenByDescending { tabs[it].lastActive })
        for (i in order) {
            val t = tabs[i]
            val key = (if (t.incognito) "i " else "n ") + (if (isStartPage(t.url)) "start" else pageKey(t.url))
            if (keep.containsKey(key)) extra.add(i) else keep[key] = i
        }
        return extra.sortedDescending()
    }

    /** Closes the duplicates (they go to Recently closed, like any closed tab). */
    fun closeDuplicates(): Int {
        val extra = duplicates()
        for (i in extra) closeTab(i)
        return extra.size
    }

    /** Opens a tab, unless one with the same page (or an empty start page) is open already: that one comes up. */
    fun openOrSwitch(url: String?, activate: Boolean = true, incognito: Boolean = false, at: Int = -1, opener: Tab? = null): Tab {
        val i = findOpen(url, incognito)
        if (i >= 0) {
            if (activate && i != active) activate(i)
            return tabs[i]
        }
        return newTab(url, activate, incognito, at, opener)
    }

    fun activate(i: Int) {
        if (i !in tabs.indices) return
        val old = activeTab()
        if (old != null && old !== tabs[i]) {
            // Find in page belongs to the page it searched (its matches stay lit otherwise).
            Find.close()
            captureThumb(old)
            old.view?.let { it.onPause(); container.removeView(it) }
            // Its time in the background starts now (not when it was opened: a tab read for
            // an hour must not be unloaded a minute after you leave it).
            old.lastActive = System.currentTimeMillis()
        }
        active = i
        val t = tabs[i]
        t.lastActive = System.currentTimeMillis()
        MainActivity.act.secure(t.incognito)
        MainActivity.act.showBar(false)
        groups.firstOrNull { it.id == t.group }?.collapsed = false
        val v = t.view ?: createView(t).also { load(t, it) }
        // Coming from no tab (several closed at once): a page left on screen goes away.
        if (old == null) {
            for (k in container.childCount - 1 downTo 0) {
                val c = container.getChildAt(k)
                if (c !== v && c is WebView) { c.onPause(); container.removeViewAt(k) }
            }
        }
        if (v.parent !== container) {
            (v.parent as? ViewGroup)?.removeView(v)
            container.addView(v, FrameLayout.LayoutParams(-1, -1))
        }
        v.onResume()
        trimLive()
        changed()
    }

    fun closeTab(i: Int) {
        if (i !in tabs.indices) return
        val t = tabs[i]
        if (!t.incognito && !NewTab.isNewTab(t.url)) {
            closed.addLast(Closed(t.url, i, false, t.title))
            if (closed.size > 25) closed.removeFirst()
        }
        val wasActive = i == active
        // Going back to the tab that opened it (like Chrome), else the neighbour.
        val opener = if (wasActive && t.openerId != 0) byId(t.openerId) else null
        destroyView(t)
        tabs.removeAt(i)
        cleanupGroups()
        if (tabs.isEmpty()) {
            if (t.incognito) dropIncognitoProfile()
            newTab()
            return
        }
        if (t.incognito && tabs.none { it.incognito }) dropIncognitoProfile()
        if (wasActive) {
            val next = opener?.let { tabs.indexOf(it) } ?: -1
            active = -1
            // The neighbour of the same kind (closing a normal tab never shows an incognito one).
            val near = (i until tabs.size).firstOrNull { tabs[it].incognito == t.incognito }
                ?: (i - 1 downTo 0).firstOrNull { tabs[it].incognito == t.incognito }
            if (next < 0 && near == null) {
                newTab(null, true, t.incognito, tabs.size)
                return
            }
            activate(if (next >= 0) next else near!!)
        } else {
            if (i < active) active--
            changed()
        }
    }

    fun closeAll(incognito: Boolean) {
        val keep = tabs.filter { it.incognito != incognito }
        val drop = tabs.filter { it.incognito == incognito }
        for (t in drop) {
            if (!t.incognito && !NewTab.isNewTab(t.url)) closed.addLast(Closed(t.url, 0, false, t.title))
            destroyView(t)
        }
        while (closed.size > 25) closed.removeFirst()
        val cur = activeTab()
        tabs.clear()
        tabs.addAll(keep)
        if (incognito) dropIncognitoProfile()
        cleanupGroups()
        active = -1
        // The tab you were on stays, if it is not one of those closed.
        if (tabs.isEmpty()) newTab() else activate(if (cur != null && cur in keep) tabs.indexOf(cur) else 0)
    }

    fun closeOthers(i: Int) {
        val keep = tabs.getOrNull(i) ?: return
        for (t in tabs.toList()) if (t !== keep && t.incognito == keep.incognito) {
            if (!t.incognito && !NewTab.isNewTab(t.url)) closed.addLast(Closed(t.url, 0, false, t.title))
            destroyView(t)
            tabs.remove(t)
        }
        while (closed.size > 25) closed.removeFirst()
        cleanupGroups()
        active = -1
        activate(tabs.indexOf(keep))
    }

    /** Swipe on the address bar: the next (+1) or previous (-1) tab of the same kind (normal / incognito). */
    fun switchBy(d: Int) {
        val cur = activeTab() ?: return
        val same = tabs.filter { it.incognito == cur.incognito }
        val i = same.indexOf(cur) + d
        if (i !in same.indices) return
        activate(tabs.indexOf(same[i]))
    }

    /** The closed tabs, newest first (≡ -> Recently closed). */
    fun closedList(): List<Pair<String, String>> = closed.reversed().map { it.title.ifEmpty { U.siteOf(it.url) } to it.url }

    /** (n in [closedList], title, url) of the closed incognito or normal tabs, newest first. */
    fun closedMatching(incognito: Boolean): List<Triple<Int, String, String>> =
        closed.reversed().withIndex().filter { it.value.incognito == incognito }
            .map { (n, c) -> Triple(n, c.title.ifEmpty { U.siteOf(c.url) }, c.url) }

    /** Opens the [n]th of [closedList] again. */
    fun reopenClosedAt(n: Int) {
        val idx = closed.size - 1 - n
        if (idx !in closed.indices) return
        val c = closed.removeAt(idx)
        newTab(c.url, true, c.incognito, c.index.coerceAtMost(tabs.size))
    }

    fun reopenClosed() {
        val c = closed.removeLastOrNull() ?: return
        newTab(c.url, true, c.incognito, c.index.coerceAtMost(tabs.size))
    }

    fun duplicate(i: Int) {
        val t = tabs.getOrNull(i) ?: return
        val n = newTab(t.url, true, t.incognito, i + 1)
        n.group = t.group
        changed()
    }

    fun move(from: Int, to: Int) {
        if (from !in tabs.indices || to !in tabs.indices || from == to) return
        val activeTab = activeTab()
        val t = tabs.removeAt(from)
        tabs.add(to, t)
        afterMove(to)
        active = tabs.indexOf(activeTab)
        changed()
    }

    fun reload(i: Int) {
        val t = tabs.getOrNull(i) ?: return
        val v = t.view
        if (v == null) activate(i) else v.reload()
    }

    /** Address bar Enter. */
    fun navigateActive(text: String) {
        val url = U.normalizeInput(text, Prefs.searchBase())
        if (url.isEmpty()) return
        val t = activeTab() ?: return
        t.url = url
        val v = t.view ?: createView(t)
        if (v.parent == null) activate(active)
        go(v, url)
        v.requestFocus()
        changed()
    }

    fun openUrl(url: String, how: String) {
        when (how) {
            "new" -> openOrSwitch(url, true, activeTab()?.incognito ?: false, active + 1, activeTab())
            "bg" -> openOrSwitch(url, false, activeTab()?.incognito ?: false, active + 1, activeTab())
            "inc" -> newIncognito(url)
            else -> navigateActive(url)
        }
    }

    // ---- WebViews ----------------------------------------------------------------------

    private fun load(t: Tab, v: WebView) {
        // Back to where it was, with its earlier pages: Back goes one page back, as before the restart.
        t.history?.let { bytes ->
            t.history = null
            val ok = try {
                val p = android.os.Parcel.obtain()
                try {
                    p.unmarshall(bytes, 0, bytes.size)
                    p.setDataPosition(0)
                    val b = android.os.Bundle.CREATOR.createFromParcel(p)
                    b.classLoader = WebView::class.java.classLoader
                    v.restoreState(b) != null
                } finally { p.recycle() }
            } catch (e: Exception) { U.log("tabs: history not restored ($e)"); false }
            if (ok) { heading[v] = t.url; return }
        }
        go(v, t.url.ifEmpty { Prefs.home })
    }

    /** A tab's back/forward pages as bytes (to keep them over a restart). */
    private fun historyOf(t: Tab): ByteArray? {
        val v = t.view ?: return t.history
        return try {
            val b = android.os.Bundle()
            if (v.saveState(b) == null) return null
            val p = android.os.Parcel.obtain()
            try { b.writeToParcel(p, 0); p.marshall() } finally { p.recycle() }
        } catch (_: Exception) { null }
    }

    /** Opens [url] in [v]: tracking parts removed, an http:// site tried as https:// first. */
    fun go(v: WebView, url0: String) {
        val url = Links.clean(url0)
        heading[v] = url
        val up = Links.upgrade(url)
        if (up != null) {
            upgraded[v] = url
            v.loadUrl(up)
        } else {
            v.loadUrl(url)
        }
    }

    /** Views whose page is an http:// address tried as https:// (the http address). */
    private val upgraded = java.util.concurrent.ConcurrentHashMap<WebView, String>()

    /** The https:// try failed: the site has no secure version. Ask before opening it without. */
    private fun askInsecure(view: WebView, httpUrl: String) {
        upgraded.remove(view)
        val t = tabOf(view) ?: return
        U.ui {
            Popup.dialog(
                "${U.siteOf(httpUrl)} is not secure",
                "This site has no secure (https) version. What you send or see there can be read or changed by others on the way (passwords, card numbers).",
                listOf("Go back", "Open anyway"),
            ) { i ->
                if (i == 1) {
                    Links.allowHttp(httpUrl)
                    view.loadUrl(httpUrl)
                } else if (view.canGoBack()) {
                    view.goBack()
                } else if (t.fromApp || t.openerId != 0) {
                    closeTab(tabs.indexOf(t))
                } else {
                    view.loadUrl(Prefs.home)
                }
            }
        }
    }

    private fun destroyView(t: Tab) {
        val v = t.view ?: return
        t.view = null
        viewTab.remove(v)
        t.scripts.clear()
        upgraded.remove(v)
        pageUrl.remove(v)
        heading.remove(v)
        container.removeView(v)
        try {
            v.stopLoading()
            v.destroy()
        } catch (_: Exception) {
        }
    }

    /** Unloads a tab: frees its memory, it loads again when shown (sleeper.rs). */
    fun unload(t: Tab) {
        if (t === activeTab() || t.view == null) return
        t.view?.url?.let { if (it.startsWith("http") || it.startsWith("https")) t.url = it }
        // Its earlier pages are kept: Back still works when it loads again.
        t.history = historyOf(t)
        destroyView(t)
        changed()
    }

    fun unloadBackground() {
        tabs.filter { it !== activeTab() && !it.keepAwake }.forEach { unload(it) }
    }

    /**
     * Android is short of memory: the background tabs not looked at for [idleMs] are unloaded
     * (not one playing sound, kept awake or showing notifications), so Android is less likely to
     * close all of AndroidCraft.
     */
    fun trimForMemory(idleMs: Long) {
        val now = System.currentTimeMillis()
        val drop = tabs.filter { it !== activeTab() && it.view != null && now - it.lastActive >= idleMs && !it.keepAwake && !it.playing && !Notify.allowed(it) }
        if (drop.isEmpty()) return
        U.log("low memory: ${drop.size} background tabs unloaded")
        drop.forEach { unload(it) }
    }

    private fun trimLive() {
        val live = tabs.filter { it.view != null && it !== activeTab() && !it.keepAwake && !it.playing }.sortedBy { it.lastActive }
        val extra = live.size - (MAX_LIVE - 1)
        if (extra > 0) live.take(extra).forEach { unload(it) }
    }

    /** Every minute: tabs not looked at for a while are unloaded (Settings -> Tabs and memory). */
    fun sleepTick() {
        val limit = Prefs.discardMinutes
        if (limit > 0) {
            val now = System.currentTimeMillis()
            // (Not a site that may show notifications: they come only while it is loaded.)
            tabs.filter { it !== activeTab() && !it.keepAwake && it.view != null && now - it.lastActive > limit * 60_000L && !it.playing && !Notify.allowed(it) }.forEach { unload(it) }
        }
        U.later(60_000) { sleepTick() }
    }

    private var incognitoProfile = false
    /** The incognito tabs' own cookies and site data (kept here: usable from any thread). */
    @Volatile private var incognitoCookies: CookieManager? = null
    @Volatile private var incognitoStorage: WebStorage? = null

    /** The cookies of [t]'s pages: an incognito tab's own (a download or PDF from it never goes with your normal sign-ins). */
    fun cookies(t: Tab?): CookieManager = cookies(t?.incognito == true)

    /** The incognito tabs' cookies, or the normal ones (safe on any thread: no list of tabs is read). */
    fun cookies(incognito: Boolean): CookieManager = (if (incognito) incognitoCookies else null) ?: CookieManager.getInstance()

    /** The site data (storage) of [t]'s pages. */
    fun storage(t: Tab?): WebStorage = (if (t?.incognito == true) incognitoStorage else null) ?: WebStorage.getInstance()

    private fun useIncognitoProfile(v: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return false
        return try {
            val p = ProfileStore.getInstance().getOrCreateProfile("incognito")
            WebViewCompat.setProfile(v, "incognito")
            incognitoProfile = true
            incognitoCookies = p.cookieManager
            incognitoStorage = p.webStorage
            true
        } catch (e: Exception) {
            U.log("incognito profile: $e")
            false
        }
    }

    /** The last incognito tab closed: its cookies, cache and site data go away. */
    private fun dropIncognitoProfile() {
        if (!incognitoProfile) return
        U.later(300) {
            if (tabs.any { it.incognito }) return@later
            try {
                incognitoCookies = null
                incognitoStorage = null
                ProfileStore.getInstance().deleteProfile("incognito")
                incognitoProfile = false
            } catch (e: Exception) {
                U.log("could not delete the incognito profile: $e")
            }
        }
    }

    /** The phone user agent (for AndroidCraft's own requests: PDFs...). */
    fun defaultUserAgent(): String =
        WebSettings.getDefaultUserAgent(U.ctx).replace("; wv)", ")").replace(Regex("Version/\\d+\\.\\d+ "), "")

    fun userAgent(v: WebView, desktop: Boolean): String {
        // Without "; wv" sites treat AndroidCraft like Chrome (some refuse "WebViews").
        val ua = WebSettings.getDefaultUserAgent(v.context).replace("; wv)", ")").replace(Regex("Version/\\d+\\.\\d+ "), "")
        if (!desktop) return ua
        val chrome = Regex("Chrome/[\\d.]+").find(ua)?.value ?: "Chrome/130.0.0.0"
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun createView(t: Tab): WebView {
        val act = MainActivity.act
        // Websites are told "dark" only when Dark websites is on (else the phone's dark app
        // theme made some sites half dark: black background behind dark text).
        val dark = pagesDark()
        val v = PageView(android.view.ContextThemeWrapper(act, if (dark) R.style.SuppaPageDark else R.style.SuppaPageLight))
        t.darkView = dark
        act.timersFor(v)
        if (t.incognito && !useIncognitoProfile(v)) U.log("incognito tab shares cookies (WebView without profiles)")
        t.view = v
        viewTab[v] = t
        v.setBackgroundColor(android.graphics.Color.parseColor(Prefs.color("bg")))
        with(v.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // All of the page is drawn ready, not only what shows: while the address bar shows,
            // the bottom of the page (as tall as the bar) is off the screen, and when the bar
            // slides away that strip is there at once (no empty strip for a moment).
            // (Only the tab on screen is attached.)
            offscreenPreRaster = true
            setGeolocationEnabled(true)
            allowFileAccess = false
            textZoom = Prefs.textZoom
            userAgentString = userAgent(v, t.desktop)
            if (t.incognito) cacheMode = WebSettings.LOAD_NO_CACHE
            saveFormData = false
        }
        applyDark(v)
        CookieManager.getInstance().setAcceptThirdPartyCookies(v, true)
        Bridge.attach(v) { view, host, text -> tabOf(view)?.let { PagesHost.onMessage(it, view, host, text) } }
        Content.attach(t, v)
        v.webViewClient = PageClient()
        v.webChromeClient = PageChrome(t.incognito)
        v.setDownloadListener { url, ua, cd, mime, _ -> Downloads.start(t, url, ua, cd, mime) }
        // Long press on a link or image: AndroidCraft's own menu.
        v.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                lastTouch[0] = e.x
                lastTouch[1] = e.y
            }
            false
        }
        v.setOnLongClickListener { Menus.pageContext(t, v, lastTouch[0], lastTouch[1]) }
        return v
    }

    private val lastTouch = FloatArray(2)

    private fun pagesDark() = Prefs.darkPages && Prefs.dark

    /** Settings changed (text size, ad blocker...): applied to the loaded pages. */
    fun applySettings() {
        // Dark websites turned on or off: the pages are made again (a page's light or dark
        // preference is fixed when its view is made). They keep their back pages.
        val dark = pagesDark()
        val stale = tabs.filter { it.view != null && it.darkView != dark }
        if (stale.isNotEmpty()) {
            val cur = activeTab()
            for (t in stale) {
                t.view?.url?.let { if (it.startsWith("http")) t.url = it }
                t.history = historyOf(t)
                destroyView(t)
            }
            if (cur != null && cur in stale) { active = -1; activate(tabs.indexOf(cur)) }
            changed()
        }
        for (t in tabs) {
            val v = t.view ?: continue
            v.settings.textZoom = Prefs.textZoom
            applyDark(v)
            Content.attach(t, v)
        }
    }

    /** Settings -> Browsing -> Dark websites: light pages drawn dark while the theme is dark. */
    private fun applyDark(v: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) return
        try {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(v.settings, Prefs.darkPages && Prefs.dark)
        } catch (_: Exception) {
        }
    }

    fun setDesktop(t: Tab, on: Boolean) {
        t.desktop = on
        val v = t.view ?: return
        v.settings.userAgentString = userAgent(v, on)
        v.settings.loadWithOverviewMode = true
        v.reload()
    }

    private class PageClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
            val url = req.url.toString()
            val scheme = req.url.scheme?.lowercase() ?: ""
            if (scheme == "http" || scheme == "https") {
                if (!req.isForMainFrame) return false
                // An https:// try that the site sends back to http://: it has no secure version.
                val tried = upgraded[view]
                if (tried != null && scheme == "http" && req.isRedirect && U.siteOf(url) == U.siteOf(tried)) {
                    view.stopLoading()
                    askInsecure(view, url)
                    return true
                }
                if (!req.isRedirect) upgraded.remove(view)
                val cleaned = Links.clean(url)
                val up = Links.upgrade(cleaned)
                if (up != null) {
                    upgraded[view] = cleaned
                    view.loadUrl(up)
                    return true
                }
                if (cleaned != url) {
                    view.loadUrl(cleaned)
                    return true
                }
                heading[view] = url
                return false
            }
            if (scheme == "about" || scheme == "data" || scheme == "blob") return false
            // intent:, mailto:, tel:, market: ... -> the app that handles it, only after a tap
            // (an ad in a frame, or a page by itself, can't throw you into the Play Store).
            if (!req.isForMainFrame || !(req.hasGesture() || req.isRedirect)) {
                U.log("app link without a tap ignored: ${url.take(80)}")
                return true
            }
            try {
                val intent = if (scheme == "intent") Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, req.url)
                intent.addCategory(Intent.CATEGORY_BROWSABLE)
                intent.component = null
                intent.selector = null
                MainActivity.act.startActivity(intent)
            } catch (e: Exception) {
                if (scheme == "intent") {
                    val fallback = try { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") } catch (_: Exception) { null }
                    if (fallback != null) view.loadUrl(fallback)
                }
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
            val url = req.url.toString()
            Bridge.serve(url, incognito = viewTab[view]?.incognito == true)?.let { return it }
            if (req.isForMainFrame) return null
            if (!Prefs.adblock) return null
            // (This thread is not the main one: the list of tabs may be changing right now.)
            val t = viewTab[view] ?: return null
            val page = pageUrl[view] ?: return null
            if (Prefs.isAllowed(U.hostOf(page))) return null
            if (AdBlock.shouldBlock(url, page, req.requestHeaders["Accept"] ?: "")) {
                t.blocked++
                // (Many at once on an ad-heavy page: the count is shown a few times a second at most.)
                if (!blockedPending) {
                    blockedPending = true
                    U.later(300) { blockedPending = false; requestSync() }
                }
                return WebResourceResponse("text/plain", "utf-8", 200, "OK", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
            }
            return null
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            val t = tabOf(view) ?: return
            if (t === activeTab()) { if (!MainActivity.act.barShown()) U.log("bar: show (page started $url)"); MainActivity.act.showBar(true) }
            t.reader = false
            // A new page: the old one's sound has stopped (else it would keep the tab awake).
            t.playing = false
            pageUrl[view] = url
            t.url = url
            t.loading = true
            t.blocked = 0
            t.favicon = ""
            changed()
        }

        override fun onPageFinished(view: WebView, url: String) {
            val t = tabOf(view) ?: return
            if (t === activeTab()) { Gestures.loaded(); MainActivity.act.warm() }
            if (url.startsWith("https:") && upgraded[view]?.let { U.siteOf(it) == U.siteOf(url) } == true) upgraded.remove(view)
            t.loading = false
            t.progress = 100
            if (url.startsWith("http")) t.url = url
            pageUrl[view] = url
            // The site's icon address (like WebView2's FaviconUri).
            view.evaluateJavascript(
                "(function(){var l=document.querySelector('link[rel~=\"icon\"],link[rel=\"apple-touch-icon\"]');return l?l.href:(location.protocol.indexOf('http')===0?location.origin+'/favicon.ico':'');})()",
            ) { r ->
                val icon = r?.trim('"') ?: ""
                if (icon.startsWith("http")) {
                    t.favicon = icon
                    if (!t.incognito) {
                        History.setIcon(t.url, icon)
                        Saved.learnIcon(t.url, icon)
                    }
                    changed()
                }
            }
            if (t === activeTab()) U.later(400) { captureThumb(t) }
            changed()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            val t = tabOf(view) ?: return
            t.url = url
            pageUrl[view] = url
            if (!t.incognito && url.startsWith("http") && !isReload) History.visit(url, view.title ?: "")
            changed()
        }

        override fun onReceivedError(view: WebView, req: WebResourceRequest, err: WebResourceError) {
            if (!req.isForMainFrame) return
            if (tabOf(view) === activeTab()) Gestures.loaded()
            // The https:// try of an http:// link could not connect: ask about the http:// page.
            val tried = upgraded[view] ?: return
            if (req.url.scheme == "https" && U.siteOf(req.url.toString()) == U.siteOf(tried)) {
                val e = err.errorCode
                if (e == ERROR_CONNECT || e == ERROR_FAILED_SSL_HANDSHAKE || e == ERROR_TIMEOUT || e == ERROR_UNKNOWN || e == ERROR_IO) askInsecure(view, tried)
            }
        }

        /** A certificate problem (expired, wrong site, unknown issuer): like Chrome, a warning first. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, err: SslError) {
            val tried = upgraded[view]
            if (tried != null && U.siteOf(err.url) == U.siteOf(tried)) {
                handler.cancel()
                askInsecure(view, tried)
                return
            }
            val site = U.siteOf(err.url).ifEmpty { err.url }
            if (site in sslAllowed) { handler.proceed(); return }
            // Something inside the page (an ad, an image of another site): not loaded,
            // without a warning over the whole page (like Chrome). Only the page itself asks.
            val errSite = U.siteOf(err.url)
            val main = listOfNotNull(pageUrl[view], heading[view], view.url).map { U.siteOf(it) }
            if (main.isNotEmpty() && errSite !in main) { handler.cancel(); return }
            val why = when (err.primaryError) {
                SslError.SSL_EXPIRED -> "Its security certificate has expired."
                SslError.SSL_IDMISMATCH -> "Its security certificate is for another site."
                SslError.SSL_UNTRUSTED -> "Its security certificate is not from a trusted issuer."
                SslError.SSL_NOTYETVALID -> "Its security certificate is not valid yet (is the phone's date right?)."
                SslError.SSL_DATE_INVALID -> "Its security certificate has a wrong date (is the phone's date right?)."
                else -> "Its security certificate has a problem."
            }
            Popup.dialog(
                "Your connection to $site is not private",
                "$why Someone may be trying to read or change what you send to it.",
                listOf("Back to safety", "Continue anyway"),
            ) { i ->
                if (i == 1) {
                    sslAllowed.add(site)
                    handler.proceed()
                } else {
                    handler.cancel()
                }
            }
        }

        override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String) {
            Popup.login(host) { user, pass -> if (user == null) handler.cancel() else handler.proceed(user, pass) }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // The page's engine process crashed or was killed: only this tab reloads.
            val t = tabOf(view)
            U.log("page process gone (crash=${detail.didCrash()}) ${t?.url}")
            if (t != null) {
                t.history = historyOf(t)
                destroyView(t)
                if (t === activeTab()) {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (detail.didCrash() && t.crashedAt != 0L && now - t.crashedAt < 30_000) {
                        // The same page crashed again right away: not loaded again by itself (it would
                        // crash over and over). Reload tries again.
                        t.crashedAt = 0L
                        t.loading = false
                        U.later(300) { Popup.message("This page stopped working", "It may need more memory than the phone has free. Tap reload to try again.") }
                    } else {
                        if (detail.didCrash()) t.crashedAt = now
                        U.later(100) { if (t.view == null && t === activeTab()) activate(tabs.indexOf(t)) }
                    }
                }
                changed()
            } else {
                (view.parent as? ViewGroup)?.removeView(view)
                view.destroy()
            }
            return true
        }
    }

    /** Sites whose certificate problem you accepted (until AndroidCraft closes, like Chrome). */
    private val sslAllowed = mutableSetOf<String>()

    /** Where each view's page is going (a link tapped, an address typed): its certificate warning is the page's own. */
    private val heading = java.util.concurrent.ConcurrentHashMap<WebView, String>()

    /** The main-frame address of each view (read on the request thread). */
    private val pageUrl = java.util.concurrent.ConcurrentHashMap<WebView, String>()
    private val viewTab = java.util.concurrent.ConcurrentHashMap<WebView, Tab>()

    /** The video on full screen ends (Back, a link from another app). */
    fun exitVideo() {
        val chrome = activeView()?.webChromeClient
        if (chrome is PageChrome) chrome.exitVideo() else MainActivity.act.hideFullscreenView()
    }

    private const val STOP_DIALOGS = "Don't let this page show more dialogs"

    private class PageChrome(private val incognito: Boolean) : WebChromeClient() {
        override fun onReceivedTitle(view: WebView, title: String?) {
            val t = tabOf(view) ?: return
            t.title = title ?: ""
            if (!t.incognito && t.url.startsWith("http")) History.setTitle(t.url, t.title)
            changed()
        }

        override fun onProgressChanged(view: WebView, p: Int) {
            val t = tabOf(view) ?: return
            t.progress = p
            if (t === activeTab()) Bar.progress(p)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val opener = tabOf(view) ?: return false
            // No pop-ups without a tap, unless you allowed them for the site.
            if (!isUserGesture && !Prefs.hostIn(Prefs.popupAllow, U.hostOf(opener.url))) {
                if (opener === activeTab()) popupBlocked(opener)
                return false
            }
            val t = Tab(nextId++, "", opener.incognito)
            t.openerId = opener.id
            val idx = tabs.indexOf(opener) + 1
            tabs.add(idx, t)
            inheritGroup(idx, opener)
            val v = createView(t)
            (resultMsg.obj as WebView.WebViewTransport).webView = v
            resultMsg.sendToTarget()
            activate(idx)
            return true
        }

        override fun onCloseWindow(window: WebView) {
            tabOf(window)?.let { closeTab(tabs.indexOf(it)) }
        }

        private var custom: View? = null
        private var customCb: CustomViewCallback? = null

        override fun onShowCustomView(v: View, cb: CustomViewCallback) {
            // Another video already full screen: it ends first.
            customCb?.let { try { it.onCustomViewHidden() } catch (_: Exception) { } }
            MainActivity.act.showBar(false)
            custom = v
            customCb = cb
            MainActivity.act.showFullscreenView(v)
        }

        override fun onHideCustomView() {
            custom = null
            customCb = null
            MainActivity.act.hideFullscreenView()
        }

        /** Back (or a link from another app) while a video is full screen: the page itself is told it ends. */
        fun exitVideo() {
            val cb = customCb
            if (cb == null) { onHideCustomView(); return }
            try { cb.onCustomViewHidden() } catch (_: Exception) { }
            // (The page answers with onHideCustomView; if it didn't, the video still goes.)
            if (custom != null) onHideCustomView()
        }

        override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            val intent = try { params.createIntent() } catch (_: Exception) { return false }
            if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            MainActivity.act.pickFiles(intent) { uris -> cb.onReceiveValue(uris) }
            return true
        }

        override fun onPermissionRequest(req: PermissionRequest) {
            U.ui { Perms.webRequest(req, incognito) }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) {
            Perms.location(origin, cb, incognito)
        }

        // A page that shows dialogs again and again (an alert in a loop would never let you
        // leave it): from its third one, a button stops them until it loads another page.
        private var dialogs = 0
        private var dialogsPage = ""
        private var dialogsStopped = false

        /** Dialogs of [view]'s page may show; counted, and the stop button wanted with this one. */
        private fun dialogOk(view: WebView): Boolean {
            val page = view.url ?: ""
            if (page != dialogsPage) { dialogsPage = page; dialogs = 0; dialogsStopped = false }
            if (dialogsStopped) return false
            dialogs++
            return true
        }

        private fun dialogTitle(url: String, pattern: String) =
            U.siteOf(url).takeIf { it.isNotEmpty() }?.let { I18n.f(pattern, it) } ?: I18n.t(if (pattern == "{} says") "This page says" else "This page asks")

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
            if (!dialogOk(view)) { result.confirm(); return true }
            val buttons = if (dialogs >= 3) listOf("OK", STOP_DIALOGS) else listOf("OK")
            Popup.dialog(dialogTitle(url, "{} says"), message, buttons, center = true) { i ->
                if (i == 1) dialogsStopped = true
                result.confirm()
            }
            return true
        }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            if (!dialogOk(view)) { result.cancel(); return true }
            val buttons = if (dialogs >= 3) listOf("OK", "Cancel", STOP_DIALOGS) else listOf("OK", "Cancel")
            Popup.dialog(dialogTitle(url, "{} asks"), message, buttons, center = true) { i ->
                if (i == 2) dialogsStopped = true
                if (i == 0) result.confirm() else result.cancel()
            }
            return true
        }

        override fun onJsPrompt(view: WebView, url: String, message: String, def: String?, result: JsPromptResult): Boolean {
            if (!dialogOk(view)) { result.cancel(); return true }
            Popup.prompt(message, def ?: "") { v -> if (v == null) result.cancel() else result.confirm(v) }
            return true
        }

        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }

    private var popupAskedAt = 0L

    /** A site opened a pop-up by itself: a small question lets you allow them for that site. */
    private fun popupBlocked(t: Tab) {
        val now = System.currentTimeMillis()
        if (now - popupAskedAt < 20_000 || Popup.isOpen()) return
        popupAskedAt = now
        val site = U.siteOf(t.url)
        if (site.isEmpty()) return
        Popup.dialog("Pop-up blocked", I18n.f("{} tried to open a new tab by itself.", site), listOf("OK", I18n.f("Always allow on {}", site))) { i ->
            if (i == 1 && site !in Prefs.popupAllow) {
                Prefs.popupAllow.add(site)
                Prefs.save()
                t.view?.reload()
            }
        }
    }

    // ---- thumbnails for the tab grid ------------------------------------------------------

    fun thumbFor(id: Int): ByteArray? = byId(id)?.thumb

    /** A small picture of the page as it is on screen (PixelCopy of the window). */
    fun captureThumb(t: Tab, done: (() -> Unit)? = null) {
        val v = t.view
        // Only the page itself: not while the tabs screen or a menu covers it.
        if (v == null || !v.isAttachedToWindow || v.width < 10 || v.height < 10 || Switcher.isOpen() || Popup.isOpen()) {
            done?.invoke()
            return
        }
        val loc = IntArray(2)
        v.getLocationInWindow(loc)
        // Only what is on screen: while the address bar shows, the page's bottom is below the
        // window (a copy that reaches outside the window fails).
        val win = MainActivity.act.window.decorView
        val src = Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        if (!src.intersect(0, 0, win.width, win.height) || src.width() < 10 || src.height() < 10) { done?.invoke(); return }
        val w = src.width()
        val h = src.height()
        val scale = 360f / w
        // Copied straight at its small size (scaled while copied: no full-screen picture to make and shrink).
        val bmp = try { Bitmap.createBitmap(360, (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888) } catch (_: Throwable) { done?.invoke(); return }
        try {
            PixelCopy.request(MainActivity.act.window, src, bmp, { res ->
                if (res == PixelCopy.SUCCESS) {
                    U.bg {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 72, out)
                        bmp.recycle()
                        val bytes = out.toByteArray()
                        // Stored right away (never an incognito page): the grid keeps the picture
                        // after the page is unloaded, and after a restart or an update.
                        val name = if (t.incognito) "" else try {
                            val n = "t${System.currentTimeMillis()}_${t.id}.jpg"
                            thumbsDir().mkdirs()
                            File(thumbsDir(), n).writeBytes(bytes)
                            n
                        } catch (_: Exception) { "" }
                        U.ui {
                            t.thumb = bytes
                            t.thumbVer++
                            if (name.isNotEmpty()) {
                                t.thumbFile = name
                                changed()
                            }
                            Switcher.refresh()
                            done?.invoke()
                        }
                    }
                } else {
                    bmp.recycle()
                    done?.invoke()
                }
            }, U.main)
        } catch (e: Exception) {
            done?.invoke()
        }
    }

    // ---- groups (groups.rs) ---------------------------------------------------------------

    private fun newGroup(): Int {
        val id = nextGroup++
        val used = groups.map { it.color }
        val color = GROUP_COLORS.map { it.second }.firstOrNull { it !in used } ?: GROUP_COLORS[(id - 1) % GROUP_COLORS.size].second
        groups.add(Group(id, "", color, false))
        return id
    }

    fun cleanupGroups() {
        val used = tabs.map { it.group }.filter { it != 0 }.toSet()
        groups.removeAll { it.id !in used }
    }

    private fun keepActive(t: Tab?) {
        if (t != null) active = tabs.indexOf(t).coerceAtLeast(0)
    }

    /** Dropped tab [from] on tab [target] (and held): they form a group. Returns a new group's id. */
    fun groupWith(from: Int, target: Int): Int {
        if (from !in tabs.indices || target !in tabs.indices || from == target) return 0
        val act = activeTab()
        var created = 0
        val gid = if (tabs[target].group == 0) newGroup().also { tabs[target].group = it; created = it } else tabs[target].group
        val t = tabs.removeAt(from)
        t.group = gid
        val last = tabs.indexOfLast { it.group == gid }
        tabs.add(last + 1, t)
        keepActive(act)
        groups.firstOrNull { it.id == gid }?.collapsed = false
        cleanupGroups()
        changed()
        return created
    }

    private fun afterMove(idx: Int) {
        val left = if (idx > 0) tabs[idx - 1].group else 0
        val right = tabs.getOrNull(idx + 1)?.group ?: 0
        val own = tabs[idx].group
        tabs[idx].group = when {
            left != 0 && left == right -> left
            own != 0 && (own == left || own == right) -> own
            else -> 0
        }
        cleanupGroups()
    }

    private fun inheritGroup(idx: Int, opener: Tab) {
        if (opener.group != 0) tabs[idx].group = opener.group
    }

    fun addToNewGroup(idx: Int): Int {
        if (idx !in tabs.indices) return 0
        val act = activeTab()
        val id = newGroup()
        val old = tabs[idx].group
        val t = tabs.removeAt(idx)
        t.group = id
        val at = if (old != 0) tabs.indexOfLast { it.group == old }.let { if (it >= 0) it + 1 else idx } else idx
        tabs.add(at.coerceAtMost(tabs.size), t)
        keepActive(act)
        cleanupGroups()
        changed()
        return id
    }

    fun removeFromGroup(idx: Int) {
        val old = tabs.getOrNull(idx)?.group ?: return
        if (old == 0) return
        val act = activeTab()
        val t = tabs.removeAt(idx)
        t.group = 0
        val at = tabs.indexOfLast { it.group == old }.let { if (it >= 0) it + 1 else idx }
        tabs.add(at.coerceAtMost(tabs.size), t)
        keepActive(act)
        cleanupGroups()
        changed()
    }

    fun toggleGroup(gid: Int) {
        val g = groups.firstOrNull { it.id == gid } ?: return
        g.collapsed = !g.collapsed
        changed()
    }

    fun ungroup(gid: Int) {
        tabs.filter { it.group == gid }.forEach { it.group = 0 }
        cleanupGroups()
        changed()
    }

    fun closeGroup(gid: Int) {
        while (true) {
            val i = tabs.indexOfFirst { it.group == gid }
            if (i < 0) break
            closeTab(i)
        }
    }

    fun renameGroup(gid: Int, name: String) {
        groups.firstOrNull { it.id == gid }?.name = name.trim().filter { !it.isISOControl() }.take(40)
        changed()
    }

    fun setGroupColor(gid: Int, color: String) {
        groups.firstOrNull { it.id == gid }?.color = color
        changed()
    }

    fun groupsJson() = JSONArray().apply {
        groups.forEach { put(U.obj("id" to it.id, "name" to it.name, "color" to it.color, "collapsed" to it.collapsed)) }
    }

    // ---- changes -> bar, tab grid, session --------------------------------------------------

    private var syncPending = false
    private var savePending = false

    @Volatile private var blockedPending = false

    fun requestSync() {
        if (syncPending) return
        syncPending = true
        U.ui {
            U.later(50) {
                syncPending = false
                Bar.sync()
                Switcher.refresh()
            }
        }
    }

    fun changed() {
        requestSync()
        if (!savePending) {
            savePending = true
            U.later(2000) {
                savePending = false
                // While you browse: only the list of tabs (quick). Their back pages and
                // pictures are saved when you leave AndroidCraft.
                saveSession(full = false)
            }
        }
    }

    // ---- session.txt (same format as on Windows; incognito tabs are never saved) ------------

    private fun sessionFile() = File(U.dataDir(), "session.txt")

    private val sessionNext = java.util.concurrent.atomic.AtomicReference<String?>()
    private val sessionLock = Any()

    /** A backup is being restored: its session.txt is never overwritten on the way out. */
    @Volatile var sessionFrozen = false

    private fun writeSession(text: String, now: Boolean) {
        if (sessionFrozen) return
        sessionNext.set(text)
        val w = { synchronized(sessionLock) { sessionNext.getAndSet(null)?.let { if (!sessionFrozen) U.writeAtomic(sessionFile(), it) } } }
        if (now) w() else U.bg { w() }
    }

    private val filesLock = Any()

    private fun thumbsDir() = File(U.ctx.filesDir, "thumbs")

    /** A tab's saved pages from its file (only if they are this same page's: the tabs may have moved). */
    // (No lock: a save reads every tab's file before it writes the files again.)
    fun readHistory(f: File, url: String): ByteArray? = try {
        val b = f.readBytes()
        val n = java.nio.ByteBuffer.wrap(b, 0, 4).int
        if (n in 0..b.size - 4 && String(b, 4, n) == url) b.copyOfRange(4 + n, b.size) else null
    } catch (_: Exception) { null }

    /** [sync]: written before this returns (AndroidCraft is about to close, e.g. for an update). */
    fun saveSession(full: Boolean = true, sync: Boolean = false) {
        val normal = tabs.filter { !it.incognito }
        val act = activeTab()
        val activeIdx = if (act != null && !act.incognito) normal.indexOf(act) else 0
        val sb = StringBuilder("${activeIdx.coerceAtLeast(0)}\n")
        // (a tab that has no address yet, e.g. a pop-up still opening, keeps its line)
        normal.forEach { sb.append(it.url.ifEmpty { Prefs.home }.replace('\n', ' ')).append('\n') }
        val used = normal.map { it.group }.toSet()
        groups.filter { it.id in used }.forEach {
            sb.append("#group\t${it.id}\t${it.color}\t${if (it.collapsed) 1 else 0}\t${it.name.replace('\t', ' ').replace('\n', ' ')}\n")
        }
        normal.forEachIndexed { i, t ->
            if (t.group != 0) sb.append("#tabgroup\t$i\t${t.group}\n")
            if (t.keepAwake) sb.append("#tabawake\t$i\n")
            if (t.title.isNotEmpty()) sb.append("#tabtitle\t$i\t${t.title.replace('\t', ' ').replace('\n', ' ')}\n")
            if (t.thumbFile.isNotEmpty()) sb.append("#tabthumb\t$i\t${t.thumbFile}\n")
        }
        // While you browse: written in the background (the newest list wins). On the way out: now.
        writeSession(sb.toString(), now = full || sync)
        if (!full) return
        // Each tab's earlier pages, so Back still goes back after a restart. Each file starts
        // with the tab's address, so it is only given back to that same page.
        // (Pages of a tab not opened since the start are still only in their file: read on the way.)
        val later = normal.filter { it.view == null && it.historyPending() }.toHashSet()
        val hist = normal.map { t -> if (t in later) null else historyOf(t)?.let { t.url to it } }
        // A picture that has no file yet (from before 0.5.8): it gets one now.
        val missing = normal.filter { it.thumbFile.isEmpty() && it.thumb != null }.map { t ->
            t.thumbFile = "t${System.currentTimeMillis()}_${t.id}.jpg"
            t.thumbFile to t.thumb!!
        }
        if (missing.isNotEmpty()) {
            // (Their names go into session.txt too.)
            val i0 = sb.length
            normal.forEachIndexed { i, t -> if (missing.any { it.first == t.thumbFile }) sb.append("#tabthumb\t$i\t${t.thumbFile}\n") }
            if (sb.length > i0) writeSession(sb.toString(), now = true)
        }
        val keep = normal.map { it.thumbFile }.filter { it.isNotEmpty() }.toSet()
        val hdir = File(U.ctx.filesDir, "history")
        val dir = thumbsDir()
        val write = {
            // (Read before any file is written again.)
            val all = if (later.isEmpty()) hist else hist.mapIndexed { i, h ->
                h ?: normal[i].takeIf { it in later }?.let { t -> t.history?.let { t.url to it } }
            }
            synchronized(filesLock) {
                hdir.mkdirs()
                hdir.listFiles()?.forEach { it.delete() }
                all.forEachIndexed { i, h ->
                    if (h != null && h.second.size < 2_000_000) {
                        val url = h.first.toByteArray()
                        File(hdir, "$i.bin").writeBytes(java.nio.ByteBuffer.allocate(4).putInt(url.size).array() + url + h.second)
                    }
                }
                dir.mkdirs()
                missing.forEach { (n, b) -> try { File(dir, n).writeBytes(b) } catch (_: Exception) { } }
                // Pictures of closed tabs go (not one just taken: its tab may not know it yet).
                val old = System.currentTimeMillis() - 60_000
                dir.listFiles()?.forEach { if (it.name !in keep && it.lastModified() < old) it.delete() }
                // (Pictures of AndroidCraft before 0.5.8, in the cache.)
                File(U.ctx.cacheDir, "thumbs").takeIf { it.isDirectory }?.deleteRecursively()
            }
        }
        if (sync) write() else U.bg { write() }
    }

    /** Start: the tabs from last time (only the selected one loads). */
    fun restore(activateSaved: Boolean = true): Boolean {
        if (!Prefs.restoreSession) return false
        val text = U.readText(sessionFile()) ?: return false
        val lines = text.lines()
        val activeIdx = lines.firstOrNull()?.trim()?.toIntOrNull() ?: 0
        val urls = lines.drop(1).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (urls.isEmpty()) return false
        // (Pictures of AndroidCraft before 0.5.8, in the cache.)
        val dir = File(U.ctx.cacheDir, "thumbs").takeIf { it.isDirectory }
        // Their files are only noted here: each is read when its tab needs it (a quicker start).
        val hdir = File(U.ctx.filesDir, "history")
        val saved = hdir.list()?.toHashSet() ?: emptySet<String>()
        urls.forEachIndexed { i, u ->
            val t = Tab(nextId++, u, false)
            if (dir != null) File(dir, "$i.jpg").takeIf { it.isFile }?.let { t.thumbFrom(it) }
            if ("$i.bin" in saved) t.historyFrom(File(hdir, "$i.bin"))
            tabs.add(t)
        }
        val thumbs = thumbsDir().list()?.toHashSet() ?: emptySet<String>()
        for (line in lines.filter { it.startsWith("#") }) {
            val p = line.split('\t')
            when (p.firstOrNull()) {
                "#group" -> if (p.size >= 4) p[1].toIntOrNull()?.let { id ->
                    groups.add(Group(id, p.drop(4).joinToString(" "), p[2], p[3] == "1"))
                    nextGroup = maxOf(nextGroup, id + 1)
                }
                "#tabgroup" -> if (p.size == 3) {
                    val i = p[1].toIntOrNull()
                    val g = p[2].toIntOrNull()
                    if (i != null && g != null) tabs.getOrNull(i)?.group = g
                }
                "#tabawake" -> if (p.size == 2) p[1].toIntOrNull()?.let { tabs.getOrNull(it)?.keepAwake = true }
                "#tabtitle" -> if (p.size >= 3) p[1].toIntOrNull()?.let { tabs.getOrNull(it)?.title = p.drop(2).joinToString(" ") }
                "#tabthumb" -> if (p.size == 3 && !p[2].contains('/')) p[1].toIntOrNull()?.let { i ->
                    val t = tabs.getOrNull(i) ?: return@let
                    if (p[2] in thumbs) {
                        t.thumbFrom(File(thumbsDir(), p[2]))
                        t.thumbFile = p[2]
                    }
                }
            }
        }
        cleanupGroups()
        active = -1
        // Opening a link from another app: it becomes the active tab, the saved one waits.
        if (activateSaved) activate(activeIdx.coerceIn(0, tabs.size - 1)) else active = activeIdx.coerceIn(0, tabs.size - 1)
        return true
    }
}
