package com.suppa.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Small helpers shared by everything (like util.rs on Windows). */
object U {
    lateinit var ctx: Context
    val main = Handler(Looper.getMainLooper())
    val io = Executors.newFixedThreadPool(3)
    val startedAt = System.currentTimeMillis()

    /** Settings, tabs, saved tabs, history... (private app storage). */
    fun dataDir(): File = ctx.filesDir

    /** The user's own scripts folder (files here override the built-in ones,
     *  like the scripts folder next to BrowserCraft.exe):
     *  Android/data/com.suppa.browser/files/scripts */
    private val scripts by lazy { File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "scripts") }
    fun scriptsDir(): File = scripts

    fun ui(f: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) f() else main.post(f)
    }

    fun later(ms: Long = 0, f: () -> Unit) {
        main.postDelayed(f, ms)
    }

    fun bg(f: () -> Unit) {
        io.execute { try { f() } catch (e: Throwable) { log("background error: $e") } }
    }

    private val logFile by lazy { File(dataDir(), "suppa.log") }
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    /** The log file is written on its own thread (never a disk write while you scroll). */
    private val logWriter = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun log(msg: String) {
        android.util.Log.i("AndroidCraft", msg)
        val at = System.currentTimeMillis()
        logWriter.execute {
            try {
                // Too long: the newer half stays.
                if (logFile.length() > 512 * 1024) logFile.writeText(logFile.readText().takeLast(256 * 1024).substringAfter('\n'))
                logFile.appendText("${stamp.format(Date(at))}  $msg\n")
            } catch (_: Exception) {
            }
        }
    }

    fun readLog(): String = try {
        // (What was logged just before is written first.)
        logWriter.submit {}.get(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        logFile.readText().takeLast(20000)
    } catch (_: Exception) { try { logFile.readText().takeLast(20000) } catch (_: Exception) { "" } }

    /** A file of the scripts folder: the user's copy if there is one, else the built-in one. */
    fun script(name: String): String? = scriptBytes(name)?.let { String(it, Charsets.UTF_8) }

    /** Small files, kept once read: AndroidCraft's pages ask for the same ones again and again. */
    private val kept = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()

    /** The scripts folder changed: its files are read again. */
    fun forgetScripts() = kept.clear()

    fun scriptBytes(name: String): ByteArray? {
        kept[name]?.let { return it }
        val own = File(scriptsDir(), name)
        val b = if (own.isFile) {
            try { own.readBytes() } catch (_: Exception) { null }
        } else {
            try { ctx.assets.open(name).use { it.readBytes() } } catch (_: Exception) { null }
        }
        if (b != null && b.size <= 256 * 1024) kept[name] = b
        return b
    }

    fun readText(f: File): String? = try { if (f.isFile) f.readText() else null } catch (_: Exception) { null }

    /** Written next to it first, then renamed: a crash never leaves half a file. */
    fun writeAtomic(f: File, text: String) {
        try {
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) {
                f.writeText(text)
                tmp.delete()
            }
        } catch (e: Exception) {
            log("could not write ${f.name}: $e")
        }
    }

    /**
     * The host of an address, in lower case ("" if it has none, like about:, data: or blob:).
     * Read straight from the text (no Uri object): it runs several times for every request
     * of every page.
     */
    fun hostOf(url: String): String {
        val colon = url.indexOf(':')
        if (colon <= 0 || !url.startsWith("//", colon + 1)) return ""
        for (k in 0 until colon) {
            val c = url[k]
            if (!(c.isLetterOrDigit() || c == '+' || c == '-' || c == '.')) return ""
        }
        val s = colon + 3
        var e = s
        while (e < url.length) {
            val c = url[e]
            if (c == '/' || c == '?' || c == '#') break
            e++
        }
        val at = url.lastIndexOf('@', e - 1)
        val a = if (at >= s) at + 1 else s
        var b = e
        if (a < b && url[a] == '[') {
            val close = url.indexOf(']', a)
            if (close in a until b) b = close + 1
        } else {
            val port = url.indexOf(':', a)
            if (port in a until b) b = port
        }
        if (a >= b) return ""
        var upper = false
        for (k in a until b) if (url[k] in 'A'..'Z') { upper = true; break }
        val h = url.substring(a, b)
        return if (upper) h.lowercase() else h
    }

    fun siteOf(url: String): String = hostOf(url).removePrefix("www.")

    fun jsStr(s: String): String = JSONObject.quote(s)

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?$")

    /** What was typed in the address bar -> an address (or a search). */
    fun normalizeInput(input: String, searchBase: String): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        val lower = t.lowercase()
        val schemes = listOf("http://", "https://", "file://", "about:", "chrome://", "view-source:", "data:", "javascript:", "intent:")
        if (schemes.any { lower.startsWith(it) }) return t
        if (lower.startsWith("localhost") || lower.startsWith("127.0.0.1")) return "http://$t"
        val first = t.split('/', '?', '#').first()
        // Only numbers: an IP address (a router's page: http), else a search ("3.14" is not a site).
        if (first.all { it.isDigit() || it == '.' || it == ':' }) {
            return if (IPV4.matches(first)) "http://$t" else "$searchBase?q=${enc(t)}"
        }
        val looksLikeHost = !t.contains(' ') && first.contains('.') && !first.startsWith('.') && !first.endsWith('.') &&
            first.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == ':' }
        if (looksLikeHost) return "https://$t"
        return "$searchBase?q=${enc(t)}"
    }

    fun jarr(list: Iterable<Any?>): JSONArray = JSONArray().apply { list.forEach { put(it) } }

    fun obj(vararg kv: Pair<String, Any?>): JSONObject = JSONObject().apply {
        for ((k, v) in kv) put(k, v ?: JSONObject.NULL)
    }

    fun dp(v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun density(): Float = ctx.resources.displayMetrics.density

    fun version(): String = BuildConfig.VERSION_NAME

    /** "1.2.3" > "1.2.0" */
    fun newer(a: String, b: String): Boolean {
        val pa = a.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val pb = b.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
