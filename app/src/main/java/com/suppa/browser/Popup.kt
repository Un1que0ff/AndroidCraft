package com.suppa.browser

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject

/** One menu item (popup.rs Item). */
class Item(var id: Long = 0, var label: String = "") {
    var key = ""
    var icon = ""
    var checked = false
    var enabled = true
    var sep = false
    var hot = false
    var drag = false
    var heading = false
    var para = false
    var sub = listOf<Item>()
    var ctx = listOf<Item>()
    var glyph = ""
    /** The end of the label that always shows (a file's extension): the rest is cut with "..." first. */
    var tail = ""
    var row = listOf<RowButton>()

    fun key(k: String) = apply { key = k }
    fun icon(i: String) = apply { icon = i }
    fun checked(c: Boolean) = apply { checked = c }
    fun enabled(e: Boolean) = apply { enabled = e }
    fun hot(h: Boolean) = apply { hot = h }
    fun draggable() = apply { drag = true }
    fun ctx(items: List<Item>) = apply { ctx = items }
    /** One of BrowserCraft's line icons (GLYPHS in menu.html), e.g. "newtab", "history", "settings". */
    fun glyph(g: String) = apply { glyph = g }
    fun tail(t: String) = apply { tail = t }

    /** (Only what is set: a menu of thousands of bookmarks, each with its own menu, is made and read a few times quicker.) */
    fun json(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("l", label)
        o.put("e", enabled)
        if (key.isNotEmpty()) o.put("k", key)
        if (icon.isNotEmpty()) o.put("i", icon)
        if (checked) o.put("c", true)
        if (sep) o.put("s", true)
        if (hot) o.put("h", true)
        if (drag) o.put("d", true)
        if (heading) o.put("H", true)
        if (para) o.put("P", true)
        if (glyph.isNotEmpty()) o.put("g", glyph)
        if (tail.isNotEmpty()) o.put("T", tail)
        if (row.isNotEmpty()) o.put("R", JSONArray().apply { row.forEach { put(U.obj("id" to it.id, "g" to it.glyph, "t" to it.title, "e" to it.enabled, "c" to it.on)) } })
        if (sub.isNotEmpty()) o.put("sub", JSONArray().apply { sub.forEach { put(it.json()) } })
        if (ctx.isNotEmpty()) o.put("ctx", JSONArray().apply { ctx.forEach { put(it.json()) } })
        return o
    }

    companion object {
        fun sep() = Item().apply { sep = true }
        fun sub(label: String, items: List<Item>) = Item(-1, label).apply { sub = items }
        fun heading(t: String) = Item(0, t).apply { heading = true }
        fun text(t: String) = Item(0, t).apply { para = true }
        /** A row of icon buttons (the top of the ≡ menu). */
        fun row(buttons: List<RowButton>) = Item(0, "").apply { row = buttons }
    }
}

/** A button in an icon row: picking it picks [id]. */
class RowButton(val id: Long, val glyph: String, val title: String, val enabled: Boolean = true, val on: Boolean = false)

/**
 * Themed menus and dialogs: scripts/menu.html in a small WebView over
 * everything else, the same page as the popup window on Windows.
 */
object Popup {
    private lateinit var stage: FrameLayout
    private lateinit var scrim: View
    lateinit var view: WebView
    private var ready = false
    private var queued: String? = null
    private var onPick: ((Long?) -> Unit)? = null
    /** Across the middle of the screen (under its button). */
    private var middle = false
    private var onReorder: ((Int, Int) -> Unit)? = null
    private var ax = 0f
    private var ay = 0f
    private var right = true
    private var center = false
    private var key = ""
    private var visible = false
    private var hiddenKey = ""
    private var hiddenAt = 0L
    private var loadedScale = 0f

    @SuppressLint("SetJavaScriptEnabled")
    fun init(stage: FrameLayout) {
        this.stage = stage
    }

    /** Its page is made once the first page has loaded (not while AndroidCraft starts), or when first needed. */
    fun ensure() {
        if (::view.isInitialized) return
        scrim = View(stage.context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            setOnClickListener { finish(null) }
        }
        stage.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        make()
    }

    /** Its web view, at [at] among the stage's layers (-1: on top, as when first made). */
    private fun make(at: Int = -1) {
        view = WebView(stage.context).apply {
            settings.javaScriptEnabled = true
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.INVISIBLE
            isVerticalScrollBarEnabled = false
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = Bridge.serve(r.url.toString(), true)
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                // The web engine's process went away (with every web view): a new one (else Android closed AndroidCraft).
                override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean {
                    if (v === view) remake()
                    return true
                }
            }
            elevation = U.dp(12f).toFloat()
        }
        Bridge.attach(view) { _, _, text -> onMessage(text) }
        stage.addView(view, at, FrameLayout.LayoutParams(U.dp(240f), U.dp(100f)))
        load()
    }

    /** A new menu page; the menu or dialog that was open closes (its answer: closed), the next waiting one shows. */
    private fun remake() {
        val old = view
        val at = stage.indexOfChild(old)
        stage.removeView(old)
        old.destroy()
        queued = null
        make(at)
        if (onPick != null || visible) finish(null)
    }

    private fun load() {
        ready = false
        loadedScale = Bridge.scale()
        view.loadUrl("https://suppa.ui/menu.html")
    }

    /** Theme changed: the next menu uses it; a new interface scale reloads the page. */
    fun theme() {
        if (!::view.isInitialized) return
        if (loadedScale != Bridge.scale()) load()
        view.setBackgroundColor(Color.TRANSPARENT)
    }

    fun isOpen() = visible || onPick != null

    /** A popup is on the screen right now. */
    fun isShown() = visible

    /** A menu as wide as this part of the screen (whatever its texts), or 0: as wide as its texts. */
    private var widthPart = 0f

    private fun showMsg(items: List<Item>): String = U.obj(
        "type" to "show", "items" to JSONArray().apply { items.forEach { put(it.json()) } }, "dark" to Prefs.dark,
        // (The 8 dp margins of place(), at any interface scale: a menu at its widest is never cut.)
        "maxw" to ((stage.width - stage.paddingLeft - stage.paddingRight - 2 * U.dp(8f)) / (Bridge.scale() * U.density())).toInt(),
        "fixw" to (if (widthPart <= 0f) 0 else minOf(
            (stage.width - stage.paddingLeft - stage.paddingRight) * widthPart / (Bridge.scale() * U.density()),
            (stage.width - stage.paddingLeft - stage.paddingRight - 2 * U.dp(8f)) / (Bridge.scale() * U.density()),
            460f,
        ).toInt()),
        "accent" to Prefs.accentColor(), "on_accent" to Prefs.onAccent, "colors" to Prefs.colorsJson(),
        "radius" to Prefs.radius, "squircle" to (Prefs.cornerShape == "squircle"),
    ).toString()

    /**
     * Shows a menu hanging from (x, y) in stage pixels: its right edge there
     * ([right]) or its left edge; [center] = a dialog in the middle of the screen.
     */
    fun show(
        key: String, items: List<Item>, x: Float, y: Float, right: Boolean = true, center: Boolean = false,
        reorder: ((Int, Int) -> Unit)? = null, middle: Boolean = false, widthPart: Float = 0f, pick: (Long?) -> Unit,
    ) {
        // Tapping the button of the menu that was just closed by that tap: stays closed.
        // (Not a popup opened by a choice in the one that just closed: "Update now" -> "Downloading...".)
        // (Never a dialog: a page's second alert() right after the first must still come, or
        // the page would wait for its answer forever.)
        if (key != "dialog" && !picking && !visible && key == hiddenKey && System.currentTimeMillis() - hiddenAt < 350) return
        // A dialog while another is open (two alerts, a permission question): it waits its turn.
        if (key == "dialog" && onPick != null && this.key == "dialog") {
            waiting.add { show(key, items, x, y, right, center, reorder, middle, widthPart, pick) }
            return
        }
        if (onPick != null) finish(null, notify = true)
        ensure()
        this.key = key
        ax = x
        ay = y
        this.right = right
        this.center = center
        this.middle = middle
        this.widthPart = widthPart
        onPick = pick
        onReorder = reorder
        MainActivity.act.hideKeyboard()
        val msg = showMsg(items)
        if (ready) Bridge.send(view, msg) else queued = msg
    }

    /** Replaces the items of the open menu (after a reorder). */
    fun refresh(items: List<Item>) {
        if (!::view.isInitialized) return
        Bridge.send(view, U.obj("type" to "items", "items" to JSONArray().apply { items.forEach { put(it.json()) } }).toString())
    }

    fun close() = finish(null)

    private fun finish(id: Long?, notify: Boolean = true) {
        if (visible) {
            hiddenKey = key
            hiddenAt = System.currentTimeMillis()
        }
        visible = false
        if (::view.isInitialized) {
            view.visibility = View.INVISIBLE
            scrim.visibility = View.GONE
            Bridge.send(view, "{\"type\":\"hide\"}")
        }
        val cb = onPick
        onPick = null
        onReorder = null
        if (notify && cb != null) {
            picking = true
            try { cb(id) } finally { picking = false }
        }
        // The next dialog that waited (unless the answer itself opened a popup).
        if (onPick == null && waiting.isNotEmpty()) waiting.removeAt(0).invoke()
    }

    /** Dialogs waiting for the open one to be answered. */
    private val waiting = mutableListOf<() -> Unit>()

    /** A choice's code is running: popups it opens are shown. */
    private var picking = false

    /** [sb]: the menu's scrollbar width, added when the menu is taller than the room and scrolls. */
    private fun place(wCss: Double, hCss: Double, sb: Double) {
        val f = Bridge.scale() * U.density()
        val m = U.dp(8f)
        val sw = stage.width - stage.paddingLeft - stage.paddingRight
        // Above the navigation bar and the keyboard (the stage itself goes behind them).
        val sh = stage.height - stage.paddingTop - stage.paddingBottom - MainActivity.act.bottomInset()
        // Rounded up: a pixel short would give the menu a scrollbar.
        val h = Math.ceil(hCss * f).toInt().coerceAtMost(sh - 2 * m)
        val scrolls = Math.ceil(hCss * f) > sh - 2 * m
        val w = Math.ceil((wCss + if (scrolls) sb else 0.0) * f).toInt().coerceAtMost(sw - 2 * m)
        var x: Float
        var y: Float
        if (center) {
            x = (sw - w) / 2f
            y = (sh - h) / 2f
        } else {
            x = if (middle) (sw - w) / 2f else if (right) ax - w else ax
            y = ay
            if (y + h > sh - m) y = (sh - m - h).toFloat()
        }
        x = x.coerceIn(m.toFloat(), (sw - m - w).toFloat().coerceAtLeast(m.toFloat()))
        y = y.coerceIn(m.toFloat(), (sh - m - h).toFloat().coerceAtLeast(m.toFloat()))
        val lp = view.layoutParams as FrameLayout.LayoutParams
        lp.width = w
        lp.height = h
        view.layoutParams = lp
        // (x, y) are inside the stage's padding (system bars), like the bar's coordinates.
        view.x = stage.paddingLeft + x
        view.y = stage.paddingTop + y
        // Cut to the menu's rounded box (the popup window shape on Windows).
        val r = ((if (Prefs.cornerShape == "squircle") Prefs.radius * 1.6 else Prefs.radius.toDouble()) + 3) * f
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, r.toFloat())
        }
        view.clipToOutline = true
        scrim.setBackgroundColor(if (center) Color.argb(90, 0, 0, 0) else Color.TRANSPARENT)
        scrim.visibility = View.VISIBLE
        scrim.bringToFront()
        view.bringToFront()
        view.visibility = View.VISIBLE
        visible = true
        Bridge.send(view, "{\"type\":\"focus\"}")
    }

    private fun onMessage(json: String) {
        val v = try { JSONObject(json) } catch (_: Exception) { return }
        when (v.optString("cmd")) {
            "ready" -> {
                ready = true
                queued?.let { Bridge.send(view, it) }
                queued = null
            }
            "size" -> if (onPick != null) place(v.optDouble("w"), v.optDouble("h"), v.optDouble("sb", 0.0))
            "pick" -> finish(v.optLong("id"))
            "close" -> finish(null)
            "reorder" -> onReorder?.invoke(v.optInt("from"), v.optInt("to"))
        }
    }

    // ---- dialogs ---------------------------------------------------------------------------

    /** A dialog: title, text and buttons (the first is the main one). [cb] gets the button's index, -1 = closed. */
    fun dialog(title: String, text: String, buttons: List<String>, center: Boolean = true, cb: (Int) -> Unit = {}) {
        val items = mutableListOf(Item.heading(title))
        if (text.isNotEmpty()) items.add(Item.text(text))
        buttons.forEachIndexed { i, b -> items.add(Item(i.toLong(), b).hot(i == 0)) }
        val st = stage
        show("dialog", items, st.width / 2f, st.height / 3f, center = center) { id -> cb(id?.toInt() ?: -1) }
    }

    fun message(title: String, text: String) = dialog(title, text, listOf("OK"))

    fun confirm(title: String, text: String, yes: String, cb: () -> Unit) {
        dialog(title, text, listOf(yes, "Cancel")) { if (it == 0) cb() }
    }

    private fun themedDialog(): AlertDialog.Builder = AlertDialog.Builder(
        MainActivity.act,
        if (Prefs.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert,
    )

    private fun field(hint: String, value: String = "", password: Boolean = false) = EditText(MainActivity.act).apply {
        setText(value)
        this.hint = hint
        isSingleLine = true
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        selectAll()
    }

    private fun box(vararg views: View) = LinearLayout(MainActivity.act).apply {
        orientation = LinearLayout.VERTICAL
        val p = U.dp(20f)
        setPadding(p, U.dp(8f), p, 0)
        views.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
    }

    /** Asks for a line of text (renaming, a page's prompt()). null = cancelled. */
    fun prompt(title: String, value: String, cb: (String?) -> Unit) {
        val f = field("", value)
        var done = false
        themedDialog().setTitle(I18n.t(title)).setView(box(f))
            .setPositiveButton("OK") { _, _ -> done = true; cb(f.text.toString()) }
            .setNegativeButton(I18n.t("Cancel")) { _, _ -> }
            .setOnDismissListener { if (!done) cb(null) }
            .show()
        f.requestFocus()
    }

    /** A site asks for a user name and password (HTTP sign-in). */
    fun login(host: String, cb: (String?, String?) -> Unit) {
        val u = field(I18n.t("User name"))
        val p = field(I18n.t("Password"), password = true)
        var done = false
        themedDialog().setTitle("Sign in to $host").setView(box(u, p))
            .setPositiveButton(I18n.t("Sign in")) { _, _ -> done = true; cb(u.text.toString(), p.text.toString()) }
            .setNegativeButton(I18n.t("Cancel")) { _, _ -> }
            .setOnDismissListener { if (!done) cb(null, null) }
            .show()
    }
}
