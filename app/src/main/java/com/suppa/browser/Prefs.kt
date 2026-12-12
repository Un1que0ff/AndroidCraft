package com.suppa.browser

import org.json.JSONObject
import java.io.File

/** settings.ini: the same file and keys as BrowserCraft for Windows (settings.rs). */
object Prefs {
    val SEARCH_ENGINES = listOf(
        "Google" to "https://www.google.com/search",
        "DuckDuckGo" to "https://duckduckgo.com/",
        "Bing" to "https://www.bing.com/search",
        "Brave Search" to "https://search.brave.com/search",
    )
    const val DEFAULT_HOME = "https://www.google.com/"
    val COLOR_NAMES = listOf("bg", "panel", "field", "btn", "btn-hover", "tab", "tab-fg", "fg", "muted", "border", "incognito")

    // (min, default, max). The phone rows are a bit taller than on a PC (fingers).
    val ROW_NAV = Triple(40, 52, 80)
    val ROW_SAVED = Triple(22, 34, 56)
    val RADIUS = Triple(0, 10, 20)
    val UI_SCALE = Triple(75, 100, 150)
    val TINT = Triple(0, 0, 60)

    var search = 0
    var adblock = true
    var discardMinutes = 30
    var restoreSession = true
    var dark = true
    var theme = "dark"
    var home = DEFAULT_HOME
    var accent = "cycle"
    var autoCookies = true
    var autoUpdate = true
    var savePasswords = true
    var autofill = true
    var autofillSave = true
    var showSaved = false
    var dlButton = true
    var askDefault = true
    var rowNav = ROW_NAV.second
    var rowSaved = ROW_SAVED.second
    var radius = RADIUS.second
    var uiScale = UI_SCALE.second
    var onAccent = "auto"
    /** Address bar at the "top" or the "bottom" of the screen. */
    var navPos = "top"
    var savedPos = "top"
    var tint = "#ff0000"
    var tintAmount = 0
    var tabCorners = "auto"
    var cornerShape = "round"
    var iconPack = "line"
    var rowOrder = mutableListOf("tabs", "nav", "saved")
    val colorsDark = mutableListOf<Pair<String, String>>()
    val colorsLight = mutableListOf<Pair<String, String>>()
    val allow = mutableListOf<String>()
    var textZoom = 100

    // Phone extras (Settings -> Browsing).
    var hideBar = true
    var searchSuggest = true
    var pullRefresh = true
    var swipeTabs = true
    var darkPages = false
    /** Dark websites in pure black (OLED): scripts/black.js. */
    var blackPages = false

    /** Dark websites in black (your switch; choosing the OLED theme turns it on, you can turn it off). */
    fun blackPagesOn() = blackPages
    var forceZoom = false
    var cleanLinks = true
    var httpsFirst = true
    /** Settings -> Privacy -> Filter lists: the ids of the lists turned on (AdBlock.CATALOGUE). */
    val adLists = linkedSetOf<String>()
    var ytSkip = true
    var ytShorts = false
    var spotifyAds = true
    /** Google: plain web results ("Web only", udm=14), switched by the button on Google's result pages. */
    var webOnly = false
    /** Old Flash content (.swf) plays with Ruffle. */
    var flash = true
    /** Interface language: "auto" (the phone's), "en", "ru", "de", "es" or "zh". */
    var language = "auto"
    /** "Buy me a coffee" at the end of the ≡ menu. */
    var showDonate = true
    /** Cookie popups: "necessary" (Reject all / only necessary) or "all" (Accept all). */
    var cookieMode = "necessary"
    var readerFont = "serif"
    var readerSize = 20
    /** Sites allowed to open pop-ups by themselves. */
    val popupAllow = mutableListOf<String>()
    /** Sites whose http:// address opens without the "Not secure" question. */
    val httpAllow = mutableListOf<String>()
    /** Site permissions you answered: "origin|what" -> true (Allow) / false (Block). */
    val sitePerms = linkedMapOf<String, Boolean>()

    private fun file() = File(U.dataDir(), "settings.ini")

    fun clamp(v: Int, r: Triple<Int, Int, Int>) = v.coerceIn(r.first, r.third)
    private fun validHex(v: String) = v.length == 7 && v.startsWith("#") && v.drop(1).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
    fun validPos(v: String) = if (v.trim() == "bottom") "bottom" else "top"
    fun validAccent(v: String): String {
        val t = v.trim()
        if (t == "windows") return t
        return if (validHex(t)) t.lowercase() else "cycle"
    }

    fun themeName(): String = when {
        dark && (theme == "darker" || theme == "oled") -> theme
        !dark && (theme == "light" || theme == "lighter") -> theme
        dark -> "dark"
        else -> "light"
    }

    /** Light or dark (the ≡ menu's switch): the darker / lighter variant stays as strong. */
    fun useDark(d: Boolean) {
        val cur = themeName()
        theme = when {
            d && cur == "lighter" -> "darker"
            d && cur == "light" -> "dark"
            d -> cur
            cur == "darker" || cur == "oled" -> "lighter"
            cur == "dark" -> "light"
            else -> cur
        }
        dark = d
    }

    fun useTheme(t: String) {
        theme = when (t.trim()) { "darker", "light", "lighter", "oled" -> t.trim(); else -> "dark" }
        dark = theme == "dark" || theme == "darker" || theme == "oled"
    }

    fun colors() = if (dark) colorsDark else colorsLight

    fun setColor(name: String, hex: String?) {
        if (name !in COLOR_NAMES) return
        val list = colors()
        list.removeAll { it.first == name }
        if (hex != null && validHex(hex)) list.add(name to hex.lowercase())
    }

    fun searchBase() = SEARCH_ENGINES[search.coerceIn(0, SEARCH_ENGINES.size - 1)].second

    fun isAllowed(host: String): Boolean {
        val h = host.removePrefix("www.")
        return h.isNotEmpty() && allow.any { h == it || h.endsWith(".$it") }
    }

    fun toggleAllow(host: String) {
        val h = host.removePrefix("www.")
        if (h.isEmpty()) return
        if (!allow.remove(h)) allow.add(h)
    }

    /** [host] or a site it belongs to is in [list] ("example.com" covers "www.example.com"). */
    fun hostIn(list: List<String>, host: String): Boolean {
        val h = host.removePrefix("www.")
        return h.isNotEmpty() && list.any { h == it || h.endsWith(".$it") }
    }

    /** The phone's own accent colour (Material You), for the "system accent" swatch. */
    fun systemAccent(): String = try {
        val c = U.ctx.resources.getColor(android.R.color.system_accent1_500, null)
        String.format("#%06x", c and 0xffffff)
    } catch (_: Exception) {
        "#3584e4"
    }

    fun accentForBar() = if (accent == "windows") systemAccent() else accent

    /** The accent colour itself (the first rainbow colour for "cycle"). */
    fun accentColor(): String = when (accent) {
        "cycle" -> if (dark) "#b07cff" else "#7048e8"
        "windows" -> systemAccent()
        else -> accent
    }

    fun onAccentColor(bg: String = accentColor()): String = when (onAccent) {
        "black" -> "#1c1c1c"
        "white" -> "#ffffff"
        else -> {
            val n = bg.drop(1).toLongOrNull(16) ?: 0xb07cff
            val l = 0.299 * (n shr 16 and 255) + 0.587 * (n shr 8 and 255) + 0.114 * (n and 255)
            if (l > 160) "#1c1c1c" else "#ffffff"
        }
    }

    private val PALETTES = mapOf(
        //          bg        panel     field     btn       btn-hover tab       tab-fg    fg        muted     border    incognito
        "dark" to longArrayOf(0x161616, 0x1f1f1f, 0x272727, 0x2e2e2e, 0x3b3b3b, 0x2e2e2e, 0x8e8e8e, 0xececec, 0x8e8e8e, 0x383838, 0x5b4a86),
        // OLED: pure black everywhere (black pixels are off on OLED screens), thin borders.
        "oled" to longArrayOf(0x000000, 0x000000, 0x0e0e0e, 0x151515, 0x242424, 0x151515, 0x8a8a8a, 0xf2f2f2, 0x8a8a8a, 0x242424, 0x3a2f5a),
        "darker" to longArrayOf(0x000000, 0x0c0c0c, 0x161616, 0x1c1c1c, 0x2a2a2a, 0x1c1c1c, 0x8a8a8a, 0xf2f2f2, 0x8a8a8a, 0x262626, 0x463a6e),
        "light" to longArrayOf(0xf2f2f2, 0xffffff, 0xffffff, 0xe5e5e5, 0xd8d8d8, 0xe5e5e5, 0x6b6b6b, 0x1c1c1c, 0x6b6b6b, 0xd0d0d0, 0x6f5aa8),
        "lighter" to longArrayOf(0xf8f8f8, 0xffffff, 0xf6f6f6, 0xf0f0f0, 0xe6e6e6, 0xececec, 0x707070, 0x111111, 0x707070, 0xe2e2e2, 0x7c66c2),
    )

    /** Every interface colour: the theme, mixed with the tint, custom colours on top (ui.rs palette). */
    fun palette(): List<Pair<String, String>> {
        val base = PALETTES[themeName()] ?: PALETTES["dark"]!!
        val t = tint.drop(1).toLongOrNull(16) ?: 0xff0000
        val amount = tintAmount.coerceIn(0, 100) / 100.0
        fun mix(c: Long, a: Double): String {
            fun ch(shift: Int): Long {
                val x = (c shr shift and 255).toDouble()
                val y = (t shr shift and 255).toDouble()
                return Math.round(x + (y - x) * a)
            }
            return String.format("#%02x%02x%02x", ch(16), ch(8), ch(0))
        }
        val custom = colors()
        fun get(n: String) = custom.firstOrNull { it.first == n }?.second
        return COLOR_NAMES.mapIndexed { i, name ->
            val a = if (name == "fg" || name == "muted" || name == "tab-fg") 0.0 else amount
            val own = get(name) ?: when (name) { "tab" -> get("btn"); "tab-fg" -> get("muted"); else -> null }
            name to (own ?: mix(base[i], a))
        }
    }

    fun color(name: String) = palette().first { it.first == name }.second

    fun colorsJson() = JSONObject().apply { palette().forEach { put(it.first, it.second) } }
    fun customColorsJson() = JSONObject().apply { colors().forEach { put(it.first, it.second) } }

    fun load() {
        adLists.clear()
        adLists.addAll(AdBlock.DEFAULT_LISTS)
        val text = U.readText(file()) ?: return
        for (line in text.lines()) {
            val i = line.indexOf('=')
            if (i < 0) continue
            val k = line.substring(0, i).trim()
            val v = line.substring(i + 1).trim()
            val n = v.toIntOrNull()
            when (k) {
                "search" -> search = (n ?: 0).coerceIn(0, SEARCH_ENGINES.size - 1)
                "adblock" -> adblock = v != "0"
                "discard_minutes" -> discardMinutes = n ?: 30
                "restore_session" -> restoreSession = v != "0"
                "theme" -> useTheme(v)
                "tint" -> tint = if (validHex(v)) v.lowercase() else "#ff0000"
                "tint_amount" -> tintAmount = clamp(n ?: 0, TINT)
                "tab_corners" -> tabCorners = if (v.length == 4 && v.all { it == '0' || it == '1' }) v else "auto"
                "corner_shape" -> cornerShape = if (v == "squircle") v else "round"
                "icon_pack" -> iconPack = if (v in listOf("bold", "sharp", "filled", "duotone")) v else "line"
                "home" -> home = v.ifEmpty { DEFAULT_HOME }
                "accent" -> accent = validAccent(v)
                "cookies" -> autoCookies = v != "0"
                "auto_update" -> autoUpdate = v != "0"
                "passwords" -> savePasswords = v != "0"
                "autofill" -> autofill = v != "0"
                "autofill_save" -> autofillSave = v != "0"
                "saved_bar" -> showSaved = v != "0"
                "dl_button" -> dlButton = v != "0"
                "ask_default" -> askDefault = v != "0"
                "row_nav" -> rowNav = clamp(n ?: ROW_NAV.second, ROW_NAV)
                "row_saved" -> rowSaved = clamp(n ?: ROW_SAVED.second, ROW_SAVED)
                "radius" -> radius = clamp(n ?: RADIUS.second, RADIUS)
                "ui_scale" -> uiScale = clamp(n ?: 100, UI_SCALE)
                "on_accent" -> onAccent = if (v == "black" || v == "white") v else "auto"
                "nav_pos" -> navPos = validPos(v)
                "saved_pos" -> savedPos = validPos(v)
                "row_order" -> {
                    val l = v.split(',').map { it.trim() }
                    if (l.size == 3 && listOf("tabs", "nav", "saved").all { r -> l.count { it == r } == 1 }) rowOrder = l.toMutableList()
                }
                "color_dark", "color_light" -> {
                    val j = v.indexOf(':')
                    if (j > 0) {
                        val name = v.substring(0, j)
                        val hex = v.substring(j + 1)
                        if (name in COLOR_NAMES && validHex(hex)) {
                            val list = if (k == "color_dark") colorsDark else colorsLight
                            list.removeAll { it.first == name }
                            list.add(name to hex.lowercase())
                        }
                    }
                }
                "allow" -> {
                    allow.clear()
                    allow.addAll(v.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                }
                "text_zoom" -> textZoom = (n ?: 100).coerceIn(50, 300)
                "hide_bar" -> hideBar = v != "0"
                "search_suggest" -> searchSuggest = v != "0"
                "pull_refresh" -> pullRefresh = v != "0"
                "swipe_tabs" -> swipeTabs = v != "0"
                "dark_pages" -> darkPages = v != "0"
                "black_pages" -> blackPages = v != "0"
                "force_zoom" -> forceZoom = v != "0"
                "clean_links" -> cleanLinks = v != "0"
                "ad_lists" -> { adLists.clear(); adLists.addAll(v.split(',').map { it.trim() }.filter { id -> AdBlock.CATALOGUE.any { it.id == id } }) }
                "yt_skip" -> ytSkip = v != "0"
                "yt_shorts" -> ytShorts = v != "0"
                "spotify_ads" -> spotifyAds = v != "0"
                "web_only" -> webOnly = v != "0"
                "flash" -> flash = v != "0"
                "language" -> language = v.ifEmpty { "auto" }
                "show_donate" -> showDonate = v != "0"
                "https_first" -> httpsFirst = v != "0"
                "reader_font" -> readerFont = if (v == "sans") "sans" else "serif"
                "reader_size" -> readerSize = (n ?: 20).coerceIn(14, 32)
                "cookie_mode" -> cookieMode = if (v == "all") "all" else "necessary"
                "popup_allow" -> { popupAllow.clear(); popupAllow.addAll(v.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }
                "http_allow" -> { httpAllow.clear(); httpAllow.addAll(v.split(',').map { it.trim() }.filter { it.isNotEmpty() }) }
                "site_perm" -> {
                    val j = v.lastIndexOf('=')
                    if (j > 0) sitePerms[v.substring(0, j)] = v.substring(j + 1) == "1"
                }
            }
        }
    }

    fun save() {
        val sb = StringBuilder("# AndroidCraft settings (Android)\n")
        fun kv(k: String, v: Any) = sb.append(k).append('=').append(v).append('\n')
        fun b(x: Boolean) = if (x) 1 else 0
        kv("search", search)
        kv("adblock", b(adblock))
        kv("discard_minutes", discardMinutes)
        kv("restore_session", b(restoreSession))
        kv("theme", themeName())
        kv("tint", tint)
        kv("tint_amount", tintAmount)
        kv("tab_corners", tabCorners)
        kv("corner_shape", cornerShape)
        kv("icon_pack", iconPack)
        kv("home", home)
        kv("accent", accent)
        kv("cookies", b(autoCookies))
        kv("auto_update", b(autoUpdate))
        kv("passwords", b(savePasswords))
        kv("autofill", b(autofill))
        kv("autofill_save", b(autofillSave))
        kv("saved_bar", b(showSaved))
        kv("dl_button", b(dlButton))
        kv("ask_default", b(askDefault))
        kv("row_nav", rowNav)
        kv("row_saved", rowSaved)
        kv("radius", radius)
        kv("ui_scale", uiScale)
        kv("on_accent", onAccent)
        kv("nav_pos", navPos)
        kv("saved_pos", savedPos)
        kv("row_order", rowOrder.joinToString(","))
        colorsDark.forEach { kv("color_dark", "${it.first}:${it.second}") }
        colorsLight.forEach { kv("color_light", "${it.first}:${it.second}") }
        kv("allow", allow.joinToString(","))
        kv("text_zoom", textZoom)
        kv("hide_bar", b(hideBar))
        kv("search_suggest", b(searchSuggest))
        kv("pull_refresh", b(pullRefresh))
        kv("swipe_tabs", b(swipeTabs))
        kv("dark_pages", b(darkPages))
        kv("black_pages", b(blackPages))
        kv("force_zoom", b(forceZoom))
        kv("clean_links", b(cleanLinks))
        kv("ad_lists", adLists.joinToString(","))
        kv("yt_skip", b(ytSkip))
        kv("yt_shorts", b(ytShorts))
        kv("spotify_ads", b(spotifyAds))
        kv("web_only", b(webOnly))
        kv("flash", b(flash))
        kv("language", language)
        kv("show_donate", b(showDonate))
        kv("https_first", b(httpsFirst))
        kv("cookie_mode", cookieMode)
        kv("reader_font", readerFont)
        kv("reader_size", readerSize)
        kv("popup_allow", popupAllow.joinToString(","))
        kv("http_allow", httpAllow.joinToString(","))
        sitePerms.forEach { (k, v) -> kv("site_perm", "$k=${b(v)}") }
        U.writeAtomic(file(), sb.toString())
    }
}
