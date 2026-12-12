package com.suppa.browser

import org.json.JSONObject
import java.util.Locale

/**
 * Interface languages (English, Русский, Deutsch, Español, 中文), from BrowserCraft:
 * the English text is the key and scripts/lang.json has the translations.
 * AndroidCraft's own pages translate themselves with i18n.js (Bridge puts it in
 * every page); [t] is for the few texts Android draws itself (text fields, notices).
 */
object I18n {
    @Volatile private var dict: JSONObject? = null
    @Volatile private var loaded = ""

    @Volatile private var langs: List<Pair<String, String>>? = null

    /** Languages offered in Settings: code to name (lang.json is big: it is read once). */
    fun languages(): List<Pair<String, String>> {
        langs?.let { return it }
        val l = all()?.optJSONObject("languages") ?: return listOf("en" to "English")
        return l.keys().asSequence().map { it to l.optString(it) }.toList().also { langs = it }
    }

    /** lang.json for AndroidCraft's pages: the language names and the texts of [l] only. */
    fun pageTexts(l: String): String {
        val a = all() ?: return "{}"
        val o = JSONObject()
        a.optJSONObject("languages")?.let { o.put("languages", it) }
        a.optJSONObject(l)?.let { o.put(l, it) }
        return o.toString()
    }

    private fun all(): JSONObject? = try { JSONObject(U.script("lang.json") ?: "{}") } catch (_: Exception) { null }

    /** The phone's language, if AndroidCraft has it (else English). */
    fun phoneLang(): String {
        val p = Locale.getDefault().language.lowercase()
        return if (languages().any { it.first == p }) p else "en"
    }

    /** The language in use: Settings, or the phone's for "auto". */
    fun lang(): String = if (Prefs.language == "auto") phoneLang() else Prefs.language

    /** [key] translated, then each "{}" filled with the next of [args] (site names, versions...). */
    fun f(key: String, vararg args: Any?): String {
        var out = t(key)
        for (a in args) {
            val i = out.indexOf("{}")
            if (i < 0) break
            out = out.substring(0, i) + a.toString() + out.substring(i + 2)
        }
        return out
    }

    fun t(s: String): String {
        val l = lang()
        if (l == "en") return s
        if (loaded != l) {
            dict = all()?.optJSONObject(l)
            loaded = l
        }
        return dict?.optString(s)?.takeIf { it.isNotEmpty() } ?: s
    }
}
