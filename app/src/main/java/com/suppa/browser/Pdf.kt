package com.suppa.browser

import android.net.Uri
import android.webkit.WebResourceResponse
import android.webkit.WebView
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * PDF files open in the tab (https://suppa.pdf/?src=...), drawn with PDF.js by
 * Mozilla (scripts/pdfjs, Apache-2.0), like BrowserCraft's viewer on Linux.
 * AndroidCraft downloads the file itself (with the site's cookies) and gives it
 * to the viewer as suppa.pdf/file/<id>; only ids the viewer page was given work.
 */
object Pdf {
    const val HOST = "suppa.pdf"
    private class Doc(val url: String, val ua: String, val incognito: Boolean)
    private val docs = ConcurrentHashMap<String, Doc>()

    private fun dir() = File(U.ctx.cacheDir, "pdf").also { it.mkdirs() }

    /** A link to a PDF (not a forced download): shown in the tab. */
    fun wants(url: String, cd: String?, mime: String?, name: String): Boolean {
        if (!url.startsWith("http")) return false
        if (cd != null && cd.trim().lowercase().startsWith("attachment")) return false
        val m = (mime ?: "").lowercase()
        return m == "application/pdf" || m == "application/x-pdf" || ((m.isEmpty() || m == "application/octet-stream") && name.lowercase().endsWith(".pdf"))
    }

    /** The PDF's own address, for a viewer page (null for any other page). */
    fun sourceOf(url: String): String? {
        if (!url.startsWith("https://$HOST/")) return null
        return try { Uri.parse(url).getQueryParameter("src")?.takeIf { it.startsWith("http") } } catch (_: Exception) { null }
    }

    fun open(view: WebView, url: String, name: String) {
        view.loadUrl("https://$HOST/?src=" + Uri.encode(url) + "&name=" + Uri.encode(name))
    }

    /** Requests of the viewer (called on WebView's network thread). */
    fun serve(uri: Uri, incognito: Boolean, page: (String) -> WebResourceResponse, file: (String) -> WebResourceResponse, notFound: () -> WebResourceResponse): WebResourceResponse {
        val path = (uri.path ?: "/").trimStart('/')
        if (path.isEmpty() || path == "index.html") {
            val src = uri.getQueryParameter("src") ?: ""
            if (!src.startsWith("http")) return notFound()
            val id = java.util.UUID.randomUUID().toString().replace("-", "")
            // (Only the last few viewers' files are kept: the list doesn't grow while AndroidCraft runs.)
            if (docs.size > 30) docs.keys.take(docs.size - 30).forEach { docs.remove(it) }
            docs[id] = Doc(src, Tabs.defaultUserAgent(), incognito)
            return page(id)
        }
        if (path.startsWith("pdfjs/")) return file(path)
        if (path.startsWith("file/")) {
            val id = path.removePrefix("file/")
            val d = docs[id] ?: return notFound()
            val f = fetch(id, d) ?: return WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            return WebResourceResponse("application/pdf", null, 200, "OK", mapOf("Cache-Control" to "no-store"), FileInputStream(f))
        }
        return notFound()
    }

    private fun fetch(id: String, d: Doc): File? {
        val f = File(dir(), "$id.pdf")
        if (f.isFile && f.length() > 0) return f
        // Old files of earlier PDFs go (the cache keeps the last few).
        dir().listFiles()?.sortedByDescending { it.lastModified() }?.drop(6)?.forEach { it.delete() }
        return try {
            var url = d.url
            var c: HttpURLConnection
            var hops = 0
            while (true) {
                c = URL(url).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 20000
                c.readTimeout = 60000
                c.setRequestProperty("User-Agent", d.ua)
                // (An incognito tab's PDF with its own cookies, never with your normal sign-ins.)
                // (This is a network thread: the list of tabs is not read here.)
                Tabs.cookies(d.incognito).getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                val code = c.responseCode
                if (code in 300..399 && hops++ < 8) {
                    url = URL(URL(url), c.getHeaderField("Location") ?: break).toString()
                    c.disconnect()
                    continue
                }
                break
            }
            if (c.responseCode != 200) { c.disconnect(); return null }
            val tmp = File(f.path + ".tmp")
            c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            c.disconnect()
            tmp.renameTo(f)
            f
        } catch (e: Exception) {
            U.log("pdf: $e")
            null
        }
    }

    /** The viewer's Save button: the file goes to Downloads. */
    fun save(t: Tab, src: String, name: String) {
        if (!src.startsWith("http")) return
        Downloads.start(t, src, Tabs.defaultUserAgent(), "attachment; filename=\"" + name.replace("\"", "") + "\"", "application/pdf")
    }
}
