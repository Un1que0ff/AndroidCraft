package com.suppa.browser

import android.net.Uri
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.util.WeakHashMap

/**
 * AndroidCraft's own pages (https://suppa.ui/, suppa.settings, suppa.history,
 * suppa.downloads, suppa.newtab) are answered from the scripts folder, like
 * the request interceptor on Windows. They talk to AndroidCraft with
 * window.chrome.webview.postMessage(...) and get messages through its
 * "message" event, the same API as WebView2: SHIM provides it on Android on
 * top of a message channel that only these origins get (web sites never see it).
 */
object Bridge {
    val ORIGINS = setOf(
        "https://suppa.ui", "https://suppa.settings", "https://suppa.history",
        "https://suppa.downloads", "https://suppa.newtab", "https://suppa.pdf",
    )

    private const val SHIM = """<script>(function(){
if(window.chrome&&window.chrome.webview)return;
var L=[],Q=[];window.chrome=window.chrome||{};
function host(){return window.suppaHost;}
function send(m){var h=host();var s=typeof m==='string'?m:JSON.stringify(m);if(h)h.postMessage(s);else Q.push(s);}
window.chrome.webview={postMessage:send,
 addEventListener:function(t,f){if(t==='message')L.push(f);},
 removeEventListener:function(t,f){var i=L.indexOf(f);if(i>=0)L.splice(i,1);}};
function hook(){var h=host();if(!h){setTimeout(hook,10);return;}
 h.onmessage=function(e){var d;try{d=JSON.parse(e.data);}catch(x){d=e.data;}
  var C=L.slice();for(var i=0;i<C.length;i++){try{C[i]({data:d});}catch(x){console.error(x);}}};
 while(Q.length)h.postMessage(Q.shift());}
hook();})();</script>"""

    private val replies = WeakHashMap<WebView, JavaScriptReplyProxy>()

    /** Lets this view's AndroidCraft pages talk to [onMessage] (view, origin host, text). */
    fun attach(view: WebView, onMessage: (WebView, String, String) -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            U.log("WebView too old: no message listener (update Android System WebView)")
            return
        }
        WebViewCompat.addWebMessageListener(view, "suppaHost", ORIGINS) { v, msg, origin, isMain, reply ->
            if (!isMain) return@addWebMessageListener
            replies[v] = reply
            val text = msg.data ?: return@addWebMessageListener
            onMessage(v, origin.host ?: "", text)
        }
    }

    /** Sends a message (JSON text) to the AndroidCraft page shown in [view]. */
    fun send(view: WebView?, json: String) {
        if (view == null) return
        U.ui {
            try {
                replies[view]?.postMessage(json)
            } catch (e: Exception) {
                U.log("bridge send failed: $e")
            }
        }
    }

    fun isSuppa(url: String) = U.hostOf(url).startsWith("suppa.")

    /** Interface scale for the chrome views (bar, menus, tab grid). */
    fun scale() = Prefs.uiScale / 100f

    /** Answers requests for AndroidCraft's own pages; null for everything else. */
    fun serve(url: String, chrome: Boolean = false, incognito: Boolean = false): WebResourceResponse? {
        // (Every request of every page comes here first: the others leave at once.)
        if (!url.startsWith("https://suppa.")) return null
        val uri = Uri.parse(url)
        val host = uri.host ?: return null
        if (uri.scheme != "https" || !host.startsWith("suppa.")) return null
        val path = (uri.path ?: "/").trimStart('/')
        // The interface languages, for every page.
        if (path == "lang.json") return langJson()
        if (path == "i18n.js") return file(path)
        return when (host) {
            "suppa.ui" -> {
                if (path.startsWith("thumb/")) {
                    // Pictures of your tabs: only for the tabs screen, never for a website (which
                    // could find out how many tabs you have, and their shapes).
                    if (!chrome) return notFound()
                    val id = path.removePrefix("thumb/").toIntOrNull() ?: 0
                    val bytes = Tabs.thumbFor(id) ?: return notFound()
                    return WebResourceResponse("image/jpeg", null, 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes))
                }
                if (path == "adblock.css") {
                    // (Its address changes with it: Chromium may keep it.)
                    val b = AdBlock.genericCssBytes()
                    val cache = if (b.isEmpty()) "no-store" else "max-age=31536000, immutable"
                    return WebResourceResponse("text/css", "utf-8", 200, "OK", mapOf("Cache-Control" to cache), ByteArrayInputStream(b))
                }
                val name = path.ifEmpty { "ui.html" }
                if (name.endsWith(".html")) html(page(name), true) else file(name)
            }
            "suppa.settings" -> html(page("settings.html"), false)
            "suppa.history" -> html(page("history.html"), false)
            "suppa.downloads" -> html(page("downloads.html"), false)
            "suppa.newtab" -> html(NewTab.html(), false)
            Pdf.HOST -> Pdf.serve(uri, incognito, { id -> html(page("pdf.html").replace("__PDF_ID__", id), false) }, { file(it) }, { notFound() })
            else -> notFound()
        }
    }

    private fun page(name: String): String {
        var text = U.script(name) ?: "<!doctype html><p>Missing $name</p>"
        if (name == "ui.html") {
            // The phone parts of the bar, after the shared ui.css / ui.js.
            text = text.replace("<link rel=\"stylesheet\" href=\"ui.css\">", "<link rel=\"stylesheet\" href=\"ui.css\"><link rel=\"stylesheet\" href=\"mobile.css\">")
            text = text.replace("<script src=\"ui.js\"></script>", "<script src=\"ui.js\"></script><script src=\"mobile.js\"></script>")
        }
        if (name == "menu.html") {
            // A menu is never wider than the phone's screen (long titles end in "..."), even
            // with a big interface scale on a small phone (its usual least width is more).
            text = text.replace(
                "<div id=\"m\"></div>",
                "<div id=\"m\"></div><script>window.chrome.webview.addEventListener('message',function(e){" +
                    "if(e.data&&e.data.maxw){var s=document.getElementById('m').style;s.maxWidth=e.data.maxw+'px';" +
                    "s.minWidth=Math.min(230,e.data.maxw)+'px';}});</script>",
            )
        }
        return text
    }

    private fun html(text: String, chrome: Boolean): WebResourceResponse {
        // A phone viewport, and the message channel, before anything else on the page.
        val s = scale()
        val vp = if (chrome) {
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=$s, minimum-scale=$s, maximum-scale=$s, user-scalable=no\">"
        } else {
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
        }
        // The interface language: i18n.js translates the page's English text as it appears.
        val lang = I18n.lang()
        val i18n = if (lang == "en") "" else "<script src=\"/i18n.js\"></script><script>SuppaI18n.set('$lang')</script>"
        val i = text.indexOf("<head>")
        val out = if (i >= 0) text.substring(0, i + 6) + vp + SHIM + i18n + text.substring(i + 6) else vp + SHIM + i18n + text
        return WebResourceResponse("text/html", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(out.toByteArray()))
    }

    private fun file(name: String): WebResourceResponse {
        val bytes = U.scriptBytes(name) ?: return notFound()
        val mime = when (name.substringAfterLast('.')) {
            "css" -> "text/css"
            "js" -> "application/javascript"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "json" -> "application/json"
            "mjs" -> "text/javascript"
            "bcmap", "pfb", "ttf", "otf" -> "application/octet-stream"
            else -> "text/plain"
        }
        return WebResourceResponse(mime, if (mime.startsWith("text") || mime.endsWith("json") || mime.endsWith("javascript")) "utf-8" else null, 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes))
    }

    private val langs = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** The scripts folder changed (lang.json may be the user's own now). */
    fun forget() = langs.clear()

    /**
     * Only the texts of the language in use (lang.json has all five: each page would read and
     * parse five times as much). A new language restarts AndroidCraft.
     */
    private fun langJson(): WebResourceResponse {
        val bytes = langs.getOrPut(I18n.lang()) { I18n.pageTexts(I18n.lang()).toByteArray() }
        return WebResourceResponse("application/json", "utf-8", 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(bytes))
    }

    private fun notFound() = WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
}

/** The start page (https://suppa.newtab/), filled in like newtab.rs does. */
object NewTab {
    const val URL = "https://suppa.newtab/"

    fun isNewTab(url: String) = url.isEmpty() || url.startsWith(URL) || url == "about:blank"

    fun html(): String {
        val t = U.script("newtab.html") ?: return ""
        return t.replace("{{SEARCH}}", Prefs.searchBase())
            .replace("{{THEME}}", themeCss())
            .replace("{{VERSION}}", U.version())
            // (Titles come from websites: no "<" or ">" of theirs can end the script, or anything
            // else around it, in your own copy of newtab.html too. JSON reads \u003c as "<".)
            .replace("{{SHORTCUTS}}", History.mostUsed(8).toString().replace("<", "\\u003c").replace(">", "\\u003e"))
    }

    private fun themeCss(): String {
        val c = Prefs.palette().toMap()
        return ":root{--theme:${if (Prefs.dark) "dark" else "light"}}body{background:${c["bg"]};color:${c["fg"]}}" +
            "h1 span{color:${Prefs.accentColor()}}input{background:${c["field"]};border-color:${c["border"]}}" +
            "input:focus{border-color:${Prefs.accentColor()}}#tiles{grid-template-columns:repeat(4,1fr)}"
    }
}
