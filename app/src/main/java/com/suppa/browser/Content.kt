package com.suppa.browser

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.util.WeakHashMap

/**
 * Scripts that run on web pages at document start (like the WebView2 version):
 * page.js (passwords, downloads of blob: links, site-specific hiding of ads),
 * cookies.js, youtube.js, the generic ad-hiding style sheet and the user's
 * own scripts (.js files in scripts/userscripts). Pages talk back through "suppaPage", which only ever
 * gets answers meant for the page's own origin.
 */
object Content {
    private var cached: String? = null
    private val listening = WeakHashMap<WebView, Boolean>()

    /** Settings -> Browsing -> Zoom on every website: the page's "no zooming" is taken out. */
    private const val FORCE_ZOOM = """(function(){if(window!==window.top)return;
function fix(){document.querySelectorAll('meta[name=viewport]').forEach(function(m){var c=m.getAttribute('content')||'';
var n=c.replace(/user-scalable\s*=\s*(no|0)/ig,'user-scalable=yes').replace(/maximum-scale\s*=\s*[\d.]+/ig,'maximum-scale=10');
if(n!==c)m.setAttribute('content',n);});}
document.addEventListener('DOMContentLoaded',fix);window.addEventListener('load',fix);setTimeout(fix,3000);})();"""

    fun invalidate() {
        cached = null
        Tabs.applySettings()
    }

    private fun script(): String {
        cached?.let { return it }
        val sb = StringBuilder()
        // (before page.js: it reads it when it starts)
        if (Prefs.autofill) sb.append(";window.__acAutofill=${U.obj("address" to I18n.t("Fill in an address"), "card" to I18n.t("Fill in a card"), "paypal" to I18n.t("Fill in PayPal"))};\n")
        // The texts page.js shows in websites, in the interface language.
        sb.append(";window.__acText=${U.obj("strong" to I18n.t("Use a strong password:"))};\n")
        sb.append(U.script("page.js") ?: "")
        if (Prefs.autoCookies) {
            sb.append("\n;window.__suppaCookieMode=${U.jsStr(Prefs.cookieMode)};")
            sb.append(U.script("cookies.js") ?: "")
        }
        if (Prefs.forceZoom) sb.append("\n;").append(FORCE_ZOOM)
        // (It does something only on darkened pages: it checks that itself.)
        if (Prefs.blackPagesOn()) sb.append("\n;").append(U.script("black.js") ?: "")
        if (Prefs.adblock) {
            val data = AdBlock.scriptletData()
            if (data.isNotEmpty()) {
                sb.append("\n;").append(U.script("scriptlets.js") ?: "")
                sb.append("\n;if(window.__acScriptlets){var __acD=$data;__acD.allow=${U.jarr(Prefs.allow)};window.__acScriptlets(__acD);}")
            }
            sb.append("\n;window.__bcYT={skip:${Prefs.ytSkip},shorts:${Prefs.ytShorts}};")
            sb.append(U.script("youtube.js") ?: "")
            if (Prefs.spotifyAds) sb.append("\n;").append(U.script("spotify.js") ?: "")
            val css = AdBlock.genericCss()
            if (css.isNotEmpty()) {
                val allow = U.jarr(Prefs.allow)
                sb.append("\n;(function(){var h=location.hostname.replace(/^www\\./,'');var A=$allow;")
                sb.append("if(A.some(function(a){return h===a||h.slice(-a.length-1)==='.'+a;}))return;")
                // A style sheet that AndroidCraft serves: Chromium reads it once for every frame and
                // tab (a <style> with the same text was read again in each frame: slow pages). A site
                // whose rules (CSP) refuse it gets the text through suppaPage instead.
                sb.append("var l=document.createElement('link');l.rel='stylesheet';l.href='${AdBlock.CSS_URL}?v=${AdBlock.cssVersion()}';")
                sb.append("l.setAttribute('blocking','render');")
                sb.append("l.onerror=function(){l.remove();try{window.suppaPage.postMessage('{\"t\":\"adcss\"}');}catch(e){}};")
                sb.append("(document.head||document.documentElement).appendChild(l);})();")
            }
        }
        val webOnly = U.obj(
            "label" to I18n.t("Web only"),
            "on" to I18n.t("Web only is on: plain web results, without AI Overview and ads, for every search. Tap to turn it off"),
            "off" to I18n.t("Web only: plain web results, without AI Overview and ads. Tap to turn it on for every search"),
        )
        sb.append("\n;window.__acGoogle={webOnly:${Prefs.webOnly},accent:${U.jsStr(Prefs.accentColor())},text:$webOnly};")
        sb.append(U.script("google.js") ?: "")
        if (Prefs.flash) sb.append("\n;window.__bcFlashOn=true;").append(U.script("flash.js") ?: "")
        sb.append(userScripts())
        return sb.toString().also { cached = it }
    }

    /** The .js files in scripts/userscripts (files starting with "_" are ignored), with their // @match lines. */
    private fun userScripts(): String {
        val dir = File(U.scriptsDir(), "userscripts")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".js") && !f.name.startsWith("_") } ?: return ""
        val sb = StringBuilder()
        for (f in files.sortedBy { it.name }) {
            val code = try { f.readText() } catch (_: Exception) { continue }
            val matches = Regex("""//\s*@match\s+(\S+)""").findAll(code).map { m ->
                "^" + m.groupValues[1].split('*').joinToString(".*") { seg ->
                    seg.replace(Regex("[.?+^$()\\[\\]{}|/\\\\]")) { "\\" + it.value }
                } + "$"
            }.toList()
            sb.append("\n;(function(){var M=${U.jarr(matches)};")
            sb.append("if(M.length&&!M.some(function(r){return new RegExp(r).test(location.href);}))return;try{\n")
            sb.append(code)
            sb.append("\n}catch(e){console.error('AndroidCraft user script ${f.name}:',e);}})();")
        }
        return sb.toString()
    }

    /** A tap at (x, y) in the page's own pixels, like a finger. */
    private fun tap(v: WebView, x: Double, y: Double) {
        if (x.isNaN() || y.isNaN() || x < 0 || y < 0 || x > v.width || y > v.height) return
        val t0 = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(t0, t0, android.view.MotionEvent.ACTION_DOWN, x.toFloat(), y.toFloat(), 0)
        val up = android.view.MotionEvent.obtain(t0, t0 + 40, android.view.MotionEvent.ACTION_UP, x.toFloat(), y.toFloat(), 0)
        down.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        up.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        v.dispatchTouchEvent(down)
        U.later(40) {
            v.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
        }
    }

    fun attach(t: Tab, v: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            t.scripts.forEach { try { it.remove() } catch (_: Exception) { } }
            t.scripts.clear()
            try {
                t.scripts.add(WebViewCompat.addDocumentStartJavaScript(v, script(), setOf("*")))
            } catch (e: Exception) {
                U.log("document start script: $e")
            }
        }
        if (listening[v] == true || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        listening[v] = true
        WebViewCompat.addWebMessageListener(v, "suppaPage", setOf("*")) { view, msg, origin, isMain, reply ->
            val tab = Tabs.tabs.firstOrNull { it.view === view } ?: return@addWebMessageListener
            val m = try { JSONObject(msg.data ?: return@addWebMessageListener) } catch (_: Exception) { return@addWebMessageListener }
            val originStr = origin.toString().trimEnd('/')
            val host = origin.host ?: ""
            when (m.optString("t")) {
                // Translate page (translate.js, main frame only): its texts go to Google.
                "translate" -> if (isMain) Translate.onMessage(view, m)
                // Sound starts / stops (in the page or one of its frames).
                "media" -> tab.playing = m.optBoolean("playing")
                // Site notifications (page.js's window.Notification, main frame only).
                "notif_q", "notif_ask", "notif_show", "notif_close" -> if (isMain) Notify.onMessage(tab, m, originStr, reply)
                "hello" -> {
                    val pageHost = U.hostOf(tab.url)
                    if (Prefs.adblock && !Prefs.isAllowed(pageHost) && host.isNotEmpty()) {
                        val css = AdBlock.cosmeticCss(host)
                        if (css.isNotEmpty()) reply.postMessage(U.obj("t" to "css", "css" to css).toString())
                        val proc = AdBlock.proceduralFor(host)
                        if (proc.isNotEmpty()) reply.postMessage(U.obj("t" to "proc", "rules" to U.jarr(proc)).toString())
                    }
                    if (Prefs.savePasswords && !tab.incognito && originStr.startsWith("http")) {
                        val items = Passwords.forOrigin(originStr)
                        if (items.length() > 0) reply.postMessage(U.obj("t" to "pw_fill", "items" to items).toString())
                    }
                    if (isMain) Downloads.pageReady(tab, reply)
                }
                // The ad-hiding style sheet was refused by the site's rules (CSP): its text instead.
                "adcss" -> if (Prefs.adblock && !Prefs.isAllowed(U.hostOf(tab.url)) && host.isNotEmpty()) {
                    val css = AdBlock.genericCss()
                    if (css.isNotEmpty()) reply.postMessage(U.obj("t" to "css", "css" to css).toString())
                }
                "pw_submit" -> if (Prefs.savePasswords && !tab.incognito && originStr.startsWith("http")) {
                    Passwords.offerSave(originStr, view.url ?: originStr, m.optString("user"), m.optString("pass"))
                }
                "own_touch" -> if (isMain) Gestures.veto(m.optBoolean("pull"))
                // YouTube's Skip button ignores taps made by scripts: AndroidCraft taps it like a finger.
                "yt_skip" -> if (isMain && Prefs.adblock && Prefs.ytSkip && (host == "youtube.com" || host.endsWith(".youtube.com"))) tap(view, m.optDouble("x"), m.optDouble("y"))
                "web_only" -> if (isMain && host.contains("google.")) {
                    Prefs.webOnly = m.optBoolean("on")
                    Prefs.save()
                    invalidate()
                }
                // A form's "Fill in" button: the choice is made in AndroidCraft's own dialog.
                "af_open" -> if (Prefs.autofill && originStr.startsWith("http")) {
                    val kinds = m.optJSONArray("kinds")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                    Autofill.choose(kinds) { s -> try { reply.postMessage(s) } catch (_: Exception) { } }
                }
                "af_submit" -> if (Prefs.autofill && !tab.incognito && originStr.startsWith("http")) {
                    m.optJSONObject("data")?.let { Autofill.offerSave(m.optString("kind"), it) }
                }
                "reader" -> if (isMain) Reader.onMessage(tab, m)
                "blob_data" -> Downloads.blobData(m.optString("token"), m.optString("data"), m.optString("name"))
            }
        }
    }
}
