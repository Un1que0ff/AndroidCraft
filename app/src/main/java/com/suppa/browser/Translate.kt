package com.suppa.browser

import android.net.Uri
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Google Translate (translate.rs / translate_core.rs), into the interface language:
 *  * ≡ -> Translate page: the page is translated where it is, keeping its look, links and
 *    your login - no reload (scripts/translate.js). Again: back to the original.
 *  * Selected text -> "Translate": Google Translate with it, in a new tab.
 * AndroidCraft itself asks Google (so no site can block it), one request at a time.
 */
object Translate {
    /** One request at a time (Google refuses many at once). */
    private val worker = Executors.newSingleThreadExecutor()
    private var warnedAt = 0L

    /** Google's code for the interface language. */
    fun target(): String = when (I18n.lang()) {
        "ru" -> "ru"
        "de" -> "de"
        "es" -> "es"
        "zh" -> "zh-CN"
        else -> "en"
    }

    /** ≡ -> Translate page (again: the original). */
    fun page(t: Tab?) {
        val v = t?.view ?: return
        if (!t.url.startsWith("http")) return
        val js = U.script("translate.js") ?: return
        v.evaluateJavascript(js.replace("__TL__", target()), null)
    }

    /** Selected text: Google Translate with it, in a new tab next to this one. */
    fun selection(text: String) {
        val s = text.trim().take(4500)
        if (s.isEmpty()) return
        Tabs.openUrl("https://translate.google.com/?sl=auto&tl=${target()}&op=translate&text=" + Uri.encode(s), "new")
    }

    /** {t:"translate", b, tl, q:[texts]} from translate.js: the texts go to Google (in the background). */
    fun onMessage(view: WebView, m: JSONObject) {
        val texts = m.optJSONArray("q")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: return
        if (texts.isEmpty()) return
        val tl = m.optString("tl", "en").filter { it.isLetterOrDigit() || it == '-' }.take(8).ifEmpty { "en" }
        val batch = m.optLong("b")
        worker.execute {
            val out = translate(tl, texts)
            U.ui {
                if (out.isNotEmpty() && out.all { it.isEmpty() } && System.currentTimeMillis() - warnedAt > 60_000) {
                    warnedAt = System.currentTimeMillis()
                    Popup.message(I18n.t("The page was not translated"), I18n.t("Google Translate did not answer. Check your internet connection and try again."))
                }
                view.evaluateJavascript("window.__suppaTr && window.__suppaTr.apply($batch, ${JSONArray(out)})", null)
            }
        }
    }

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            val code = c.responseCode
            if (code !in 200..299) {
                // (In the log: why Google did not translate, e.g. 429 = too many requests.)
                U.log("translate: Google answered $code")
                null
            } else c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    } catch (e: Exception) {
        U.log("translate: $e")
        null
    }

    /** Translations of [texts] (an empty string where one failed: the original stays). */
    private fun translate(tl: String, texts: List<String>): List<String> {
        val url = StringBuilder("https://translate.googleapis.com/translate_a/t?client=gtx&sl=auto&tl=$tl&format=text")
        for (t in texts) url.append("&q=").append(Uri.encode(t))
        val body = get(url.toString()) ?: return List(texts.size) { "" }
        parseMany(body, texts.size)?.let { return it }
        U.log("translate: unexpected answer: ${body.take(200)}")
        // One by one (another answer shape, or the batch was refused).
        return texts.map { t ->
            get("https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=auto&tl=$tl&q=" + Uri.encode(t))?.let { parseSingle(it) } ?: ""
        }
    }

    /** translate_a/t answers ["a","b"] or [["a","en"],["b","en"]] (or "a" for one text). */
    private fun parseMany(body: String, n: Int): List<String>? = try {
        val s = body.trim()
        when {
            s.startsWith("\"") && n == 1 -> listOf(JSONArray("[$s]").getString(0))
            else -> {
                val a = JSONArray(s)
                val list = if (n == 1 && a.length() == 2 && a.opt(0) is String && a.opt(1) is String) listOf(a.getString(0))
                else (0 until a.length()).map { i ->
                    when (val x = a.get(i)) {
                        is String -> x
                        is JSONArray -> x.getString(0)
                        else -> throw IllegalStateException()
                    }
                }
                list.takeIf { it.size == n }
            }
        }
    } catch (_: Exception) { null }

    /** translate_a/single answers [[["sentence", "source", ...], ...], ...]: the sentences joined. */
    private fun parseSingle(body: String): String? = try {
        val parts = JSONArray(body.trim()).getJSONArray(0)
        (0 until parts.length()).mapNotNull { parts.optJSONArray(it)?.optString(0) }.joinToString("")
    } catch (_: Exception) { null }
}
