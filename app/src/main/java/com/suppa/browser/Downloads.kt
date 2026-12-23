package com.suppa.browser

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.URLUtil
import androidx.webkit.JavaScriptReplyProxy
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.WeakHashMap

/** Downloads (downloads.rs): Android's download manager, the download button, the Downloads page. */
object Downloads {
    class Dl(
        var id: Long, var name: String, var url: String, var uri: String, var t: Long, var state: String,
        var total: Long = -1, var got: Long = 0, var mime: String = "", var dm: Long = -1,
    )

    private val list = mutableListOf<Dl>()
    private var loaded = false
    private var nextLocal = -1L
    private val dm by lazy { U.ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager }
    private val proxies = WeakHashMap<Tab, JavaScriptReplyProxy>()
    private val pendingBlobs = mutableMapOf<String, String>()
    private val onDone = mutableMapOf<Long, (Uri?) -> Unit>()
    private fun file() = File(U.dataDir(), "downloads.json")

    private fun items(): MutableList<Dl> {
        if (!loaded) {
            loaded = true
            val arr = try { JSONArray(U.readText(file()) ?: "[]") } catch (_: Exception) { JSONArray() }
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(Dl(o.optLong("id"), o.optString("name"), o.optString("url"), o.optString("uri"), o.optLong("t"), o.optString("state"),
                    o.optLong("total", -1), o.optLong("got"), o.optString("mime"), o.optLong("dm", -1)))
            }
            nextLocal = minOf(-1L, (list.minOfOrNull { it.id } ?: 0L) - 1)
            if (list.any { it.state == "active" }) poll()
        }
        return list
    }

    private fun save() {
        val arr = JSONArray()
        items().take(300).forEach {
            arr.put(U.obj("id" to it.id, "name" to it.name, "url" to it.url, "uri" to it.uri, "t" to it.t, "state" to it.state,
                "total" to it.total, "got" to it.got, "mime" to it.mime, "dm" to it.dm))
        }
        U.writeAtomic(file(), arr.toString())
    }

    /** The page's script is ready: blob: downloads of this tab go through it. */
    fun pageReady(t: Tab, reply: JavaScriptReplyProxy) {
        proxies[t] = reply
    }

    fun start(t: Tab?, url: String, ua: String, cd: String?, mime: String?) {
        val name = URLUtil.guessFileName(url, cd, mime)
        // A PDF opens in the tab (PDF.js), unless the site says "download".
        val view = t?.view
        if (view != null && Pdf.wants(url, cd, mime, name)) {
            Pdf.open(view, url, name)
            return
        }
        when {
            url.startsWith("blob:") -> {
                val p = t?.let { proxies[it] }
                if (p == null) {
                    Popup.message("Download failed", "This page's file could not be saved.")
                    return
                }
                val token = java.util.UUID.randomUUID().toString()
                pendingBlobs[token] = name
                p.postMessage(U.obj("t" to "blob", "url" to url, "token" to token, "name" to name).toString())
            }
            url.startsWith("data:") -> saveData(url, name)
            url.startsWith("http") -> enqueue(url, name, ua, mime ?: "", t?.url ?: "", t)
            else -> Popup.message("Download failed", "AndroidCraft can't download this kind of address.")
        }
    }

    private fun enqueue(url: String, name: String, ua: String, mime: String, referer: String, t: Tab?) {
        try {
            val r = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            // (From an incognito tab: its own cookies, never your normal sign-ins.)
            Tabs.cookies(t).getCookie(url)?.let { r.addRequestHeader("Cookie", it) }
            if (ua.isNotEmpty()) r.addRequestHeader("User-Agent", ua)
            if (referer.startsWith("http")) r.addRequestHeader("Referer", referer)
            if (mime.isNotEmpty()) r.setMimeType(mime)
            val id = dm.enqueue(r)
            items().add(0, Dl(id, name, url, "", System.currentTimeMillis(), "active", mime = mime, dm = id))
            started()
        } catch (e: Exception) {
            U.log("download failed: $e")
            Popup.message("Download failed", e.message ?: "")
        }
    }

    /** AndroidCraft's own downloads (an update): to AndroidCraft's folder, then [done]. */
    fun internal(url: String, name: String, done: (Uri?) -> Unit) {
        val r = DownloadManager.Request(Uri.parse(url))
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(U.ctx, Environment.DIRECTORY_DOWNLOADS, name)
        val id = dm.enqueue(r)
        onDone[id] = done
        poll()
    }

    private fun started() {
        save()
        syncBar()
        refreshPages()
        Bar.post("{\"type\":\"dl_open\"}")
        poll()
    }

    private fun saveData(dataUrl: String, name0: String) {
        val comma = dataUrl.indexOf(',')
        if (comma < 0) return
        val meta = dataUrl.substring(5, comma)
        val mime = meta.substringBefore(';').ifEmpty { "application/octet-stream" }
        val payload = dataUrl.substring(comma + 1)
        val bytes = try {
            if (meta.endsWith(";base64")) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
        } catch (e: Exception) {
            U.log("data: download: $e")
            Popup.message("Download failed", "This page's file could not be read.")
            return
        }
        var name = name0
        if (!name.contains('.')) android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { name += ".$it" }
        saveBytes(name, mime, bytes, dataUrl.take(60))
    }

    fun blobData(token: String, data: String, name: String) {
        U.ui {
            val n = pendingBlobs.remove(token) ?: return@ui
            if (data.isEmpty()) Popup.message("Download failed", "This page's file could not be read.")
            else saveData(data, name.ifEmpty { n })
        }
    }

    /** A file made here (≡ -> Save page for offline) into Downloads. */
    fun saveFile(name: String, mime: String, bytes: ByteArray, url: String) = saveBytes(name, mime, bytes, url)

    private fun saveBytes(name: String, mime: String, bytes: ByteArray, url: String) {
        U.bg {
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val cr = U.ctx.contentResolver
            // (A file that could not be written shows as failed: it never just vanished without a word.)
            var uri: Uri? = null
            try {
                uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                uri?.let { u -> (cr.openOutputStream(u) ?: throw java.io.IOException("no output")).use { it.write(bytes) } }
            } catch (e: Exception) {
                U.log("saving a download: $e")
                uri?.let { u -> try { cr.delete(u, null, null) } catch (_: Exception) { } }
                uri = null
            }
            U.ui {
                items().add(0, Dl(nextLocal--, name, url, uri?.toString() ?: "", System.currentTimeMillis(), if (uri != null) "done" else "failed",
                    bytes.size.toLong(), bytes.size.toLong(), mime))
                started()
            }
        }
    }

    // ---- progress -----------------------------------------------------------------------

    private var polling = false

    private fun poll() {
        if (polling) return
        polling = true
        U.later(700) { tick() }
    }

    private fun tick() {
        polling = false
        val active = items().filter { it.state == "active" && it.dm >= 0 }
        val ids = active.map { it.dm } + onDone.keys
        if (ids.isEmpty()) return
        var changed = false
        try {
            dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { c ->
                val seen = mutableSetOf<Long>()
                while (c.moveToNext()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                    seen.add(id)
                    val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    onDone[id]?.let { cb ->
                        if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
                            onDone.remove(id)
                            cb(if (status == DownloadManager.STATUS_SUCCESSFUL) dm.getUriForDownloadedFile(id) else null)
                        }
                    }
                    val d = active.firstOrNull { it.dm == id } ?: continue
                    val state = when (status) {
                        DownloadManager.STATUS_SUCCESSFUL -> "done"
                        DownloadManager.STATUS_FAILED -> "failed"
                        else -> "active"
                    }
                    if (state != d.state || got != d.got || total != d.total) changed = true
                    d.state = state
                    d.got = got
                    d.total = total
                    if (state == "done") {
                        d.uri = dm.getUriForDownloadedFile(id)?.toString() ?: ""
                        // (What the server said it is: the right app opens it.)
                        if (d.mime.isEmpty() || d.mime == "application/octet-stream") dm.getMimeTypeForDownloadedFile(id)?.let { d.mime = it }
                    }
                }
                // Removed from Android's download list (e.g. cancelled in the notification).
                active.filter { it.dm !in seen }.forEach { it.state = "cancelled"; changed = true }
            }
        } catch (e: Exception) {
            U.log("download progress: $e")
        }
        if (changed) {
            save()
            refreshPages()
        }
        syncBar()
        if (items().any { it.state == "active" } || onDone.isNotEmpty()) poll()
    }

    /** The download button next to the address bar: shown or not, and how far the downloads are. */
    fun syncBar() {
        val act = items().filter { it.state == "active" }
        val total = act.sumOf { maxOf(0L, it.total) }
        val got = act.sumOf { it.got }
        val p = if (act.isNotEmpty() && act.all { it.total > 0 } && total > 0) got.toDouble() / total else -1.0
        Bar.post(U.obj("type" to "dl", "show" to Prefs.dlButton, "active" to act.size, "p" to p))
    }

    private fun size(b: Long): String = when {
        b < 0 -> "?"
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format("%.0f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format("%.1f MB", b / 1048576.0)
        else -> String.format("%.2f GB", b / 1073741824.0)
    }

    /** (In the interface language: the Downloads page shows it as it is.) */
    private fun status(d: Dl): String = when (d.state) {
        "active" -> if (d.total > 0) I18n.t("Downloading") + " ${d.got * 100 / d.total}% - " + I18n.f("{} of {}", size(d.got), size(d.total))
            else I18n.t("Downloading") + " - ${size(d.got)}"
        "done" -> I18n.t("Done") + " - ${size(d.total)}"
        "failed" -> I18n.t("Failed")
        else -> I18n.t("Cancelled")
    }

    /** The download button's list: how far it is, or how it ended. */
    private fun shortStatus(d: Dl): String = when (d.state) {
        "active" -> if (d.total > 0) "${d.got * 100 / d.total}%" else size(d.got)
        "done" -> I18n.t("Done")
        "failed" -> I18n.t("Failed")
        else -> I18n.t("Cancelled")
    }

    fun listJson(): String {
        val arr = JSONArray()
        for (d in items()) {
            arr.put(U.obj("id" to d.id, "name" to d.name, "url" to d.url, "path" to d.name, "t" to d.t, "state" to d.state,
                "status" to status(d), "exists" to (d.state == "done" && d.uri.isNotEmpty()), "total" to d.total, "got" to d.got,
                "can_pause" to false))
        }
        return U.obj("type" to "dl_list", "items" to arr).toString()
    }

    private fun refreshPages() {
        val json = listJson()
        Tabs.tabs.filter { U.hostOf(it.url) == "suppa.downloads" }.forEach { Bridge.send(it.view, json) }
    }

    /** A file name in two: the end (its extension and a few letters before it) always shows. */
    private fun nameParts(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.').takeIf { it > 0 && name.length - it <= 8 } ?: name.length
        val cut = (dot - 6).coerceAtLeast(0)
        return name.substring(0, cut) to name.substring(cut)
    }

    private fun mimeOf(d: Dl): String {
        val ext = d.name.substringAfterLast('.', "").lowercase()
        val guess = if (ext.isEmpty()) null else android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return d.mime.takeIf { it.isNotEmpty() && it != "application/octet-stream" } ?: guess ?: d.mime.ifEmpty { "application/octet-stream" }
    }

    private val iconCache = HashMap<String, String>()

    /** The icon of the app that opens the file (like BrowserCraft's file icons), "" if none. */
    private fun iconOf(d: Dl): String = iconCache.getOrPut(mimeOf(d)) {
        try {
            val pm = U.ctx.packageManager
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://downloads/file"), mimeOf(d))
            // No default app: Android's chooser answers ("android"); then the first app that can.
            val info = pm.resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.takeIf { it.activityInfo?.packageName != "android" }
                ?: pm.queryIntentActivities(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY).firstOrNull()
            info?.loadIcon(pm)?.let { dr ->
                val n = 64
                val b = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
                dr.setBounds(0, 0, n, n)
                dr.draw(android.graphics.Canvas(b))
                val out = java.io.ByteArrayOutputStream()
                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                b.recycle()
                "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun openFile(d: Dl) {
        // Deleted or moved since (in a file manager): said so, not "no app opens it".
        try {
            U.ctx.contentResolver.openFileDescriptor(Uri.parse(d.uri), "r")?.close()
        } catch (e: java.io.FileNotFoundException) {
            Popup.message(I18n.f("Can't open {}", d.name), "The file was moved or deleted.")
            return
        } catch (_: Exception) {
        }
        try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(d.uri), d.mime.ifEmpty { U.ctx.contentResolver.getType(Uri.parse(d.uri)) ?: "*/*" })
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            MainActivity.act.startActivity(i)
        } catch (e: Exception) {
            Popup.message(I18n.f("Can't open {}", d.name), "No app on this phone opens this kind of file.")
        }
    }

    private fun openFolder() {
        try {
            MainActivity.act.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    /** Buttons on the Downloads page. */
    fun op(op: String, id: Long) {
        val d = items().firstOrNull { it.id == id }
        when (op) {
            "open" -> d?.let { openFile(it) }
            "folder", "open_folder" -> openFolder()
            "cancel" -> d?.let { if (it.dm >= 0) dm.remove(it.dm); it.state = "cancelled" }
            "retry" -> d?.let { start(Tabs.activeTab(), it.url, Tabs.activeView()?.settings?.userAgentString ?: "", null, it.mime) }
            "remove" -> d?.let { items().remove(it) }
            "clear" -> items().removeAll { it.state != "active" }
        }
        save()
        refreshPages()
        syncBar()
    }

    /** The download button: the latest downloads. */
    fun menu(x: Float, y: Float) {
        val recent = items().take(8)
        val out = mutableListOf<Item>()
        if (recent.isEmpty()) out.add(Item(0, "No downloads yet").enabled(false))
        recent.forEach { d ->
            val (head, tail) = nameParts(d.name)
            val it = Item(1000 + items().indexOf(d).toLong(), head).tail(tail).key(shortStatus(d)).enabled(d.state == "done" || d.state == "active")
            val icon = iconOf(d)
            out.add(if (icon.isNotEmpty()) it.icon(icon) else it.glyph("page"))
        }
        out.add(Item.sep())
        out.add(Item(1, "All downloads"))
        // As wide as about two thirds of the screen, whatever the names (a long one ends in "...").
        Popup.show("downloads", out, x, y, middle = true, widthPart = 0.69f) { id ->
            val k = id?.toInt() ?: return@show
            if (k == 1) Commands.run("downloads") else items().getOrNull(k - 1000)?.let { if (it.state == "done") openFile(it) else Commands.run("downloads") }
        }
    }
}
