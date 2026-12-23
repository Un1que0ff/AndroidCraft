package com.suppa.browser

import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Addresses before they open: tracking parts removed (Clean links), and
 * http:// sites tried as https:// first (Secure connections first), like BrowserCraft.
 *
 * Clean links uses the rules of ClearURLs (https://github.com/ClearURLs/Rules, by
 * Kevin Röbert and contributors, LGPL-3.0): AndroidCraft downloads the rules file
 * (data.min.json, every 4 days) and applies it with its own code, as BrowserCraft's
 * cleanurl.rs does: per provider (urlPattern, exceptions) the "rules" and
 * "referralMarketing" name the parameters to take out, "rawRules" are cut out of
 * the whole address and "redirections" give the real target of a tracking redirect.
 * Until the file is there, a small built-in list is used.
 */
object Links {
    private const val RULES_URL = "https://raw.githubusercontent.com/ClearURLs/Rules/master/data.min.json"
    private const val MAX_AGE = 4L * 86_400_000

    private class Provider(val pattern: Regex, val exceptions: List<Regex>, val params: List<Regex>, val raw: List<Regex>, val redirections: List<Regex>)

    @Volatile private var providers: List<Provider>? = null

    /** Search parameters of Google that are never taken out. */
    private val KEEP = setOf("q", "udm", "tbm", "tbs", "filter", "pws", "nfpr", "start", "num", "hl", "gl", "lr", "safe")

    private fun rulesFile() = File(U.dataDir(), "filters/clearurls.json")

    /** Start: read the rules, and download them when missing or old. */
    fun init() {
        U.bg {
            val f = rulesFile()
            U.readText(f)?.let { providers = parseRules(it) }
            if (!f.isFile || System.currentTimeMillis() - f.lastModified() > MAX_AGE) {
                try {
                    val c = URL(RULES_URL).openConnection() as HttpURLConnection
                    c.connectTimeout = 15000
                    c.readTimeout = 30000
                    c.setRequestProperty("User-Agent", "AndroidCraft/${U.version()}")
                    if (c.responseCode == 200) {
                        val text = c.inputStream.bufferedReader().use { it.readText() }
                        val parsed = parseRules(text)
                        if (parsed.isNotEmpty()) {
                            U.writeAtomic(f, text)
                            providers = parsed
                        }
                    }
                    c.disconnect()
                } catch (e: Exception) {
                    U.log("clean links rules: $e")
                }
            }
        }
    }

    private fun re(p: String, full: Boolean = false): Regex? = try {
        Regex(if (full) "^(?:$p)$" else p, RegexOption.IGNORE_CASE)
    } catch (_: Exception) {
        null   // a pattern written for JavaScript that Java can't read
    }

    private fun parseRules(json: String): List<Provider> {
        val root = try { JSONObject(json).optJSONObject("providers") } catch (_: Exception) { null } ?: return emptyList()
        val out = ArrayList<Provider>()
        fun list(o: JSONObject, k: String): List<String> = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        for (name in root.keys()) {
            val p = root.optJSONObject(name) ?: continue
            // "completeProvider" blocks a whole site: that is the ad blocker's job.
            if (p.optBoolean("completeProvider")) continue
            val pattern = re(p.optString("urlPattern")) ?: continue
            out.add(
                Provider(
                    pattern,
                    list(p, "exceptions").mapNotNull { re(it) },
                    (list(p, "rules") + list(p, "referralMarketing")).mapNotNull { re(it, full = true) },
                    list(p, "rawRules").mapNotNull { re(it) },
                    list(p, "redirections").mapNotNull { re(it) },
                ),
            )
        }
        return out
    }

    private fun stripParams(part: String, names: List<Regex>, google: Boolean): String =
        part.split('&').filter { kv ->
            if (kv.isEmpty()) return@filter false
            val n = try { Uri.decode(kv.substringBefore('=')) } catch (_: Exception) { kv.substringBefore('=') }
            (google && n in KEEP) || names.none { it.matches(n) }
        }.joinToString("&")

    /** ClearURLs: the clean address, or null when nothing changes (or the rules aren't loaded). */
    private fun clearUrls(url: String, depth: Int = 0): String? {
        val rules = providers ?: return null
        if (url.length > 8000 || depth > 3) return null
        val active = rules.filter { p -> p.pattern.containsMatchIn(url) && p.exceptions.none { it.containsMatchIn(url) } }
        if (active.isEmpty()) return null
        // A tracking redirect: straight to its target.
        for (p in active) for (r in p.redirections) {
            val g = r.find(url)?.groupValues?.getOrNull(1) ?: continue
            val target = try { Uri.decode(g) } catch (_: Exception) { g }
            if (target.startsWith("http://") || target.startsWith("https://")) return clearUrls(target, depth + 1) ?: target
        }
        var u = url
        for (p in active) for (r in p.raw) u = r.replace(u, "")
        val names = active.flatMap { it.params }
        val google = U.hostOf(url).contains("google.")
        val base = u.substringBefore('#')
        val frag = if (u.contains('#')) u.substringAfter('#') else null
        val path = base.substringBefore('?')
        val query = if (base.contains('?')) base.substringAfter('?') else null
        val sb = StringBuilder(path)
        if (query != null) stripParams(query, names, google).takeIf { it.isNotEmpty() }?.let { sb.append('?').append(it) }
        if (frag != null) {
            val f = if (frag.contains('=')) stripParams(frag, names, google) else frag
            if (f.isNotEmpty()) sb.append('#').append(f)
        }
        val out = sb.toString()
        return if (out != url) out else null
    }

    /** Query parameters that only track you (a built-in list; nothing is downloaded). */
    private val TRACKING = setOf(
        "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "ysclid", "twclid", "ttclid",
        "igshid", "igsh", "mc_cid", "mc_eid", "mkt_tok", "_hsenc", "_hsmi", "hsctatracking", "oly_anon_id", "oly_enc_id",
        "vero_id", "vero_conv", "__s", "_openstat", "spm", "scm", "s_cid", "wickedid", "rb_clickid", "sc_cid",
        "trk", "trkCampaign", "trackingId", "ref_src", "ref_url", "si", "feature", "pp",
    )
    private val TRACKING_PREFIX = listOf("utm_", "pk_", "mtm_", "hsa_", "ga_", "itm_")
    private val TRACKING_LC = TRACKING.map { it.lowercase() }.toSet()

    private fun isTracking(host: String, name: String): Boolean {
        val n = name.lowercase()
        if (TRACKING_PREFIX.any { n.startsWith(it) }) return true
        if (n !in TRACKING_LC) return false
        // A few short names are tracking only on some sites.
        return when (n) {
            "si" -> host.endsWith("youtube.com") || host == "youtu.be"
            "feature", "pp" -> host.endsWith("youtube.com") || host == "youtu.be"
            "trk" -> host.endsWith("linkedin.com")
            "spm", "scm" -> host.endsWith("aliexpress.com") || host.endsWith("taobao.com") || host.endsWith("tmall.com")
            else -> true
        }
    }

    /** The address without its tracking parameters (Settings -> Browsing -> Clean links). */
    fun clean(url0: String): String {
        if (!Prefs.cleanLinks || !url0.startsWith("http")) return url0
        val url = try { clearUrls(url0) } catch (_: Exception) { null } ?: url0
        if (!url.contains('?')) return url
        return try {
            val u = Uri.parse(url)
            val host = u.host?.lowercase() ?: return url
            val q = u.encodedQuery ?: return url
            val parts = q.split('&').filter { it.isNotEmpty() }
            val kept = parts.filter { p -> !isTracking(host, Uri.decode(p.substringBefore('='))) }
            if (kept.size == parts.size) return url
            u.buildUpon().encodedQuery(if (kept.isEmpty()) null else kept.joinToString("&")).build().toString()
        } catch (_: Exception) {
            url
        }
    }

    private val NUMBERS = Regex("^[0-9.]+$")

    private fun isLocal(host: String): Boolean =
        host == "localhost" || host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home") || host.endsWith(".internal") ||
            !host.contains('.') || NUMBERS.matches(host) || host.contains(':')

    /** http://site -> https://site, unless the site is local or you opened its http version anyway. */
    fun upgrade(url: String): String? {
        if (!Prefs.httpsFirst || !url.startsWith("http://", ignoreCase = true)) return null
        val host = U.hostOf(url)
        if (host.isEmpty() || isLocal(host) || Prefs.hostIn(Prefs.httpAllow, host)) return null
        return "https://" + url.substring(7)
    }

    /** "Open anyway": this site's http:// pages open without asking again. */
    fun allowHttp(url: String) {
        val h = U.siteOf(url)
        if (h.isEmpty() || h in Prefs.httpAllow) return
        Prefs.httpAllow.add(h)
        Prefs.save()
    }
}
