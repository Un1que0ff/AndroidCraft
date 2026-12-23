package com.suppa.browser

import android.app.role.RoleManager
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import org.json.JSONObject

/** Messages from AndroidCraft's own pages: Settings, History, Downloads, start page (settings_page.rs + pages.rs). */
object PagesHost {
    fun engineVersion(): String = try {
        WebViewCompat.getCurrentWebViewPackage(U.ctx)?.versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    fun isDefault(): Boolean = try {
        val rm = U.ctx.getSystemService(Context.ROLE_SERVICE) as RoleManager
        rm.isRoleHeld(RoleManager.ROLE_BROWSER)
    } catch (_: Exception) {
        false
    }

    fun state(): String = U.obj(
        "type" to "settings",
        "home" to Prefs.home, "search" to Prefs.search, "engines" to U.jarr(Prefs.SEARCH_ENGINES.map { it.first }),
        "dark" to Prefs.dark, "accent" to Prefs.accent, "radius" to Prefs.radius, "ui_scale" to Prefs.uiScale,
        "on_accent" to Prefs.onAccent, "nav_pos" to Prefs.navPos,
        "saved_pos" to Prefs.savedPos, "row_order" to U.jarr(Prefs.rowOrder), "theme" to Prefs.themeName(),
        "tint" to Prefs.tint, "tint_amount" to Prefs.tintAmount,
        "corner_shape" to Prefs.cornerShape, "icon_pack" to Prefs.iconPack, "colors" to Prefs.customColorsJson(),
        "palette" to Prefs.colorsJson(), "windows_accent" to Prefs.systemAccent(), "adblock" to Prefs.adblock,
        "cookies" to Prefs.autoCookies, "auto_update" to Prefs.autoUpdate, "passwords" to Prefs.savePasswords,
        "saved_bar" to Prefs.showSaved, "is_default" to isDefault(),
        "restore" to Prefs.restoreSession, "discard" to Prefs.discardMinutes, "allow" to U.jarr(Prefs.allow),
        "version" to U.version(), "engine" to engineVersion(),
        "scripts" to U.scriptsDir().path, "data" to U.dataDir().path,
        "hide_bar" to Prefs.hideBar, "search_suggest" to Prefs.searchSuggest, "pull_refresh" to Prefs.pullRefresh, "swipe_tabs" to Prefs.swipeTabs,
        "dark_pages" to Prefs.darkPages, "black_pages" to Prefs.blackPagesOn(), "force_zoom" to Prefs.forceZoom, "clean_links" to Prefs.cleanLinks,
        "https_first" to Prefs.httpsFirst, "cookie_mode" to Prefs.cookieMode, "flash" to Prefs.flash, "web_only" to Prefs.webOnly,
        "language" to Prefs.language, "lang" to I18n.lang(), "phone_lang" to I18n.phoneLang(), "show_donate" to Prefs.showDonate,
        "languages" to U.jarr(I18n.languages().map { U.jarr(listOf(it.first, it.second)) }),
        "adblock_options" to U.obj(
            "yt_skip" to Prefs.ytSkip, "yt_shorts" to Prefs.ytShorts, "spotify_ads" to Prefs.spotifyAds,
            "lists" to U.jarr(AdBlock.CATALOGUE.map { l ->
                U.obj("id" to l.id, "name" to l.name, "about" to l.about, "group" to l.group, "on" to (l.id in Prefs.adLists))
            }),
        ),
        "popup_allow" to U.jarr(Prefs.popupAllow), "http_allow" to U.jarr(Prefs.httpAllow),
        "site_perms" to U.jarr(Prefs.sitePerms.map { (k, v) ->
            val i = k.lastIndexOf('|')
            U.obj("key" to k, "site" to U.siteOf(k.substring(0, maxOf(i, 0))).ifEmpty { k }, "what" to k.substring(i + 1), "allow" to v)
        }),
    ).toString()

    /** Every open Settings / History / Downloads page gets the new values (theme from the menu...). */
    fun broadcast() {
        // (Made once: asking Android whether AndroidCraft is the default browser, and the engine's
        // version, takes a moment each time.)
        var s: String? = null
        for (t in Tabs.tabs) {
            val v = t.view ?: continue
            if (Bridge.isSuppa(t.url) && !NewTab.isNewTab(t.url)) Bridge.send(v, s ?: state().also { s = it })
        }
    }

    @Volatile private var histAsked = 0

    fun onMessage(t: Tab, view: WebView, host: String, json: String) {
        val v = try { JSONObject(json) } catch (_: Exception) { return }
        val cmd = v.optString("cmd")
        val reply = { o: Any -> Bridge.send(view, o.toString()) }
        when {
            cmd == "get" -> reply(state())
            // (A change is sent to every open Settings page, this one too.)
            host == "suppa.settings" && cmd == "set" -> if (!set(v.optString("key"), v.opt("value"))) reply(state())
            host == "suppa.settings" && cmd == "action" -> U.later(10) { Commands.run(v.optString("name")) }
            host == "suppa.settings" && cmd == "pw" -> Passwords.onPage(view, v)
            host == "suppa.settings" && cmd == "af" -> Autofill.onPage(view, v)
            host == "suppa.settings" && cmd == "sync" -> Sync.onPage(view, v)
            host == "suppa.history" && cmd == "list" -> {
                // (A search through all the history: not on the main thread. An answer that a newer
                // search, typed meanwhile, replaces is dropped.)
                val n = ++histAsked
                U.bg { History.listJson(v.optString("q"), v.optInt("offset"), 200).let { if (n == histAsked) reply(it) } }
            }
            host == "suppa.history" && cmd == "delete" -> {
                History.delete(v.optJSONArray("items"))
                reply("{\"type\":\"hist_changed\"}")
            }
            host == "suppa.history" && cmd == "clear" -> {
                val since = v.optLong("since")
                Popup.confirm(
                    if (since == 0L) "Delete all history?" else "Delete the last hour of history?", "This cannot be undone.", "Delete",
                ) {
                    History.clear(since)
                    if (since == 0L) Tabs.forgetClosed()
                    reply("{\"type\":\"hist_changed\"}")
                }
            }
            host == "suppa.downloads" && cmd == "list" -> reply(Downloads.listJson())
            host == "suppa.downloads" && cmd == "dl" -> Downloads.op(v.optString("op"), v.optLong("id"))
            host == Pdf.HOST && cmd == "pdf_save" -> Pdf.save(t, v.optString("src"), v.optString("name"))
            host == "suppa.newtab" && cmd == "hide_site" -> History.hideSite(v.optString("host"))
        }
    }

    /** One setting changed (Settings page or a menu). Returns true if the open Settings pages were sent the new values. */
    fun set(key: String, value: Any?): Boolean {
        val b = value == true
        val n = when (value) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: 0
            else -> 0
        }
        val text = (value as? String)?.trim() ?: ""
        var theme = false
        val blackBefore = Prefs.blackPagesOn()
        var content = false
        var lists = false
        when (key) {
            "home" -> Prefs.home = if (text.isEmpty()) Prefs.DEFAULT_HOME else U.normalizeInput(text, Prefs.searchBase()).ifEmpty { Prefs.DEFAULT_HOME }
            "search" -> Prefs.search = n.coerceIn(0, Prefs.SEARCH_ENGINES.size - 1)
            "dark" -> { Prefs.useDark(b); theme = true }
            "theme" -> {
                // Choosing OLED turns Black (OLED) websites on too (it can be turned off again).
                if (text.trim() == "oled" && Prefs.themeName() != "oled") Prefs.blackPages = true
                Prefs.useTheme(text)
                theme = true
            }
            "tint" -> { Prefs.tint = if (Regex("#[0-9a-fA-F]{6}").matches(text)) text.lowercase() else "#ff0000"; theme = true }
            "tint_amount" -> { Prefs.tintAmount = Prefs.clamp(n, Prefs.TINT); theme = true }
            "corner_shape" -> { Prefs.cornerShape = if (text == "squircle") text else "round"; theme = true }
            "icon_pack" -> { Prefs.iconPack = if (text in listOf("bold", "sharp", "filled", "duotone")) text else "line"; theme = true }
            "row_pos" -> {
                val o = value as? JSONObject
                val pos = Prefs.validPos(o?.optString("pos") ?: "")
                when (o?.optString("row")) {
                    "nav" -> Prefs.navPos = pos
                    "saved" -> Prefs.savedPos = pos
                }
                theme = true
            }
            "bar_pos" -> { Prefs.navPos = Prefs.validPos(text); Prefs.savedPos = Prefs.navPos; theme = true }
            "accent" -> { Prefs.accent = Prefs.validAccent(text); theme = true }
            "radius" -> { Prefs.radius = Prefs.clamp(n, Prefs.RADIUS); theme = true }
            "row_order" -> {
                val l = text.split(',').map { it.trim() }
                Prefs.rowOrder = if (l.size == 3 && listOf("tabs", "nav", "saved").all { r -> l.count { it == r } == 1 }) l.toMutableList() else mutableListOf("tabs", "nav", "saved")
                theme = true
            }
            "on_accent" -> { Prefs.onAccent = if (text == "black" || text == "white") text else "auto"; theme = true }
            "ui_scale" -> { Prefs.uiScale = Prefs.clamp(n, Prefs.UI_SCALE); theme = true }
            "color" -> {
                val o = value as? JSONObject
                Prefs.setColor(o?.optString("name") ?: "", o?.optString("hex")?.takeIf { it.startsWith("#") })
                theme = true
            }
            "colors_reset" -> { Prefs.colors().clear(); theme = true }
            "adblock" -> { Prefs.adblock = b; content = true }
            "cookies" -> { Prefs.autoCookies = b; content = true }
            "passwords" -> Prefs.savePasswords = b
            "autofill" -> { Prefs.autofill = b; content = true }
            "autofill_save" -> Prefs.autofillSave = b
            "restore" -> Prefs.restoreSession = b
            "auto_update" -> Prefs.autoUpdate = b
            "saved_bar" -> { Prefs.showSaved = b; theme = true }
            "discard" -> Prefs.discardMinutes = n.coerceIn(0, 1440)
            "allow_remove" -> { Prefs.allow.remove(text); content = true }
            "hide_bar" -> { Prefs.hideBar = b; MainActivity.act.barSettingChanged() }
            "pull_refresh" -> Prefs.pullRefresh = b
            "search_suggest" -> Prefs.searchSuggest = b
            "swipe_tabs" -> { Prefs.swipeTabs = b; theme = true }
            "dark_pages" -> { Prefs.darkPages = b; Tabs.applySettings() }
            "black_pages" -> { Prefs.blackPages = b; content = true }
            "force_zoom" -> { Prefs.forceZoom = b; content = true }
            "clean_links" -> Prefs.cleanLinks = b
            "flash" -> { Prefs.flash = b; content = true }
            "show_donate" -> Prefs.showDonate = b
            "language" -> {
                val l = if (text == "auto" || I18n.languages().any { it.first == text }) text else "auto"
                if (l == Prefs.language) return false
                Prefs.language = l
                Prefs.save()
                // Every page and menu in the new language: AndroidCraft starts again with the same tabs.
                U.later(300) { MainActivity.act.restart() }
                return false
            }
            "web_only" -> { Prefs.webOnly = b; content = true }
            "yt_skip" -> { Prefs.ytSkip = b; content = true }
            "yt_shorts" -> { Prefs.ytShorts = b; content = true }
            "spotify_ads" -> { Prefs.spotifyAds = b; content = true; lists = true }
            "adblock_list" -> {
                val o = value as? JSONObject
                val id = o?.optString("id") ?: ""
                if (AdBlock.CATALOGUE.none { it.id == id }) return false
                if (o?.optBoolean("on") == true) Prefs.adLists.add(id) else Prefs.adLists.remove(id)
                lists = true
            }
            "https_first" -> Prefs.httpsFirst = b
            "cookie_mode" -> { Prefs.cookieMode = if (text == "all") "all" else "necessary"; content = true }
            "popup_allow_remove" -> Prefs.popupAllow.remove(text)
            "http_allow_remove" -> Prefs.httpAllow.remove(text)
            "site_perm_remove" -> Prefs.sitePerms.remove(text)
            else -> return false
        }
        Prefs.save()
        var reload = false
        if (theme) {
            Bar.pushTheme()
            Saved.sync()
            MainActivity.act.applyPageBackground()
            // OLED theme on or off: dark websites go black with it (this page loads again, once
            // its scripts are the new ones).
            if (Prefs.blackPagesOn() != blackBefore) {
                content = true
                reload = Prefs.darkPages && Prefs.dark
            }
            // Light / dark theme: Dark websites follows it. (With new page scripts, that is done
            // below: once is enough.)
            if (!content) Tabs.applySettings()
        }
        if (content) Content.invalidate()
        if (reload) Tabs.activeView()?.reload()
        if (lists) AdBlock.listsChanged()
        Bar.sync()
        broadcast()
        return true
    }

    fun clearData() {
        Popup.confirm(
            "Clear browsing data?",
            "History, cookies, cache, site data and saved passwords are deleted. Open tabs and saved tabs stay.",
            "Clear all",
        ) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            Tabs.tabs.firstNotNullOfOrNull { it.view }?.clearCache(true)
            History.clear(0)
            Tabs.forgetClosed()
            Passwords.deleteAll()
            Popup.message("Browsing data cleared", "")
        }
    }
}
