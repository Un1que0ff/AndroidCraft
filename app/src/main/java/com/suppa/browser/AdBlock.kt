package com.suppa.browser

import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The ad and tracker blocker (adblock.rs): the same filter lists as on Windows
 * (EasyList, EasyPrivacy, uBlock filters and quick fixes, the cookie-banner
 * list) plus your own rules (.txt files in scripts/filters), in EasyList / uBlock
 * syntax. Network rules block requests; element-hiding rules hide ads with CSS.
 * (Scriptlets and procedural cosmetic rules of uBlock are not supported here.)
 */
object AdBlock {
    class FilterList(val id: String, val name: String, val about: String, val group: String, val file: String, val url: String, val defaultOn: Boolean)

    /** The filter lists you can turn on in Settings -> Privacy (the same as BrowserCraft's filter_lists.rs). */
    val CATALOGUE = listOf(
        // Ads and trackers
        FilterList("easylist", "EasyList", "The main list of ads", "ads", "easylist.txt", "https://easylist.to/easylist/easylist.txt", true),
        FilterList("easyprivacy", "EasyPrivacy", "Trackers and analytics", "ads", "easyprivacy.txt", "https://easylist.to/easylist/easyprivacy.txt", true),
        FilterList("ublock", "uBlock filters", "uBlock Origin's own rules, also against YouTube and Spotify ads", "ads", "ublock-filters.txt", "https://ublockorigin.github.io/uAssets/filters/filters.txt", true),
        FilterList("ublock-quick", "uBlock filters - Quick fixes", "Fast fixes for sites that just changed their ads (YouTube...)", "ads", "ublock-quick-fixes.txt", "https://ublockorigin.github.io/uAssets/filters/quick-fixes.txt", true),
        FilterList("ublock-privacy", "uBlock filters - Privacy", "More trackers", "ads", "ublock-privacy.txt", "https://ublockorigin.github.io/uAssets/filters/privacy.txt", false),
        FilterList("ublock-unbreak", "uBlock filters - Unbreak", "Fixes sites the other lists break", "ads", "ublock-unbreak.txt", "https://ublockorigin.github.io/uAssets/filters/unbreak.txt", false),
        FilterList("adguard-base", "AdGuard Base", "AdGuard's main list of ads", "ads", "adguard-base.txt", "https://filters.adtidy.org/extension/ublock/filters/2.txt", false),
        FilterList("adguard-mobile", "AdGuard Mobile Ads", "Ads made for phones (in-page banners, app ads)", "ads", "adguard-mobile.txt", "https://filters.adtidy.org/extension/ublock/filters/11.txt", false),
        FilterList("adguard-tracking", "AdGuard Tracking Protection", "AdGuard's list of trackers", "ads", "adguard-tracking.txt", "https://filters.adtidy.org/extension/ublock/filters/3.txt", false),
        FilterList("peter-lowe", "Peter Lowe's list", "Ad and tracking servers", "ads", "peter-lowe.txt", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext", false),
        // Annoyances
        FilterList("cookies", "Fanboy's Cookie list", "Cookie banners", "annoyances", "cookie-banners.txt", "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt", true),
        FilterList("fanboy-annoyance", "Fanboy's Annoyance list", "Pop-ups, \"sign up\" boxes, chat bubbles", "annoyances", "fanboy-annoyance.txt", "https://secure.fanboy.co.nz/fanboy-annoyance.txt", false),
        FilterList("fanboy-social", "Fanboy's Social list", "Share and like buttons, social widgets", "annoyances", "fanboy-social.txt", "https://secure.fanboy.co.nz/fanboy-social.txt", false),
        FilterList("adguard-annoyances", "AdGuard Annoyances", "Pop-ups, app banners, widgets", "annoyances", "adguard-annoyances.txt", "https://filters.adtidy.org/extension/ublock/filters/14.txt", false),
        // Safety
        FilterList("ublock-badware", "uBlock filters - Badware risks", "Scam and fake-download sites", "safety", "ublock-badware.txt", "https://ublockorigin.github.io/uAssets/filters/badware.txt", false),
        FilterList("ublock-abuse", "uBlock filters - Resource abuse", "Hidden crypto miners", "safety", "ublock-abuse.txt", "https://ublockorigin.github.io/uAssets/filters/resource-abuse.txt", false),
        FilterList("urlhaus", "Malicious URL Blocklist", "Sites that spread malware (URLhaus)", "safety", "urlhaus.txt", "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter.txt", false),
        // Regional
        FilterList("easylist-de", "EasyList Germany", "German sites", "regional", "easylist-germany.txt", "https://easylist.to/easylistgermany/easylistgermany.txt", false),
        FilterList("ru-adlist", "RU AdList", "Russian sites", "regional", "ru-adlist.txt", "https://easylist-downloads.adblockplus.org/advblock+cssfixes.txt", false),
        FilterList("easylist-es", "EasyList Spanish", "Spanish sites", "regional", "easylist-spanish.txt", "https://easylist-downloads.adblockplus.org/easylistspanish.txt", false),
        FilterList("easylist-zh", "EasyList China", "Chinese sites", "regional", "easylist-china.txt", "https://easylist-downloads.adblockplus.org/easylistchina.txt", false),
    )
    val DEFAULT_LISTS: Set<String> = CATALOGUE.filter { it.defaultOn }.map { it.id }.toSet()

    /** The lists turned on (Settings), in catalogue order. */
    private fun lists() = CATALOGUE.filter { it.id in Prefs.adLists }

    /** AndroidCraft's own rules for the site options (Block Spotify ads). */
    private fun builtinRules(): List<String> = if (!Prefs.spotifyAds) emptyList() else listOf(
        "||spclient.wg.spotify.com/ads/\$xmlhttprequest,other",
        "||spclient.wg.spotify.com/ad-logic/\$xmlhttprequest,other",
        "||audio-ak-spotify-com.akamaized.net/ad/",
        "||adeventtracker.spotify.com^",
        "||pubads.g.doubleclick.net^\$domain=open.spotify.com",
    )
    private const val MAX_AGE = 4L * 86_400_000

    private class Rule(
        val pattern: String, val hostAnchor: Boolean, val start: Boolean, val end: Boolean,
        val party: Int, val domains: Hosts?, val notDomains: Hosts?, val types: Set<String>?, val notTypes: Set<String>?,
    ) {
        /** The start of the pattern up to its first * or ^ (an unanchored rule is tried where it appears). */
        val lit: String = pattern.takeWhile { it != '*' && it != '^' }
    }

    /**
     * Host names. [wild]: some are "name.*" (that name in every country); only then are
     * those forms of a host looked up (making them for every request was most of the work).
     */
    private class Hosts : HashSet<String>() {
        var wild = false

        override fun add(element: String): Boolean {
            if (element.endsWith(".*")) wild = true
            return super.add(element)
        }
    }

    private class Engine {
        val blockHosts = Hosts()
        val allowHosts = Hosts()
        val docAllow = Hosts()
        val block = HashMap<String, MutableList<Rule>>()
        val allow = HashMap<String, MutableList<Rule>>()
        val blockAny = mutableListOf<Rule>()
        val allowAny = mutableListOf<Rule>()
        val generic = LinkedHashSet<String>()
        val specific = HashMap<String, MutableList<String>>()
        val specificAllow = HashMap<String, MutableSet<String>>()
        /** Procedural hiding rules (uBlock's :has-text, :upward, :remove, :style...) per site; run by page.js. */
        val procedural = HashMap<String, MutableList<String>>()
        val proceduralAllow = HashSet<String>()
        /** Scriptlets (##+js(...)): each different call once, and which sites run which. */
        val calls = LinkedHashMap<String, Int>()
        val jsHosts = HashMap<String, MutableList<Int>>()
        val jsOff = HashMap<String, MutableList<Int>>()
        var rules = 0
        var scriptletData = ""
        var genericCss = ""
    }

    @Volatile private var engine: Engine? = null
    @Volatile var ready = false
        private set

    private fun dir() = File(U.dataDir(), "filters").also { it.mkdirs() }

    /** Start: build from the downloaded lists (downloading them first when missing or old). */
    fun init() {
        U.bg {
            val missing = lists().any { !File(dir(), it.file).isFile }
            if (missing) download()
            // The blocker as built last time, when the lists are the same: read in a fraction
            // of the time it takes to go through the lists again (every start).
            if (missing || !loadSaved()) quietly { build() }
            val oldest = lists().minOfOrNull { File(dir(), it.file).lastModified() } ?: System.currentTimeMillis()
            if (System.currentTimeMillis() - oldest > MAX_AGE) {
                download()
                quietly { build() }
            }
        }
    }

    fun update(force: Boolean) {
        if (force) Popup.message("Ad blocker", "Updating the filter lists...")
        U.bg {
            val n = download()
            build()
            if (force) U.ui { Popup.message("Ad blocker", I18n.t("%1 of %2 filter lists updated - %3 rules.").replace("%1", "$n").replace("%2", "${lists().size}").replace("%3", "${engine?.rules ?: 0}")) }
        }
    }

    /** Lists turned on or off in Settings: the new ones are downloaded, then the blocker is rebuilt. */
    fun listsChanged() {
        U.bg {
            if (lists().any { !File(dir(), it.file).isFile }) download(onlyMissing = true)
            quietly { build() }
        }
    }

    private fun download(onlyMissing: Boolean = false): Int {
        var ok = 0
        for (l in lists()) {
            val name = l.file
            val url = l.url
            if (onlyMissing && File(dir(), name).isFile) continue
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.setRequestProperty("User-Agent", "AndroidCraft/${U.version()}")
                if (c.responseCode == 200) {
                    val text = c.inputStream.bufferedReader().use { it.readText() }
                    if (text.length > 1000) {
                        U.writeAtomic(File(dir(), name), text)
                        ok++
                    }
                }
                c.disconnect()
            } catch (e: Exception) {
                U.log("filter list $name: $e")
            }
        }
        U.log("ad blocker: $ok filter lists downloaded")
        return ok
    }

    /** Going through all the lists is long: it gives way to the screen and the pages meanwhile. */
    private fun quietly(f: () -> Unit) {
        val tid = android.os.Process.myTid()
        val old = android.os.Process.getThreadPriority(tid)
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        try { f() } finally { android.os.Process.setThreadPriority(old) }
    }

    private fun build() {
        val t0 = System.currentTimeMillis()
        val e = Engine()
        for (l in lists()) File(dir(), l.file).takeIf { it.isFile }?.forEachLine { parse(e, it) }
        builtinRules().forEach { parse(e, it) }
        // Your own rules: the built-in example file, or the files in your scripts folder.
        val own = File(U.scriptsDir(), "filters").listFiles { f -> f.name.endsWith(".txt") }
        if (own.isNullOrEmpty()) U.script("filters/my-filters.txt")?.lines()?.forEach { parse(e, it) }
        else own.forEach { f -> f.forEachLine { parse(e, it) } }
        e.genericCss = css(e.generic.toList())
        e.procedural.values.forEach { it.removeAll(e.proceduralAllow) }
        e.scriptletData = U.obj(
            "calls" to org.json.JSONArray(e.calls.keys.map { org.json.JSONArray(it) }),
            "hosts" to org.json.JSONObject(e.jsHosts.mapValues { org.json.JSONArray(it.value) }),
            "off" to org.json.JSONObject(e.jsOff.mapValues { org.json.JSONArray(it.value) }),
        ).toString()
        engine = e
        ready = true
        U.log("ad blocker ready: ${e.rules} rules in ${System.currentTimeMillis() - t0} ms")
        U.ui { Content.invalidate() }
        try {
            save(e, File(dir(), SAVED), sourcesKey())
        } catch (x: Exception) {
            U.log("ad blocker: not saved: $x")
            File(dir(), SAVED).delete()
        }
    }

    private const val SAVED = "engine.bin"

    /** What the blocker was built from: the lists (and their dates), your own rules, the options, this version. */
    private fun sourcesKey(): String {
        val sb = StringBuilder("v").append(U.version()).append(';')
        for (l in lists()) File(dir(), l.file).let { sb.append(l.file).append(':').append(it.length()).append(':').append(it.lastModified()).append(';') }
        val own = File(U.scriptsDir(), "filters").listFiles { f -> f.name.endsWith(".txt") }
        own?.sortedBy { it.name }?.forEach { sb.append(it.name).append(':').append(it.length()).append(':').append(it.lastModified()).append(';') }
        sb.append("spotify:").append(Prefs.spotifyAds)
        return sb.toString()
    }

    private fun loadSaved(): Boolean {
        val f = File(dir(), SAVED)
        if (!f.isFile) return false
        val t0 = System.currentTimeMillis()
        val e = try {
            load(f, sourcesKey())
        } catch (x: Exception) {
            U.log("ad blocker: saved copy unreadable: $x")
            null
        } ?: return false
        engine = e
        ready = true
        U.log("ad blocker ready (saved): ${e.rules} rules in ${System.currentTimeMillis() - t0} ms")
        U.ui { Content.invalidate() }
        return true
    }

    // ---- parsing -------------------------------------------------------------------------

    private val PROCEDURAL = listOf(
        ":has-text(", ":-abp-", ":xpath(", ":style(", ":remove(", ":matches-css", ":upward(", ":min-text-length(",
        ":watch-attr(", ":matches-path(", ":others(", ":if(", ":if-not(", ":nth-ancestor(", ":remove-attr(",
        ":remove-class(", ":matches-attr(", ":matches-prop(", ":spath(", ":shadow", ":contains(", ":matches-media(",
    )
    private val SKIP_OPTS = setOf(
        "document", "doc", "popup", "csp", "redirect", "redirect-rule", "removeparam", "badfilter", "header", "permissions",
        "replace", "urltransform", "uritransform", "cname", "inline-script", "inline-font", "denyallow", "to", "popunder",
        "generichide", "ghide", "elemhide", "ehide", "specifichide", "shide", "urlskip", "rewrite", "empty", "mp4",
    )
    private val TYPE_ALIAS = mapOf("css" to "stylesheet", "xhr" to "xmlhttprequest", "frame" to "subdocument", "iframe" to "subdocument")

    private fun parse(e: Engine, raw: String) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return
        // Scriptlets: domains##+js(name, args...), domains#@#+js(...)
        val js = line.indexOf("#+js(")
        if (js > 0 && line.endsWith(")") && (line[js - 1] == '#' || (js >= 2 && line.substring(js - 2, js) == "#@"))) {
            val exception = line[js - 1] == '@'
            val doms = line.substring(0, if (exception) js - 2 else js - 1).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("~") }
            val args = scriptletArgs(line.substring(js + 5, line.length - 1))
            if (doms.isEmpty()) return   // scriptlets for every site: too risky without uBlock's own checks
            if (exception) {
                val idx = if (args.isEmpty()) -1 else e.calls.getOrPut(org.json.JSONArray(args).toString()) { e.calls.size }
                doms.forEach { e.jsOff.getOrPut(it) { mutableListOf() }.add(idx) }
            } else {
                if (args.isEmpty() || args[0].startsWith("trusted-")) return
                val idx = e.calls.getOrPut(org.json.JSONArray(args).toString()) { e.calls.size }
                doms.forEach { e.jsHosts.getOrPut(it) { mutableListOf() }.add(idx) }
                e.rules++
            }
            return
        }
        // Element hiding: domains##selector, domains#@#selector
        val hide = line.indexOf("##")
        val unhide = line.indexOf("#@#")
        if (hide >= 0 || unhide >= 0) {
            val allow = unhide >= 0 && (hide < 0 || unhide < hide)
            val at = if (allow) unhide else hide
            val sel = line.substring(at + if (allow) 3 else 2).trim()
            if (sel.isEmpty() || sel.startsWith("+js") || sel.startsWith("^") || sel.startsWith("+")) return
            val doms = if (at == 0) emptyList() else line.substring(0, at).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            if (sel.indexOf(':') >= 0 && PROCEDURAL.any { sel.contains(it) }) {
                // Only for the sites they name (uBlock syntax; page.js runs them).
                val sites = doms.filter { !it.startsWith("~") }
                if (sites.isEmpty() || sel.contains(":xpath(") || sel.contains(":-abp-")) return
                if (allow) e.proceduralAllow.add(sel)
                else sites.forEach { e.procedural.getOrPut(it) { mutableListOf() }.add(sel) }
                e.rules++
                return
            }
            val pos = doms.filter { !it.startsWith("~") }
            if (allow) {
                if (pos.isEmpty()) e.generic.remove(sel) else pos.forEach { e.specificAllow.getOrPut(it) { HashSet() }.add(sel) }
            } else if (doms.none { !it.startsWith("~") }) {
                e.generic.add(sel)
            } else {
                pos.forEach { e.specific.getOrPut(it) { mutableListOf() }.add(sel) }
            }
            e.rules++
            return
        }
        if (line.contains("#$#") || line.contains("#?#") || line.contains("#%#")) return
        var text = line
        val exception = text.startsWith("@@")
        if (exception) text = text.substring(2)
        // Regular-expression rules are skipped (too slow to run on every request on a phone).
        if (text.startsWith("/") && text.length > 2 && (text.endsWith("/") || text.contains("/$"))) return
        var opts: List<String> = emptyList()
        val dollar = text.lastIndexOf('$')
        if (dollar >= 0 && !text.substring(dollar).contains('/')) {
            opts = text.substring(dollar + 1).split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            text = text.substring(0, dollar)
        }
        var party = -1
        var domains: Hosts? = null
        var notDomains: Hosts? = null
        var types: MutableSet<String>? = null
        var notTypes: MutableSet<String>? = null
        var isDoc = false
        for (o in opts) {
            val name = o.substringBefore('=')
            when {
                name == "third-party" || name == "3p" -> party = 1
                name == "~third-party" || name == "1p" || name == "first-party" || name == "~3p" -> party = 0
                name == "domain" || name == "from" -> for (d in o.substringAfter('=').split('|')) {
                    if (d.startsWith("~")) (notDomains ?: Hosts().also { notDomains = it }).add(d.drop(1))
                    // ("google.*" = google of every country: kept, else the rule would be for every site)
                    else (domains ?: Hosts().also { domains = it }).add(d)
                }
                name == "important" || name == "match-case" || name == "all" -> {}
                (name == "document" || name == "doc") && exception -> isDoc = true
                name in SKIP_OPTS -> return
                name.startsWith("~") -> (notTypes ?: HashSet<String>().also { notTypes = it }).add(TYPE_ALIAS[name.drop(1)] ?: name.drop(1))
                else -> (types ?: HashSet<String>().also { types = it }).add(TYPE_ALIAS[name] ?: name)
            }
        }
        val p = text.lowercase()
        if (p.isEmpty() || p == "*" || p == "|" || p == "||") return
        // Plain "||example.com^": a host list (fast).
        val plainHost = p.startsWith("||") && p.endsWith("^") && p.length > 3 && (2 until p.length - 1).all { val c = p[it]; c.isLetterOrDigit() || c == '.' || c == '-' }
        if (isDoc) {
            if (plainHost) e.docAllow.add(p.substring(2, p.length - 1))
            return
        }
        if (plainHost && party < 0 && domains == null && notDomains == null && types == null && notTypes == null) {
            (if (exception) e.allowHosts else e.blockHosts).add(p.substring(2, p.length - 1))
            e.rules++
            return
        }
        val hostAnchor = p.startsWith("||")
        val start = !hostAnchor && p.startsWith("|")
        val end = p.endsWith("|") && !p.endsWith("||")
        var body = p
        if (hostAnchor) body = body.substring(2) else if (start) body = body.substring(1)
        if (end) body = body.dropLast(1)
        val rule = Rule(body, hostAnchor, start, end, party, domains, notDomains, types, notTypes)
        val token = bestToken(body, hostAnchor || start, end)
        if (token == null) (if (exception) e.allowAny else e.blockAny).add(rule)
        else (if (exception) e.allow else e.block).getOrPut(token) { mutableListOf() }.add(rule)
        e.rules++
    }

    /** The longest run of letters/digits that every matching address must contain. */
    private fun bestToken(p: String, startAnchored: Boolean, endAnchored: Boolean): String? {
        var best: String? = null
        var i = 0
        while (i < p.length) {
            if (!p[i].isLetterOrDigit()) { i++; continue }
            val s = i
            while (i < p.length && p[i].isLetterOrDigit()) i++
            // Only a whole word of the address: not next to a wildcard or an open end.
            val okStart = if (s == 0) startAnchored else p[s - 1] != '*'
            val okEnd = if (i == p.length) endAnchored else p[i] != '*'
            if (!okStart || !okEnd) continue
            val tok = p.substring(s, i)
            if (tok.length >= 3 && (best == null || tok.length > best.length) && tok != "http" && tok != "https" && tok != "www" && tok != "com") best = tok
        }
        return best
    }

    /** "name, a, b\\,c, 'd'" -> [name, a, "b,c", d] */
    private fun scriptletArgs(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length && s[i + 1] == ',') { cur.append(','); i += 2; continue }
            if (c == ',') { out.add(cur.toString()); cur.setLength(0); i++; continue }
            cur.append(c)
            i++
        }
        out.add(cur.toString())
        return out.map { a ->
            val t = a.trim()
            if (t.length >= 2 && (t[0] == '\'' || t[0] == '"') && t.last() == t[0]) t.substring(1, t.length - 1) else t
        }.let { if (it.size == 1 && it[0].isEmpty()) emptyList() else it }
    }

    /** The scriptlet rules (for scripts/scriptlets.js), as JSON; "" before the lists are loaded. */
    fun scriptletData(): String = engine?.scriptletData ?: ""

    /** Procedural hiding rules for one site and its parent domains (and "example.*"). */
    fun proceduralFor(host: String): List<String> {
        val e = engine ?: return emptyList()
        if (e.procedural.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        var h = host.lowercase()
        while (true) {
            e.procedural[h]?.let { out.addAll(it) }
            val labels = h.split('.')
            if (labels.size > 1) e.procedural[labels.dropLast(1).joinToString(".") + ".*"]?.let { out.addAll(it) }
            val i = h.indexOf('.')
            if (i < 0) break
            h = h.substring(i + 1)
        }
        return out.toList()
    }

    // ---- matching ------------------------------------------------------------------------

    private fun isSep(c: Char) = !(c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '%')

    /** Does pattern p (from pi) match s (from si), with * and ^? */
    private fun match(p: String, pi0: Int, s: String, si0: Int, end: Boolean): Boolean {
        var pi = pi0
        var si = si0
        while (pi < p.length) {
            val c = p[pi]
            when (c) {
                '*' -> {
                    while (pi < p.length && p[pi] == '*') pi++
                    if (pi == p.length) return true
                    for (k in si..s.length) if (match(p, pi, s, k, end)) return true
                    return false
                }
                '^' -> {
                    if (si == s.length) { pi++; continue }
                    if (!isSep(s[si])) return false
                    pi++; si++
                }
                else -> {
                    if (si >= s.length || s[si] != c) return false
                    pi++; si++
                }
            }
        }
        return !end || si == s.length
    }

    /** The site a host belongs to: "a.b.example.com" -> "example.com", "x.example.co.uk" -> "example.co.uk". */
    private fun base(h: String): String {
        val last = h.lastIndexOf('.')
        if (last < 0) return h
        val prev = h.lastIndexOf('.', last - 1)
        if (prev < 0) return h
        val from = if (last - prev - 1 <= 3 && h.length - last - 1 == 2) h.lastIndexOf('.', prev - 1) else prev
        return if (from < 0) h else h.substring(from + 1)
    }

    /** The host or one of its parent domains is in [set] (also as "name.*", if the set has those). */
    private fun hostIn(host: String, set: Hosts): Boolean {
        if (set.isEmpty()) return false
        var i = 0
        while (true) {
            val h = if (i == 0) host else host.substring(i)
            if (h in set) return true
            if (set.wild && wildIn(h, set)) return true
            val d = host.indexOf('.', i)
            if (d < 0) return false
            i = d + 1
        }
    }

    private fun wildIn(h: String, set: Set<String>): Boolean {
        val last = h.lastIndexOf('.')
        if (last <= 0) return false
        if (h.substring(0, last) + ".*" in set) return true
        val prev = h.lastIndexOf('.', last - 1)
        return prev > 0 && last - prev - 1 <= 3 && h.substring(0, prev) + ".*" in set
    }

    /** "google.lt" -> "google.*"; "google.co.uk" -> "google.co.*", "google.*" (uBlock's every-country names). */
    private fun wildForms(h: String): List<String> {
        val last = h.lastIndexOf('.')
        if (last <= 0) return emptyList()
        val one = h.substring(0, last) + ".*"
        val prev = h.lastIndexOf('.', last - 1)
        return if (prev > 0 && last - prev - 1 <= 3) listOf(one, h.substring(0, prev) + ".*") else listOf(one)
    }

    private val IMAGE_EXT = setOf("png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp")
    private val FONT_EXT = setOf("woff", "woff2", "ttf", "otf", "eot")
    private val MEDIA_EXT = setOf("mp4", "webm", "mp3", "m3u8", "ts", "ogg", "m4a")

    private fun guessType(url: String, accept: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('/').substringAfterLast('.', "")
        return when {
            accept.startsWith("image/") || ext in IMAGE_EXT -> "image"
            accept.startsWith("text/css") || ext == "css" -> "stylesheet"
            ext == "js" || ext == "mjs" -> "script"
            ext in FONT_EXT -> "font"
            ext in MEDIA_EXT -> "media"
            accept.startsWith("text/html") -> "subdocument"
            else -> "xmlhttprequest"
        }
    }

    private fun ruleMatches(r: Rule, url: String, host: String, pageHost: String, third: Boolean, type: () -> String): Boolean {
        if (r.party == 1 && !third) return false
        if (r.party == 0 && third) return false
        if (r.domains != null && !hostIn(pageHost, r.domains)) return false
        if (r.notDomains != null && hostIn(pageHost, r.notDomains)) return false
        if (r.types != null && type() !in r.types) return false
        if (r.notTypes != null && type() in r.notTypes) return false
        val p = r.pattern
        if (r.hostAnchor) {
            val hs = url.indexOf("://")
            if (hs < 0) return false
            var i = hs + 3
            val hostEnd = i + host.length
            while (i <= hostEnd) {
                if ((i == hs + 3 || url[i - 1] == '.') && match(p, 0, url, i, r.end)) return true
                val dot = url.indexOf('.', i)
                if (dot < 0 || dot >= hostEnd) break
                i = dot + 1
            }
            return false
        }
        if (r.start) return match(p, 0, url, 0, r.end)
        // Unanchored: wherever the first literal part appears.
        val lit = r.lit
        if (lit.isEmpty()) {
            for (i in 0..url.length) if (match(p, 0, url, i, r.end)) return true
            return false
        }
        var i = url.indexOf(lit)
        while (i >= 0) {
            if (match(p, 0, url, i, r.end)) return true
            i = url.indexOf(lit, i + 1)
        }
        return false
    }

    private fun anyRule(index: Map<String, List<Rule>>, any: List<Rule>, tokens: List<String>, url: String, host: String, page: String, third: Boolean, type: () -> String): Boolean {
        for (t in tokens) index[t]?.let { list -> for (r in list) if (ruleMatches(r, url, host, page, third, type)) return true }
        for (r in any) if (ruleMatches(r, url, host, page, third, type)) return true
        return false
    }

    private fun tokens(url: String): List<String> {
        val out = ArrayList<String>(24)
        var i = 0
        while (i < url.length) {
            if (!url[i].isLetterOrDigit()) { i++; continue }
            val s = i
            while (i < url.length && url[i].isLetterOrDigit()) i++
            if (i - s >= 3) out.add(url.substring(s, i))
        }
        return out
    }

    /** What a page's requests share (a page makes dozens of them): worked out once. */
    private class Page(val e: Engine, val url: String, val host: String, val base: String, val off: Boolean)

    @Volatile private var lastPage: Page? = null

    /** A request of a page (not the page itself): blocked? Called on the network thread. */
    fun shouldBlock(rawUrl: String, pageUrl: String, accept: String): Boolean {
        val e = engine ?: return false
        if (!rawUrl.startsWith("http")) return false
        val pg = lastPage?.takeIf { it.e === e && it.url == pageUrl } ?: U.hostOf(pageUrl).let { h ->
            Page(e, pageUrl, h, base(h), hostIn(h, e.docAllow)).also { lastPage = it }
        }
        if (pg.off) return false
        val url = rawUrl.lowercase()
        val host = U.hostOf(url)
        val pageHost = pg.host
        if (host.isEmpty()) return false
        val third = base(host) != pg.base
        var typeCache: String? = null
        val type = { typeCache ?: guessType(url, accept).also { typeCache = it } }
        val toks = tokens(url)
        val blocked = hostIn(host, e.blockHosts) || anyRule(e.block, e.blockAny, toks, url, host, pageHost, third, type)
        if (!blocked) return false
        if (hostIn(host, e.allowHosts)) return false
        return !anyRule(e.allow, e.allowAny, toks, url, host, pageHost, third, type)
    }

    // ---- the built blocker, saved ----------------------------------------------------------
    // Only what matching needs. Each text is written once; later uses point back to it
    // (rule options like "script" or a site name repeat thousands of times).

    private const val MAGIC = 0x41434231   // "ACB1": a new number when this format changes

    private class Out(val d: java.io.DataOutputStream) {
        private val seen = HashMap<String, Int>()
        fun str(s: String) {
            val i = seen[s]
            if (i != null) { d.writeInt(i); return }
            seen[s] = seen.size
            d.writeInt(-1)
            d.writeUTF(s)
        }
        fun big(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            d.writeInt(b.size)
            d.write(b)
        }
        fun strs(c: Collection<String>?) {
            if (c == null) { d.writeInt(-1); return }
            d.writeInt(c.size)
            for (x in c) str(x)
        }
        fun hosts(h: Hosts?) {
            strs(h)
            if (h != null) d.writeBoolean(h.wild)
        }
    }

    private class In(val d: java.io.DataInputStream) {
        private val seen = ArrayList<String>()
        fun str(): String {
            val i = d.readInt()
            if (i >= 0) return seen[i]
            return d.readUTF().also { seen.add(it) }
        }
        fun big(): String {
            val b = ByteArray(d.readInt())
            d.readFully(b)
            return String(b, Charsets.UTF_8)
        }
        fun <C : MutableCollection<String>> strs(make: (Int) -> C): C? {
            val n = d.readInt()
            if (n < 0) return null
            val c = make(n)
            repeat(n) { c.add(str()) }
            return c
        }
        fun hosts(): Hosts? = strs { Hosts() }?.also { it.wild = d.readBoolean() }
    }

    private fun save(e: Engine, f: File, key: String) {
        val tmp = File(f.path + ".tmp")
        java.io.DataOutputStream(java.io.BufferedOutputStream(java.io.FileOutputStream(tmp), 1 shl 16)).use { d ->
            val o = Out(d)
            d.writeInt(MAGIC)
            d.writeUTF(key)
            d.writeInt(e.rules)
            o.hosts(e.blockHosts); o.hosts(e.allowHosts); o.hosts(e.docAllow)
            for (m in listOf(e.block, e.allow)) {
                d.writeInt(m.size)
                for ((k, list) in m) { o.str(k); d.writeInt(list.size); list.forEach { rule(o, it) } }
            }
            for (list in listOf(e.blockAny, e.allowAny)) { d.writeInt(list.size); list.forEach { rule(o, it) } }
            o.strs(e.generic)
            for (m in listOf<Map<String, Collection<String>>>(e.specific, e.specificAllow, e.procedural)) {
                d.writeInt(m.size)
                for ((k, v) in m) { o.str(k); o.strs(v) }
            }
            o.big(e.scriptletData)
            o.big(e.genericCss)
        }
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    private fun rule(o: Out, r: Rule) {
        o.str(r.pattern)
        o.d.writeByte((if (r.hostAnchor) 1 else 0) or (if (r.start) 2 else 0) or (if (r.end) 4 else 0))
        o.d.writeByte(r.party)
        o.hosts(r.domains); o.hosts(r.notDomains); o.strs(r.types); o.strs(r.notTypes)
    }

    private fun rule(i: In): Rule {
        val pattern = i.str()
        val flags = i.d.readByte().toInt()
        val party = i.d.readByte().toInt()
        return Rule(pattern, flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, party, i.hosts(), i.hosts(), i.strs { HashSet(it * 2) }, i.strs { HashSet(it * 2) })
    }

    /** The saved blocker, or null when it was built from other lists (or is from another version). */
    private fun load(f: File, key: String): Engine? {
        java.io.DataInputStream(java.io.BufferedInputStream(java.io.FileInputStream(f), 1 shl 16)).use { d ->
            if (d.readInt() != MAGIC || d.readUTF() != key) return null
            val i = In(d)
            val e = Engine()
            e.rules = d.readInt()
            for (h in listOf(e.blockHosts, e.allowHosts, e.docAllow)) {
                val n = d.readInt()
                repeat(n) { h.add(i.str()) }
                if (n >= 0) h.wild = d.readBoolean()
            }
            for (m in listOf(e.block, e.allow)) {
                repeat(d.readInt()) {
                    val k = i.str()
                    val n = d.readInt()
                    m[k] = ArrayList<Rule>(n).also { l -> repeat(n) { l.add(rule(i)) } }
                }
            }
            for (list in listOf(e.blockAny, e.allowAny)) repeat(d.readInt()) { list.add(rule(i)) }
            i.strs { e.generic }
            repeat(d.readInt()) { val k = i.str(); e.specific[k] = i.strs { ArrayList(it) }!! }
            repeat(d.readInt()) { val k = i.str(); e.specificAllow[k] = i.strs { HashSet(it * 2) }!! }
            repeat(d.readInt()) { val k = i.str(); e.procedural[k] = i.strs { ArrayList(it) }!! }
            e.scriptletData = i.big()
            e.genericCss = i.big()
            return e
        }
    }

    // ---- element hiding ------------------------------------------------------------------

    /**
     * The style sheet for hiding rules. Plain selector lists, never one big :is(...):
     * the engine files a plain selector under its class / id / tag and checks an element
     * only against the few that can match, but a long :is() is checked against every
     * element at every style update (thousands of rules: whole seconds on a phone while a
     * page loads, and the bar, which shares that work, stops answering).
     * One selector the engine doesn't understand drops its whole list, so the lists only
     * hold selectors that are surely valid (the plain kind: tag, #id, .class, [attr]);
     * any other one gets a rule of its own.
     */
    private fun css(sels: List<String>, decl: String = "display:none!important"): String {
        if (sels.isEmpty()) return ""
        val (plain, other) = sels.partition { SAFE_SEL.matches(it) }
        val sb = StringBuilder()
        plain.chunked(400).forEach { sb.append(it.joinToString(",")).append('{').append(decl).append("}\n") }
        // (Never one that could spill into the next rules: braces, a comment, an open bracket or quote.)
        other.filter { balanced(it) }.forEach { sb.append(it).append('{').append(decl).append("}\n") }
        return sb.toString().trimEnd()
    }

    private fun balanced(sel: String): Boolean {
        if ('{' in sel || '}' in sel || "/*" in sel || '\n' in sel || sel.endsWith('\\')) return false
        val open = ArrayList<Char>()
        var quote = ' '
        var i = 0
        while (i < sel.length) {
            val c = sel[i]
            when {
                c == '\\' -> i++
                quote != ' ' -> if (c == quote) quote = ' '
                c == '"' || c == '\'' -> quote = c
                c == '(' || c == '[' -> open.add(c)
                c == ')' -> if (open.lastOrNull() == '(') open.removeAt(open.size - 1) else return false
                c == ']' -> if (open.lastOrNull() == '[') open.removeAt(open.size - 1) else return false
            }
            i++
        }
        return open.isEmpty() && quote == ' '
    }

    private const val IDENT = """(?:-?[_a-zA-Z][_a-zA-Z0-9-]*|--[_a-zA-Z0-9-]*)"""
    private const val ATTR = """\[\s*$IDENT\s*(?:[~|^$*]?=\s*(?:"[^"\\\n]*"|'[^'\\\n]*'|$IDENT)\s*(?:[iIsS]\s*)?)?\]"""
    private const val COMPOUND = """(?:(?:$IDENT|\*)(?:#$IDENT|\.$IDENT|$ATTR)*|(?:#$IDENT|\.$IDENT|$ATTR)+)"""
    private val SAFE_SEL = Regex("""$COMPOUND(?:\s*[>+~]\s*$COMPOUND|\s+$COMPOUND)*""")

    /** Hiding rules for every site (added by the page script at document start). */
    fun genericCss(): String = engine?.genericCss ?: ""

    /** Where pages load [genericCss] from (Bridge serves it). */
    const val CSS_URL = "https://suppa.ui/adblock.css"

    /** Changes with the style sheet: its address does too, so no frame keeps an old one. */
    fun cssVersion(): String = engine?.genericCss?.let { Integer.toHexString(it.hashCode()) + "-" + it.length } ?: "0"

    @Volatile private var cssBytes: Pair<Engine, ByteArray>? = null

    fun genericCssBytes(): ByteArray {
        val e = engine ?: return ByteArray(0)
        cssBytes?.let { if (it.first === e) return it.second }
        return e.genericCss.toByteArray().also { cssBytes = e to it }
    }

    /** Hiding rules for one site (and its parent domains). */
    fun cosmeticCss(host: String): String {
        val e = engine ?: return ""
        val out = LinkedHashSet<String>()
        val except = HashSet<String>()
        var h = host.lowercase()
        while (true) {
            e.specific[h]?.let { out.addAll(it) }
            e.specificAllow[h]?.let { except.addAll(it) }
            for (w in wildForms(h)) {
                e.specific[w]?.let { out.addAll(it) }
                e.specificAllow[w]?.let { except.addAll(it) }
            }
            val i = h.indexOf('.')
            if (i < 0) break
            h = h.substring(i + 1)
        }
        out.removeAll(except)
        var css = css(out.toList())
        // Generic rules turned off on this site.
        if (except.any { it in e.generic }) css += "\n" + css(except.filter { it in e.generic }, "display:revert!important")
        return css
    }
}
