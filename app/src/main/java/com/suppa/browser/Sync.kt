package com.suppa.browser

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.CountDownLatch
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Passwords, addresses, cards, PayPal accounts and bookmarks (BrowserCraft's saved tabs)
 * shared with BrowserCraft on the PC through Dropbox or Google Drive (sync.rs; the file is
 * described in BrowserCraft's docs/sync-file.md). BrowserCraft keeps one file, Dropbox/Apps/BrowserCraft/
 * suppa-vault.json; on the phone it is opened through the Dropbox app (the system file
 * picker), and AndroidCraft reads and writes that same file: encrypted with your
 * passphrase (PBKDF2-SHA256, 310 000 rounds -> AES-256-GCM), so Dropbox and anyone
 * without the passphrase see only random bytes.
 *
 * Every entry has "id", "t" (changed, ms) and "del" (deleted). Changes are merged per
 * entry: the newer one wins, deletions are passed on. What changed on the phone since
 * the last sync is found by comparing with the copy kept from then (sync-vault.json; for the
 * bookmarks: saved-sync.json, BookmarkSync.kt). Lists AndroidCraft doesn't know (of a newer
 * BrowserCraft) stay in the file as they are.
 */
object Sync {
    private const val ROUNDS = 310_000
    private val KINDS = listOf("logins", "addresses", "cards", "paypal")
    private const val BOOKMARKS = "bookmarks"
    /** All the lists AndroidCraft syncs. */
    private val LISTS = KINDS + BOOKMARKS
    private val FIELDS = mapOf(
        "logins" to listOf("origin", "user", "password"),
        "addresses" to listOf("label", "name", "company", "street1", "street2", "city", "region", "zip", "country", "phone", "email"),
        "cards" to listOf("label", "name", "number", "exp"),
        "paypal" to listOf("email", "name"),
    )

    private fun confFile() = File(U.dataDir(), "sync.json")
    private fun baseFile() = File(U.dataDir(), "sync-vault.json")
    private fun bookmarkBaseFile() = File(U.dataDir(), "saved-sync.json")

    /** A restored backup: the next sync adds its bookmarks and passwords to the synced ones (as a first sync), instead of deleting on the other devices what the backup doesn't have. */
    fun forgetLastSync() {
        baseFile().delete()
        bookmarkBaseFile().delete()
    }

    private var conf: JSONObject? = null
    private fun conf(): JSONObject = conf ?: (try { JSONObject(U.readText(confFile()) ?: "{}") } catch (_: Exception) { JSONObject() }).also { conf = it }
    private fun saveConf() = U.writeAtomic(confFile(), conf().toString())

    fun enabled() = conf().optBoolean("on")
    private fun uri(): Uri? = conf().optString("uri").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
    private fun passphrase(): String? = conf().optString("pass").takeIf { it.isNotEmpty() }?.let { Passwords.decrypt(it) }?.takeIf { it.isNotEmpty() }

    // ---- state shown in Settings -------------------------------------------------------------

    @Volatile private var running = false
    /** Asked to sync while one was running: once more after it. */
    private var again = false
    private var status = ""
    private var ok = true
    private var last = 0L
    /** Changes AndroidCraft itself is putting in (from the file): not a reason to sync again. */
    private var applying = false
    private var keyCache: Pair<ByteArray, ByteArray>? = null

    private fun fileName(): String {
        val u = uri() ?: return ""
        return try {
            U.ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) { null } ?: (u.lastPathSegment ?: "").substringAfterLast('/')
    }

    private fun stateJson(): String = U.obj(
        "type" to "sync_state", "on" to enabled(), "file" to fileName(), "has_file" to (uri() != null),
        "has_pass" to (passphrase() != null), "status" to status, "ok" to ok, "running" to running,
        "ago" to (if (last == 0L) null else ((System.currentTimeMillis() - last) / 1000).let { sec ->
            if (sec < 60) I18n.t("just now") else I18n.f("{} min ago", Math.round(sec / 60.0))
        }),
    ).toString()

    private fun broadcast() {
        val s = stateJson()
        for (t in Tabs.tabs) {
            val v = t.view ?: continue
            if (t.url.contains("suppa.settings")) Bridge.send(v, s)
        }
    }

    // ---- Settings -> Passwords -> Sync with BrowserCraft ---------------------------------------

    fun onPage(view: WebView, v: JSONObject) {
        when (v.optString("op")) {
            "state" -> Bridge.send(view, stateJson())
            "on" -> {
                conf().put("on", v.optBoolean("value"))
                saveConf()
                broadcast()
                if (enabled()) syncNow()
            }
            "pick" -> MainActivity.act.openDocument(arrayOf("*/*")) { u -> if (u != null) useFile(u) }
            "create" -> MainActivity.act.createDocument("suppa-vault.json", "application/json") { u -> if (u != null) useFile(u) }
            "pass" -> {
                val p = v.optString("value")
                if (p.length < 8) {
                    Bridge.send(view, U.obj("type" to "pw_toast", "text" to I18n.t("Use at least 8 characters for the passphrase")).toString())
                    return
                }
                conf().put("pass", Passwords.encrypt(p))
                saveConf()
                keyCache = null
                broadcast()
                syncNow()
            }
            "now" -> syncNow()
        }
    }

    private fun useFile(u: Uri) {
        try {
            U.ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: Exception) { U.log("sync: no lasting access to the file ($e)") }
        conf().put("uri", u.toString())
        saveConf()
        broadcast()
        syncNow()
    }

    // ---- when to sync ----------------------------------------------------------------------------

    private val handler = Handler(Looper.getMainLooper())
    private val soon = Runnable { syncNow() }

    /** A password, address or card changed here: sync 3 s after the last change. */
    fun changed() {
        if (applying || !enabled()) return
        handler.removeCallbacks(soon)
        handler.postDelayed(soon, 3000)
    }

    /** AndroidCraft came to the front: what the PC wrote meanwhile (at most once a minute). */
    fun onResume() {
        if (enabled() && System.currentTimeMillis() - last > 60_000) syncNow()
    }

    /** A backup is being restored: no sync starts (one could write the last sync's state back after it was forgotten). */
    @Volatile private var frozen = false

    /** Before a restore (off the main thread): no more syncs, and the one running, if any, has ended. */
    fun freeze() {
        frozen = true
        val until = System.currentTimeMillis() + 30_000
        while (running && System.currentTimeMillis() < until) Thread.sleep(50)
    }

    fun syncNow() {
        if (!enabled() || frozen) return
        if (running) { again = true; return }
        val u = uri() ?: return finish(false, I18n.t("Choose the file to sync with"))
        val pass = passphrase() ?: return finish(false, I18n.t("Choose a passphrase to start syncing"))
        running = true
        broadcast()
        U.bg {
            val r = try { run(u, pass) } catch (e: Exception) { Result.failure(e) }
            U.ui { r.fold({ finish(true, it) }, { finish(false, it.message ?: it.toString()) }) }
        }
    }

    private fun finish(good: Boolean, msg: String) {
        if (!good) U.log("sync: $msg")
        running = false
        ok = good
        status = msg
        last = System.currentTimeMillis()
        broadcast()
        // Changed while it ran: those changes too.
        if (again) {
            again = false
            if (good) { handler.removeCallbacks(soon); handler.postDelayed(soon, 1000) }
        }
    }

    // ---- crypto (the same as BrowserCraft's) -------------------------------------------------

    private fun derive(pass: String, salt: ByteArray): ByteArray {
        keyCache?.let { (s, k) -> if (s.contentEquals(salt)) return k }
        // PBKDF2-HMAC-SHA256, one 32-byte block.
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(pass.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        for (i in 1 until ROUNDS) {
            u = mac.doFinal(u)
            for (j in out.indices) out[j] = (out[j].toInt() xor u[j].toInt()).toByte()
        }
        keyCache = salt to out
        return out
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray = try { Base64.decode(s, Base64.DEFAULT) } catch (_: Exception) { ByteArray(0) }

    private fun encrypt(pass: String, salt: ByteArray, plain: ByteArray): String {
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(derive(pass, salt), "AES"), GCMParameterSpec(128, nonce))
        val data = c.doFinal(plain) // ciphertext + tag, as BrowserCraft writes it
        return U.obj(
            "suppa" to "vault", "v" to 1, "kdf" to "pbkdf2-sha256", "rounds" to ROUNDS,
            "salt" to b64(salt), "nonce" to b64(nonce), "data" to b64(data),
        ).toString()
    }

    private fun decrypt(pass: String, text: String): Pair<ByteArray, JSONObject> {
        val damaged = I18n.t("The sync file is damaged")
        val v = try { JSONObject(text) } catch (_: Exception) { throw Exception(damaged) }
        val salt = unb64(v.optString("salt"))
        val nonce = unb64(v.optString("nonce"))
        val data = unb64(v.optString("data"))
        if (data.size < 16 || salt.isEmpty() || nonce.size != 12) throw Exception(damaged)
        val plain = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(derive(pass, salt), "AES"), GCMParameterSpec(128, nonce))
            c.doFinal(data)
        } catch (_: Exception) {
            throw Exception(I18n.t("Wrong passphrase: the sync file was made with another one"))
        }
        return salt to (try { JSONObject(String(plain, Charsets.UTF_8)) } catch (_: Exception) { throw Exception(damaged) })
    }

    // ---- the vault: lists of entries, as in the file ------------------------------------------

    private fun items(v: JSONObject, kind: String): List<JSONObject> =
        v.optJSONArray(kind)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("id").isNotEmpty() } } ?: emptyList()

    /** The lists, with [other]'s lists that AndroidCraft doesn't know (kept as they are). */
    private fun vault(lists: Map<String, List<JSONObject>>, other: JSONObject? = null) = JSONObject().apply {
        other?.keys()?.forEach { k -> if (k !in LISTS) put(k, other.get(k)) }
        for (k in LISTS) put(k, JSONArray(lists[k] ?: emptyList<JSONObject>()))
    }

    private fun del(o: JSONObject) = o.optBoolean("del")
    private fun t(o: JSONObject) = o.optLong("t")
    private fun same(a: JSONObject, b: JSONObject, kind: String) = FIELDS.getValue(kind).all { a.optString(it) == b.optString(it) }

    /** What AndroidCraft has now, as vault entries (ids, times and deletions from the last sync's copy). */
    private fun snapshot(base: JSONObject?, locals: Map<String, List<JSONObject>>): JSONObject {
        val now = System.currentTimeMillis()
        val out = mutableMapOf<String, List<JSONObject>>()
        for (kind in KINDS) {
            val old = base?.let { items(it, kind) }?.associateBy { it.optString("id") } ?: emptyMap()
            val list = mutableListOf<JSONObject>()
            val seen = HashSet<String>()
            for (cur in locals[kind].orEmpty()) {
                val id = cur.optString("id")
                if (!seen.add(id)) continue
                val prev = old[id]
                // Unknown fields (e.g. BrowserCraft's "generated") are kept.
                val o = if (prev != null && !del(prev)) JSONObject(prev.toString()) else JSONObject().put("id", id)
                for (f in FIELDS.getValue(kind)) o.put(f, cur.optString(f))
                when {
                    prev != null && !del(prev) && same(prev, o, kind) -> {}
                    // First sync: what is in the file wins over what the phone had.
                    base == null -> { o.put("t", 1L); o.put("del", false) }
                    else -> { o.put("t", now); o.put("del", false) }
                }
                list.add(o)
            }
            // Gone since the last sync: deleted here, passed on.
            for ((id, prev) in old) {
                if (id in seen) continue
                list.add(
                    if (del(prev)) prev
                    else if (kind == "logins") JSONObject(prev.toString()).put("del", true).put("password", "").put("t", now)
                    else JSONObject().put("id", id).put("del", true).put("t", now),
                )
            }
            out[kind] = list
        }
        return vault(out, base)
    }

    /** Newer entry wins, per id (BrowserCraft's merge). Unknown lists: as the file has them. */
    private fun merge(local: JSONObject, remote: JSONObject): JSONObject {
        val out = mutableMapOf<String, List<JSONObject>>()
        for (kind in LISTS) {
            val list = items(local, kind).toMutableList()
            // (an index: thousands of imported bookmarks)
            val at = HashMap<String, Int>()
            list.forEachIndexed { i, o -> at.putIfAbsent(o.optString("id"), i) }
            for (r in items(remote, kind)) {
                val i = at[r.optString("id")]
                if (i == null) { at[r.optString("id")] = list.size; list.add(r) } else if (t(r) > t(list[i])) list[i] = r
            }
            out[kind] = list
        }
        val other = JSONObject()
        for (v in listOf(local, remote)) v.keys().forEach { k -> if (k !in LISTS) other.put(k, v.get(k)) }
        return vault(out, other)
    }

    private fun stamp(v: JSONObject, kind: String) = items(v, kind).map { "${it.optString("id")}|${t(it)}|${del(it)}" }.sorted()

    // ---- AndroidCraft's own lists <-> vault entries ---------------------------------------------

    private fun local(kind: String, logins: List<Triple<String, String, String>>, af: List<JSONObject>): List<JSONObject> = when (kind) {
        "logins" -> logins.map { (origin, user, pass) ->
            U.obj("id" to "$origin\u0001$user", "origin" to origin, "user" to user, "password" to pass)
        }
        "addresses" -> af.map { a ->
            U.obj(
                "id" to a.optString("id"), "label" to a.optString("label"),
                "name" to listOf(a.optString("given"), a.optString("family")).filter { it.isNotBlank() }.joinToString(" ").trim(),
                "company" to a.optString("org"), "street1" to a.optString("line1"), "street2" to a.optString("line2"),
                "city" to a.optString("city"), "region" to a.optString("state"), "zip" to a.optString("zip"),
                "country" to a.optString("country"), "phone" to a.optString("tel"), "email" to a.optString("email"),
            )
        }
        "cards" -> af.map { c ->
            val m = c.optString("month")
            U.obj(
                "id" to c.optString("id"), "label" to c.optString("nick"), "name" to c.optString("name"),
                "number" to Autofill.digits(c.optString("number")),
                "exp" to if (m.isNotEmpty()) m.padStart(2, '0') + "/" + c.optString("year").takeLast(2) else "",
            )
        }
        else -> af.map { p ->
            U.obj("id" to p.optString("id"), "email" to p.optString("email"), "name" to p.optString("nick"))
        }
    }

    /** Puts the merged entries into AndroidCraft's own lists (only the kinds that changed). */
    private fun apply(merged: JSONObject, before: JSONObject, logins: List<Passwords.Entry>?) {
        applying = true
        try {
            for (kind in KINDS) {
                val live = items(merged, kind).filter { !del(it) }
                val was = items(before, kind).filter { !del(it) }
                val changed = live.size != was.size || live.any { m ->
                    val w = was.firstOrNull { it.optString("id") == m.optString("id") }
                    w == null || !same(w, m, kind)
                }
                if (!changed) continue
                when (kind) {
                    "logins" -> if (logins != null) Passwords.replaceFromSync(logins)
                    "addresses" -> Autofill.replaceFromSync("address", live.map { a ->
                        val name = a.optString("name").trim()
                        val sp = name.lastIndexOf(' ')
                        U.obj(
                            "id" to a.optString("id"), "label" to a.optString("label"),
                            "given" to (if (sp < 0) name else name.substring(0, sp).trim()), "family" to (if (sp < 0) "" else name.substring(sp + 1)),
                            "org" to a.optString("company"), "line1" to a.optString("street1"), "line2" to a.optString("street2"),
                            "city" to a.optString("city"), "state" to a.optString("region"), "zip" to a.optString("zip"),
                            "country" to a.optString("country"), "tel" to a.optString("phone"), "email" to a.optString("email"),
                        )
                    })
                    "cards" -> Autofill.replaceFromSync("card", live.map { c ->
                        val exp = c.optString("exp").split('/', '-').map { it.trim() }
                        val m = exp.getOrNull(0).orEmpty()
                        val y = exp.getOrNull(1).orEmpty().let { if (it.length == 2) "20$it" else it }
                        U.obj(
                            "id" to c.optString("id"), "nick" to c.optString("label"), "name" to c.optString("name"),
                            "number" to c.optString("number"), "month" to m, "year" to y,
                        )
                    })
                    "paypal" -> Autofill.replaceFromSync("paypal", live.map { p ->
                        U.obj("id" to p.optString("id"), "email" to p.optString("email"), "nick" to p.optString("name"))
                    })
                }
            }
        } finally {
            applying = false
        }
    }

    /** Runs [f] on the UI thread (where the lists live) and waits for it. */
    private fun <R> onUi(f: () -> R): R {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        var r: Result<R>? = null
        val done = CountDownLatch(1)
        handler.post { r = runCatching(f); done.countDown() }
        done.await()
        return r!!.getOrThrow()
    }

    private fun readBase(): JSONObject? {
        val enc = try { JSONObject(U.readText(baseFile()) ?: return null).optString("enc") } catch (_: Exception) { return null }
        return Passwords.decrypt(enc)?.let { try { JSONObject(it) } catch (_: Exception) { null } }
    }

    /** How the bookmarks were after the last sync (null: never synced on this phone). */
    private fun readBookmarkBase(): BookmarkBase? {
        val arr = try { JSONArray(U.readText(bookmarkBaseFile()) ?: return null) } catch (_: Exception) { return null }
        val out = HashMap<String, Pair<String, BookmarkSync.Item>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val it = BookmarkSync.fromObj(o) ?: continue
            out[it.key()] = id to it
        }
        return out
    }

    private fun writeBookmarkBase(items: List<Pair<String, BookmarkSync.Item>>) {
        val arr = JSONArray()
        for ((id, it) in items) arr.put(it.toObj(id, null))
        U.writeAtomic(bookmarkBaseFile(), arr.toString())
    }

    /** What the phone has, copied on the UI thread. */
    private class Lists(
        val pwVersion: Int, val afVersion: Int, val savedVersion: Int,
        val logins: List<Passwords.Entry>, val af: Map<String, List<JSONObject>>, val saved: List<BookmarkSync.Item>,
    )

    private fun run(u: Uri, pass: String): Result<String> {
        val cr = U.ctx.contentResolver
        // 1. What BrowserCraft (and other phones) wrote.
        val text = try {
            cr.openInputStream(u)?.use { it.readBytes() }?.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            return Result.failure(Exception(I18n.t("Could not open the sync file - is the Dropbox or Google Drive app installed and signed in?") + " ($e)"))
        }
        val (salt, remote) = if (text.isNullOrBlank()) ByteArray(16).also { SecureRandom().nextBytes(it) } to null else decrypt(pass, text)
        // 2. Merge with what the phone has. The lists are copied on the UI thread (where
        // they live); unlocking and locking the passwords happens here, off it (no lag).
        val base = readBase()
        // The bookmarks as they were after the last sync. None (their first sync on this phone,
        // or the copy of the last sync is gone): the phone's are added after the file's.
        val bookmarkBase = if (base == null) null else readBookmarkBase()
        var merged: JSONObject? = null
        var bookmarks: List<Pair<String, BookmarkSync.Item>> = emptyList()
        for (attempt in 1..3) {
            val cap = onUi {
                Lists(
                    Passwords.version, Autofill.version, Saved.version,
                    Passwords.rawForSync(), Autofill.KINDS.associateWith { Autofill.forSync(it) }, Saved.forSync(),
                )
            }
            val raw = cap.logins
            val af = cap.af
            val now = System.currentTimeMillis()
            val plain = raw.mapNotNull { e -> Passwords.decrypt(e.enc)?.let { Triple(e.realm, e.user, it) } }
            val locals = KINDS.associateWith { k ->
                local(k, plain, af[mapOf("addresses" to "address", "cards" to "card", "paypal" to "paypal")[k]].orEmpty())
            }
            val mine = snapshot(base, locals)
            // Bookmarks: what changed here since the last sync goes into the list from then.
            val bList = base?.let { items(it, BOOKMARKS) }.orEmpty().map { JSONObject(it.toString()) }.toMutableList()
            val fresh = BookmarkSync.push(bList, cap.saved, bookmarkBase, now)
            mine.put(BOOKMARKS, JSONArray(bList))
            val m = if (remote != null) merge(mine, remote) else mine
            // The bookmarks from the merged list (an item there twice keeps its newer entry...).
            val mList = items(m, BOOKMARKS).toMutableList()
            val rebuilt = BookmarkSync.pull(mList, remote?.let { items(it, BOOKMARKS) }, fresh, now)
            m.put(BOOKMARKS, JSONArray(mList))
            // The passwords to keep, locked again here: an unchanged one keeps its entry.
            val loginsChanged = stamp(m, "logins") != stamp(mine, "logins")
            val newLogins = if (!loginsChanged) null else {
                val old = raw.associateBy { it.realm + "\u0001" + it.user }
                val oldPlain = plain.associate { (r, u, p) -> (r + "\u0001" + u) to p }
                items(m, "logins").filter { !del(it) }.map { o ->
                    val key = o.optString("origin") + "\u0001" + o.optString("user")
                    val e = old[key]
                    if (e != null && oldPlain[key] == o.optString("password")) e
                    else Passwords.Entry(o.optString("origin"), e?.url ?: o.optString("origin"), o.optString("user"), Passwords.encrypt(o.optString("password")), System.currentTimeMillis())
                }
            }
            // Changed here meanwhile: start over with the new lists.
            val done = onUi {
                if (Passwords.version != cap.pwVersion || Autofill.version != cap.afVersion || Saved.version != cap.savedVersion) false
                else {
                    apply(m, mine, newLogins)
                    val shown = rebuilt.items.map { it.second.copy(pos = 0.0) }
                    if (shown != cap.saved) {
                        applying = true
                        try { Saved.replaceFromSync(shown) } finally { applying = false }
                    }
                    true
                }
            }
            if (done) { merged = m; bookmarks = rebuilt.items; break }
        }
        merged ?: return Result.failure(Exception(I18n.t("Could not sync: the lists kept changing - try again")))
        U.writeAtomic(baseFile(), U.obj("v" to 1, "enc" to Passwords.encrypt(merged.toString())).toString())
        writeBookmarkBase(bookmarks)
        // 3. Write the result back, if it differs from the file.
        if (remote == null || LISTS.any { stamp(merged, it) != stamp(remote, it) }) {
            val out = encrypt(pass, salt, merged.toString().toByteArray(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
            try {
                val os = try { cr.openOutputStream(u, "wt") } catch (_: Exception) { cr.openOutputStream(u, "w") }
                (os ?: throw Exception("no stream")).use { it.write(out) }
            } catch (e: Exception) {
                return Result.failure(Exception(I18n.t("Could not write the sync file") + " ($e)"))
            }
        }
        val count = { k: String -> items(merged, k).count { !del(it) } }
        val links = items(merged, BOOKMARKS).count { !del(it) && it.optString("kind") == "link" }
        return Result.success(
            I18n.t("Synced: %1 passwords, %2 addresses, %3 cards, %4 PayPal, %5 bookmarks")
                .replace("%1", "${count("logins")}").replace("%2", "${count("addresses")}")
                .replace("%3", "${count("cards")}").replace("%4", "${count("paypal")}").replace("%5", "$links"),
        )
    }
}
