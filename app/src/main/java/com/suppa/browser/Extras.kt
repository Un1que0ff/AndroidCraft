package com.suppa.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import org.json.JSONArray
import java.io.File

/** Reader mode (BrowserCraft's reader.js with Mozilla's Readability). */
object Reader {
    fun toggle(t: Tab?) {
        val v = t?.view ?: return
        if (!t.url.startsWith("http")) {
            Popup.message("Reader mode", "Reader mode works on articles of websites.")
            return
        }
        val readability = U.script("readability/Readability.js") ?: return
        val reader = U.script("reader.js") ?: return
        val opts = U.obj(
            "font" to Prefs.readerFont, "size" to Prefs.readerSize,
            "bg" to Prefs.color("bg"), "fg" to Prefs.color("fg"), "muted" to Prefs.color("muted"),
            "border" to Prefs.color("border"), "field" to Prefs.color("field"), "accent" to Prefs.accentColor(),
        )
        v.evaluateJavascript(
            "(function(){\nif (document.getElementById('bc-reader')) { if (window.__bcReaderClose) window.__bcReaderClose(); return; }\n" +
                "window.__bcReaderOpts = $opts;\nvar module;\n$readability\n$reader\n})();",
            null,
        )
    }

    fun close(t: Tab) {
        t.reader = false
        t.view?.evaluateJavascript("window.__bcReaderClose && window.__bcReaderClose()", null)
    }

    /** reader.js: opened / closed, or a new font or text size. */
    fun onMessage(t: Tab, m: org.json.JSONObject) {
        if (m.optBoolean("opened")) t.reader = true
        if (m.optBoolean("closed")) t.reader = false
        if (m.has("size")) {
            Prefs.readerFont = if (m.optString("font") == "sans") "sans" else "serif"
            Prefs.readerSize = m.optInt("size", 20).coerceIn(14, 32)
            Prefs.save()
        }
    }
}

/** ≡ -> This page: Add to home screen, Save page for offline, Open in app, Copy link, Site info. */
object PageTools {
    private fun ok(t: Tab?) = t != null && t.url.startsWith("http")

    fun copyLink(t: Tab?) {
        if (!ok(t)) return
        val cm = U.ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Link", Links.clean(t!!.url)))
    }

    /** A shortcut on the home screen that opens the page here (like Chrome's Add to Home screen). */
    fun addToHome(t: Tab?) {
        if (!ok(t)) return
        val tab = t!!
        val sm = MainActivity.act.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) {
            Popup.message("Add to home screen", "Your home screen app does not let other apps add shortcuts.")
            return
        }
        val name = Bar.tabTitle(tab).take(40)
        Popup.prompt("Name on the home screen", name) { label ->
            if (label.isNullOrBlank()) return@prompt
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(tab.url))
                .setClassName(U.ctx.packageName, "com.suppa.browser.MainActivity")
                .putExtra("com.android.browser.application_id", U.ctx.packageName)
            val info = ShortcutInfo.Builder(U.ctx, "page-" + tab.url.hashCode())
                .setShortLabel(label.trim().take(24))
                .setLongLabel(label.trim())
                .setIcon(Icon.createWithAdaptiveBitmap(iconFor(tab, label.trim())))
                .setIntent(intent)
                .build()
            try {
                sm.requestPinShortcut(info, null)
            } catch (e: Exception) {
                Popup.message("Add to home screen", I18n.f("Could not add it: {}", e.message))
            }
        }
    }

    /** The site's icon on the accent colour, or its first letter (an adaptive icon, 108dp). */
    private fun iconFor(t: Tab, label: String): Bitmap {
        val size = 432
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val accent = try { Color.parseColor(Prefs.accentColor()) } catch (_: Exception) { Color.DKGRAY }
        c.drawColor(Color.parseColor("#1f1f1f"))
        val fav = t.view?.favicon
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // The safe zone of an adaptive icon is the middle 66 of 108.
        if (fav != null && fav.width >= 32) {
            val s = size * 0.42f
            val o = (size - s) / 2
            c.drawBitmap(fav, null, RectF(o, o, o + s, o + s), p)
        } else {
            p.color = accent
            c.drawCircle(size / 2f, size / 2f, size * 0.28f, p)
            p.color = Prefs.onAccentColor().let { Color.parseColor(it) }
            p.textSize = size * 0.28f
            p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = true
            val letter = (U.siteOf(t.url).firstOrNull() ?: label.firstOrNull() ?: '?').uppercaseChar().toString()
            c.drawText(letter, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
        }
        return bmp
    }

    /** The whole page in one .mhtml file in Downloads (opens without internet later). */
    fun savePage(t: Tab?) {
        if (!ok(t)) return
        val v = t!!.view ?: return
        val name = Bar.tabTitle(t).replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().take(80).ifEmpty { "page" } + ".mhtml"
        val tmp = File(U.ctx.cacheDir, "save-page.mhtml")
        v.saveWebArchive(tmp.path, false) { path ->
            if (path == null || !tmp.isFile) {
                Popup.message("Save page", "This page could not be saved.")
                return@saveWebArchive
            }
            val bytes = tmp.readBytes()
            tmp.delete()
            Downloads.saveFile(name, "multipart/related", bytes, t.url)
        }
    }

    /** The page in the app made for the site (YouTube, maps, shops...), when one is installed. */
    fun openInApp(t: Tab?) {
        if (!ok(t)) return
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(t!!.url)).addCategory(Intent.CATEGORY_BROWSABLE)
        // Apps that handle this site's links, not browsers (Android 11+).
        i.addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            MainActivity.act.startActivity(i)
        } catch (_: Exception) {
            Popup.message("Open in app", I18n.f("No app on this phone opens {} links.", U.siteOf(t.url)))
        }
    }

    /** Site info: secure or not, and what the site may do (Chrome's lock icon). */
    fun siteInfo(t: Tab?) {
        if (t == null || !t.url.startsWith("http")) return
        val host = U.hostOf(t.url)
        val site = U.siteOf(t.url)
        val secure = t.url.startsWith("https:")
        val origin = Uri.parse(t.url).let { "${it.scheme}://${it.host}" + (if (it.port > 0) ":${it.port}" else "") }
        val perms = Prefs.sitePerms.filterKeys { it.startsWith("$origin|") }
        val items = mutableListOf(
            Item.heading(site),
            Item.text(if (secure) "🔒 Connection is secure (https)" else "⚠ Not secure: this page has no https. Do not type passwords or card numbers here."),
            Item.sep(),
            Item(1, "Ads and trackers blocked here").checked(Prefs.adblock && !Prefs.isAllowed(host)).enabled(Prefs.adblock),
            Item(2, "Pop-ups allowed").checked(Prefs.hostIn(Prefs.popupAllow, host)),
            Item(3, "Desktop site").checked(t.desktop),
            Item(4, "Keep this tab awake").checked(t.keepAwake),
        )
        perms.forEach { (k, v) -> items.add(Item(0, I18n.f(if (v) "{}: allowed" else "{}: blocked", I18n.t(k.substringAfterLast('|').replaceFirstChar { it.uppercase() }))).enabled(false)) }
        if (perms.isNotEmpty()) items.add(Item(5, "Reset permissions (ask again)"))
        items.add(Item(6, "Delete this site's data (storage, cookies)"))
        Popup.show("siteinfo", items, MainActivity.act.stage.width / 2f, 0f, center = true) { id ->
            when (id?.toInt()) {
                1 -> Commands.run("adblock_site")
                2 -> {
                    if (!Prefs.popupAllow.remove(site)) Prefs.popupAllow.add(site)
                    Prefs.save()
                }
                3 -> Commands.run("desktop")
                4 -> Commands.run("keep_awake")
                5 -> {
                    perms.keys.forEach { Prefs.sitePerms.remove(it) }
                    Prefs.save()
                }
                6 -> Popup.confirm(I18n.f("Delete data of {}?", site), I18n.f("You will be signed out of {}. Other sites keep their data.", site), "Delete") {
                    android.webkit.WebStorage.getInstance().deleteOrigin(origin)
                    clearCookies(t.url)
                    t.view?.reload()
                }
            }
        }
    }

    /** Every cookie of the site's address expires now. */
    private fun clearCookies(url: String) {
        val cm = android.webkit.CookieManager.getInstance()
        val host = U.hostOf(url)
        val raw = cm.getCookie(url) ?: return
        val domains = mutableListOf(host)
        var h = host
        while (h.count { it == '.' } >= 2) { h = h.substringAfter('.'); domains.add(h) }
        for (c in raw.split(';')) {
            val name = c.substringBefore('=').trim()
            if (name.isEmpty()) continue
            for (d in domains) {
                cm.setCookie("https://$host", "$name=; Max-Age=0; Path=/; Domain=$d")
                cm.setCookie("https://$host", "$name=; Max-Age=0; Path=/")
            }
        }
        cm.flush()
    }
}

/**
 * Suggestions while typing in the address bar (BrowserCraft's suggest.rs): open tabs,
 * bookmarks and history on the phone, the "Link you copied" when the field is empty,
 * and what your search engine suggests for the words you type (Settings -> Browsing ->
 * Search suggestions; never in incognito tabs).
 */
object Suggest {
    fun query(text: String): JSONArray {
        val out = JSONArray()
        val q = text.trim().lowercase()
        val inc = Tabs.activeTab()?.incognito ?: false
        val seen = HashSet<String>()
        fun add(kind: String, title: String, url: String, icon: String, tabId: Int = 0) {
            val key = url.trimEnd('/')
            if (url.isEmpty() || !seen.add(key) || out.length() >= 9) return
            out.put(U.obj("k" to kind, "t" to title, "u" to url, "i" to icon, "id" to tabId))
        }
        if (q.isEmpty()) {
            clipboardLink()?.let { add("clip", "Link you copied", it, "") }
            val most = History.mostUsed(6)
            for (i in 0 until most.length()) most.optJSONObject(i)?.let { add("hist", it.optString("title"), it.optString("url"), it.optString("icon")) }
            return out
        }
        fun match(title: String, url: String) = title.lowercase().contains(q) || url.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").contains(q)
        // Open tabs first (switching beats a second copy), then bookmarks, then history.
        Tabs.tabs.filter { it !== Tabs.activeTab() && it.incognito == inc && it.url.startsWith("http") && match(it.title, it.url) }
            .take(3).forEach { add("tab", Bar.tabTitle(it), it.url, if (it.incognito) "" else it.favicon, it.id) }
        val links = Saved.nodes().flatMap { n -> listOfNotNull(n.link) + n.items }
        links.filter { match(it.title, it.url) }.take(3).forEach { add("bm", Saved.displayTitle(it), it.url, Saved.iconOf(it)) }
        if (!inc) {
            val hist = try { org.json.JSONObject(History.listJson(q, 0, 30)).optJSONArray("items") } catch (_: Exception) { null }
            // Pages whose address starts with what was typed come first.
            val list = (0 until (hist?.length() ?: 0)).mapNotNull { hist?.optJSONObject(it) }
                .sortedBy { if (it.optString("url").lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").startsWith(q)) 0 else 1 }
            list.forEach { add("hist", it.optString("title"), it.optString("url"), it.optString("icon")) }
        }
        return out
    }


    // The search engines' suggestion services (the OpenSearch answer: ["words", ["one", "two"...]]).
    private val ENGINE_SUGGEST = mapOf(
        "Google" to "https://suggestqueries.google.com/complete/search?client=firefox&ie=utf-8&oe=utf-8&hl=%l&q=%s",
        "DuckDuckGo" to "https://duckduckgo.com/ac/?type=list&kl=wt-wt&q=%s",
        "Bing" to "https://api.bing.com/osjson.aspx?query=%s",
        "Brave Search" to "https://search.brave.com/api/suggest?q=%s",
    )
    private val engineExec = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var latest = ""

    /** What the search engine suggests for [text] (on the main thread, only if still the latest). */
    fun fromEngine(text: String, done: (List<String>) -> Unit) {
        val q = text.trim()
        latest = q
        if (q.isEmpty() || q.length > 200 || !Prefs.searchSuggest || Tabs.activeTab()?.incognito != false) return
        if (Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE).containsMatchIn(q)) return   // an address, not words
        val name = Prefs.SEARCH_ENGINES[Prefs.search.coerceIn(0, Prefs.SEARCH_ENGINES.size - 1)].first
        val tpl = ENGINE_SUGGEST[name] ?: return
        val url = tpl.replace("%l", I18n.lang()).replace("%s", java.net.URLEncoder.encode(q, "UTF-8"))
        engineExec.execute {
            if (latest != q) return@execute   // typed on already
            val words = try {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 4000
                c.readTimeout = 4000
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) AndroidCraft/${U.version()}")
                val body = if (c.responseCode == 200) c.inputStream.readBytes().toString(Charsets.UTF_8) else ""
                c.disconnect()
                val arr = org.json.JSONArray(body).optJSONArray(1) ?: org.json.JSONArray()
                (0 until arr.length()).map { arr.optString(it).trim() }.filter { it.isNotEmpty() && !it.equals(q, true) }.distinct().take(5)
            } catch (e: Exception) {
                U.log("search suggestions: $e")
                emptyList()
            }
            if (words.isNotEmpty()) U.ui { if (latest == q) done(words) }
        }
    }

    /** The phone's suggestions with the search engine's: two of yours first, then the searches, then the rest. */
    fun merge(local: JSONArray, text: String, words: List<String>): JSONArray {
        val out = JSONArray()
        val l = (0 until local.length()).mapNotNull { local.optJSONObject(it) }
        l.take(2).forEach { out.put(it) }
        words.forEach { w -> out.put(U.obj("k" to "search", "t" to w, "u" to "${Prefs.searchBase()}?q=${java.net.URLEncoder.encode(w, "UTF-8")}", "i" to "", "id" to 0)) }
        l.drop(2).take(maxOf(0, 10 - out.length())).forEach { out.put(it) }
        return out
    }

    private fun clipboardLink(): String? = try {
        val cm = U.ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim() ?: ""
        Regex("^https?://\\S+$").find(text)?.value
    } catch (_: Exception) {
        null
    }
}
