package com.suppa.browser

import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import org.json.JSONObject

/**
 * The bar: ui.html (+ the phone parts mobile.css / mobile.js) in a WebView that
 * fills the screen behind the page. Its rows (address bar, saved tabs) sit at the
 * top and/or bottom; the page covers the rest (#hole).
 */
object Bar {
    lateinit var view: WebView
    var ready = false
    var accent = "#b07cff"
    var bg = "#161616"
    var updateAvailable = false

    /** Bar CSS px -> screen px inside the stage. */
    fun px(css: Double): Float = (css * Bridge.scale() * U.density()).toFloat()

    fun post(json: String) {
        if (ready) Bridge.send(view, json)
    }

    fun post(o: JSONObject) = post(o.toString())

    fun onMessage(json: String) {
        val v = try { JSONObject(json) } catch (_: Exception) { return }
        val s = { k: String -> v.optString(k) }
        val n = { k: String -> v.optDouble(k, 0.0) }
        when (s("cmd")) {
            "ready" -> {
                ready = true
                // A (re)loaded bar knows nothing yet.
                lastSync = ""
                lastProgress = -1
                buttons = emptyList()
                U.log("startup: bar ready at ${System.currentTimeMillis() - U.startedAt} ms")
                pushTheme()
                sync()
                Saved.sync()
                Downloads.syncBar()
                postUpdate()
            }
            "navigate" -> {
                Tabs.navigateActive(s("text"))
                MainActivity.act.hideKeyboard()
            }
            "run" -> Commands.run(s("name"))
            "star" -> Saved.toggleActive()
            "menu" -> {
                val x = px(n("x"))
                val y = px(n("y"))
                when (s("which")) {
                    "adblock" -> Menus.adblock(x, y)
                    "downloads" -> Downloads.menu(x, y)
                    else -> Menus.main(x, y)
                }
            }
            "tabs_menu" -> Menus.tabsButton(px(n("x")), px(n("y")))
            "tabs" -> Switcher.open()
            "saved_open", "saved_folder", "saved_menu", "saved_move" -> Saved.onBarMessage(s("cmd"), v)
            "set_theme" -> {
                bg = s("bg").ifEmpty { bg }
                MainActivity.act.applyTheme(v.optBoolean("dark", true), bg)
            }
            "accent" -> accent = s("color")
            "focus_page" -> Tabs.activeView()?.requestFocus()
            "typing" -> MainActivity.act.setTyping(v.optBoolean("on"))
            "suggest" -> {
                val seq = v.optInt("seq")
                val text = s("text")
                Suggest.query(text) { local ->
                    post(U.obj("type" to "suggest", "seq" to seq, "items" to local))
                    // Then the search engine's suggestions, when they come.
                    Suggest.fromEngine(text) { words -> post(U.obj("type" to "suggest", "seq" to seq, "items" to Suggest.merge(local, text, words))) }
                }
            }
            "suggest_open" -> {
                val id = v.optInt("tab")
                val i = Tabs.tabs.indexOfFirst { it.id == id }
                if (id != 0 && i >= 0) Tabs.activate(i) else Tabs.navigateActive(s("url"))
                MainActivity.act.hideKeyboard()
            }
            "swipe_tab" -> if (Prefs.swipeTabs) Tabs.switchBy(n("d").toInt())
            "site_info" -> Commands.run("site_info")
            "hole" -> MainActivity.act.setHole(px(n("top")), px(n("bottom")))
            "find" -> Find.onMessage(v)
            "buttons" -> {
                val a = v.optJSONArray("list")
                buttons = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
                    a.optJSONObject(i)?.let { Btn(it.optString("id"), it.optDouble("x"), it.optDouble("y"), it.optDouble("w"), it.optDouble("h")) }
                }
            }
        }
    }

    /** Theme, accent, sizes and layout for the bar (it answers with set_theme). */
    fun pushTheme() {
        val pos = U.obj("nav" to Prefs.navPos, "saved" to Prefs.savedPos)
        post(
            U.obj(
                "type" to "init", "dark" to Prefs.dark, "accent" to Prefs.accentForBar(), "saved" to Prefs.showSaved,
                // No tab row on a phone: the tabs are in their own screen (the tabs button).
                "rows" to U.jarr(listOf(0, Prefs.rowNav, Prefs.rowSaved)), "radius" to Prefs.radius,
                "colors" to Prefs.colorsJson(), "on_accent" to Prefs.onAccent,
                "order" to U.jarr(Prefs.rowOrder), "pos" to pos, "squircle" to (Prefs.cornerShape == "squircle"),
                "icons" to Prefs.iconPack, "scale" to Bridge.scale(), "swipe" to Prefs.swipeTabs,
            ),
        )
        Popup.theme()
        Switcher.theme()
    }

    fun postUpdate() {
        post(U.obj("type" to "update", "available" to updateAvailable, "building" to false))
    }

    fun progress(p: Int) {
        if (p == lastProgress) return
        lastProgress = p
        post(U.obj("type" to "progress", "p" to p))
    }

    fun tabTitle(t: Tab) = when {
        t.title.isNotEmpty() -> t.title
        NewTab.isNewTab(t.url) -> "New Tab"
        else -> U.siteOf(t.url).ifEmpty { t.url }
    }

    /** The address bar's state: the active tab's address, back / forward, the tab count... */
    fun sync() {
        if (!ready) return
        val t = Tabs.activeTab()
        // A PDF shows its own address (not the viewer's).
        val url = t?.let { if (NewTab.isNewTab(it.url)) "" else Pdf.sourceOf(it.url) ?: it.url } ?: ""
        val v = t?.view
        val inc = t?.incognito ?: false
        val msg = U.obj(
                "type" to "sync", "active" to Tabs.active, "url" to url,
                "back" to (v?.canGoBack() ?: false), "fwd" to (v?.canGoForward() ?: false),
                "inc" to inc, "star" to (url.isNotEmpty() && Saved.contains(url)),
                "count" to Tabs.tabs.count { it.incognito == inc }, "progress" to (if (t?.loading == true) t.progress else 100),
                "secure" to url.startsWith("https:"),
            ).toString()
        // Nothing new (a title set again, another tab loading): the bar is not drawn again.
        if (msg == lastSync) return
        lastSync = msg
        post(msg)
    }

    // ---- taps on the bar's buttons, answered here ----
    // All of the app's web views share one engine thread: while a page loads or runs a long
    // script, the bar's own script waits for it, and so would a tap. The bar tells where its
    // buttons are ("buttons"); a tap on one is done here at once, and the bar's web view is
    // told the touch was cancelled (it still shows the press, and does not do it twice).

    private class Btn(val id: String, val x: Double, val y: Double, val w: Double, val h: Double)

    private var buttons = emptyList<Btn>()
    private var downBtn: Btn? = null
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    /** Called once the bar's view is made. */
    fun initTouch() {
        val slop = ViewConfiguration.get(view.context).scaledTouchSlop
        view.setOnTouchListener { _, e -> onTouch(e, slop) }
    }

    private fun hit(x: Float, y: Float): Btn? {
        val f = Bridge.scale() * U.density()
        val cx = x / f
        val cy = y / f
        return buttons.firstOrNull { cx >= it.x && cx < it.x + it.w && cy >= it.y && cy < it.y + it.h }
    }

    private fun onTouch(e: MotionEvent, slop: Int): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downBtn = hit(e.x, e.y)
                downX = e.x
                downY = e.y
                downAt = e.eventTime
            }
            MotionEvent.ACTION_MOVE -> if (downBtn != null && (Math.abs(e.x - downX) > slop || Math.abs(e.y - downY) > slop)) downBtn = null
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> downBtn = null
            MotionEvent.ACTION_UP -> {
                val b = downBtn ?: return false
                downBtn = null
                // A long press is the bar's own (the tabs button's menu): not a tap.
                if (e.eventTime - downAt >= ViewConfiguration.getLongPressTimeout() || hit(e.x, e.y) !== b) return false
                val c = MotionEvent.obtain(e)
                c.action = MotionEvent.ACTION_CANCEL
                view.onTouchEvent(c)
                c.recycle()
                press(b)
                return true
            }
        }
        return false
    }

    /** What the bar's own script does on a click of that button (ui.js, mobile.js). */
    private fun press(b: Btn) {
        val x = px(b.x + b.w)
        val y = px(b.y + b.h + 4)
        when (b.id) {
            "back" -> Commands.run("back")
            "fwd" -> Commands.run("forward")
            "reload" -> Commands.run("reload")
            "home" -> Commands.run("home")
            "star" -> if (Tabs.activeTab()?.incognito == false) Saved.toggleActive()
            "dl" -> Downloads.menu(x, y)
            "menu" -> Menus.main(x, y)
            "tabsbtn" -> Switcher.open()
            "lock" -> Commands.run("site_info")
        }
    }

    private var lastSync = ""
    private var lastProgress = -1
}
