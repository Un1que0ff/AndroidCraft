package com.suppa.browser

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import org.json.JSONArray
import org.json.JSONObject

/**
 * The tabs screen (the tabs button next to the address bar): every tab as a
 * tile with a picture of its page, like Chrome on a phone. scripts/tabs.html.
 * Tap = switch, × or swipe = close, long press = menu, hold and drag = sort,
 * drag onto another tile and hold = group.
 */
object Switcher {
    lateinit var view: WebView
    private var ready = false
    var shown = false
        private set
    private var loadedScale = 0f
    /** Which tabs are shown: normal or incognito. */
    private var incognito = false

    @SuppressLint("SetJavaScriptEnabled")
    fun init(stage: FrameLayout) {
        this.stage = stage
    }

    private lateinit var stage: FrameLayout

    /** Its page is made once the first page has loaded (not while AndroidCraft starts), or when first needed. */
    fun ensure() {
        if (::view.isInitialized) return
        make()
    }

    /** Its web view, at [at] among the stage's layers (-1: on top, as when first made). */
    private fun make(at: Int = -1) {
        view = WebView(stage.context).apply {
            settings.javaScriptEnabled = true
            setBackgroundColor(Color.parseColor(Prefs.color("bg")))
            visibility = View.GONE
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = Bridge.serve(r.url.toString(), true)
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                // The web engine's process went away (with every web view): a new one (else Android closed AndroidCraft).
                override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                    if (v === view) remake()
                    return true
                }
            }
        }
        Bridge.attach(view) { _, _, text -> onMessage(text) }
        stage.addView(view, at, FrameLayout.LayoutParams(-1, -1))
        load()
        MainActivity.act.relayout()
    }

    private fun remake() {
        val old = view
        if (shown) {
            shown = false
            Tabs.activeView()?.requestFocus()
        }
        // (In the same place among the layers: under the menus, as before.)
        val at = stage.indexOfChild(old)
        stage.removeView(old)
        old.destroy()
        make(at)
    }

    private fun load() {
        ready = false
        loadedScale = Bridge.scale()
        view.loadUrl("https://suppa.ui/tabs.html")
    }

    fun isOpen() = shown

    fun ready() = ::view.isInitialized

    fun open() {
        if (shown) return
        ensure()
        Find.close()
        Gestures.hideIndicator()
        MainActivity.act.hideKeyboard()
        incognito = Tabs.activeTab()?.incognito ?: false
        val t = Tabs.activeTab()
        val show = {
            shown = true
            theme()
            refresh()
            view.visibility = View.VISIBLE
            view.bringToFront()
            view.requestFocus()
            Bridge.send(view, "{\"type\":\"shown\"}")
        }
        if (t != null) Tabs.captureThumb(t) { if (!shown) show() } else show()
        // The picture can take a moment; never wait long for it.
        U.later(250) { if (!shown) show() }
    }

    fun close() {
        if (!shown) return
        shown = false
        view.visibility = View.GONE
        MainActivity.act.hideKeyboard()
        // The next time: all the tabs again, no search.
        Bridge.send(view, "{\"type\":\"search_reset\"}")
        Tabs.activeView()?.requestFocus()
    }

    fun theme() {
        if (!ready()) return
        if (loadedScale != Bridge.scale()) load()
        view.setBackgroundColor(Color.parseColor(Prefs.color("bg")))
        if (!ready) return
        Bridge.send(
            view,
            U.obj(
                "type" to "theme", "dark" to Prefs.dark, "accent" to Prefs.accentForBar(), "on_accent" to Prefs.onAccent,
                "colors" to Prefs.colorsJson(), "radius" to Prefs.radius, "squircle" to (Prefs.cornerShape == "squircle"),
                "icons" to Prefs.iconPack,
            ).toString(),
        )
    }

    fun refresh() {
        if (!ready || !shown) return
        val list = JSONArray()
        Tabs.tabs.forEachIndexed { i, t ->
            val fav = if (t.incognito || !t.favicon.startsWith("http")) "" else t.favicon
            list.put(
                U.obj(
                    "id" to t.id, "index" to i, "t" to Bar.tabTitle(t), "u" to (if (NewTab.isNewTab(t.url)) "" else t.url),
                    "f" to fav, "inc" to t.incognito, "g" to t.group, "s" to (if (t.loading) "loading" else if (t.view == null) "unloaded" else ""),
                    "th" to (if (t.hasThumb) "https://suppa.ui/thumb/${t.id}?v=${t.thumbVer}" else ""),
                ),
            )
        }
        Bridge.send(
            view,
            U.obj(
                "type" to "tabs", "tabs" to list, "groups" to Tabs.groupsJson(), "active" to Tabs.active, "inc" to incognito,
                "count" to Tabs.tabs.count { !it.incognito }, "count_inc" to Tabs.tabs.count { it.incognito },
            ).toString(),
        )
    }

    /** Tab search: the closed tabs and the history that match [q] (the open tabs are found by tabs.html). */
    private fun search(q: String, inc: Boolean) {
        if (q.isBlank()) return
        val low = q.lowercase()
        val closed = JSONArray()
        Tabs.closedMatching(inc).forEach { (n, title, url) ->
            if (closed.length() < 10 && (title.lowercase().contains(low) || url.lowercase().contains(low)))
                closed.put(U.obj("n" to n, "t" to title, "u" to url))
        }
        val send = { hist: JSONArray -> Bridge.send(view, U.obj("type" to "found", "q" to q, "closed" to closed, "hist" to hist).toString()) }
        // Incognito keeps no history.
        if (inc) return send(JSONArray())
        U.bg {
            val hist = try {
                val seen = HashSet<String>()
                val all = JSONObject(History.listJson(q, 0, 60)).optJSONArray("items") ?: JSONArray()
                val out = JSONArray()
                for (i in 0 until all.length()) {
                    val o = all.optJSONObject(i) ?: continue
                    if (out.length() < 25 && seen.add(o.optString("url"))) out.put(o)
                }
                out
            } catch (e: Exception) { JSONArray() }
            U.ui { if (shown) send(hist) }
        }
    }

    /** A new group asks for its name (inline, in the tab grid). */
    fun startRename(gid: Int) {
        if (gid == 0) return
        if (!shown) open()
        U.later(120) { Bridge.send(view, U.obj("type" to "group_rename", "id" to gid).toString()) }
    }

    /** Tab grid CSS px -> stage px. */
    private fun px(css: Double) = (css * Bridge.scale() * U.density()).toFloat()

    private fun onMessage(json: String) {
        val v = try { JSONObject(json) } catch (_: Exception) { return }
        val n = { k: String -> v.optInt(k) }
        when (v.optString("cmd")) {
            "ready" -> {
                ready = true
                theme()
                refresh()
            }
            "activate" -> {
                Tabs.activate(n("index"))
                close()
            }
            "close" -> Tabs.closeTab(n("index"))
            "new" -> {
                Tabs.openOrSwitch(null, true, v.optBoolean("inc"))
                close()
                U.later(150) { Bar.post(U.obj("type" to "focus_address")) }
            }
            "mode" -> {
                incognito = v.optBoolean("inc")
                refresh()
            }
            "menu" -> Menus.tab(n("index"), px(v.optDouble("x")), px(v.optDouble("y")), right = v.optDouble("x") > view.width / (2 * Bridge.scale() * U.density()))
            "group_menu" -> Menus.group(n("id"), px(v.optDouble("x")), px(v.optDouble("y")))
            "group_toggle" -> Tabs.toggleGroup(n("id"))
            "group_rename" -> Tabs.renameGroup(n("id"), v.optString("name"))
            "move" -> Tabs.move(n("from"), n("to"))
            "group" -> startRename(Tabs.groupWith(n("from"), n("target")))
            "more" -> Menus.switcherMenu(px(v.optDouble("x")), px(v.optDouble("y")), incognito)
            "done" -> if (Tabs.activeTab() != null) close()
            "search" -> search(v.optString("q"), v.optBoolean("inc"))
            "reopen" -> {
                Tabs.reopenClosedAt(n("n"))
                close()
            }
            "open_url" -> {
                val url = v.optString("url")
                if (url.startsWith("http")) {
                    if (v.optBoolean("inc")) Tabs.newIncognito(url) else Tabs.openOrSwitch(url, true, false, Tabs.tabs.size)
                    close()
                }
            }
        }
    }
}
