package com.suppa.browser

import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.floor

/** How the bookmarks were after the last sync: key -> (entry id, item). */
typealias BookmarkBase = Map<String, Pair<String, BookmarkSync.Item>>

/**
 * Saved tabs (bookmarks) in the sync file next to the passwords (Sync.kt), the same way as
 * BrowserCraft does it (bookmark_sync.rs; the file is described in its docs/sync-file.md).
 *
 * Every link and folder is one entry of the file's "bookmarks" list, merged per entry like the
 * passwords: the newer "t" wins, and a deleted item stays as {"id", "del": true, "t"} so the
 * deletion is passed on. An entry:
 *   {"id": "...", "t": <changed, ms>, "kind": "link" | "folder", "title": "...",
 *    "url": "https://..." (links), "icon": "https://..." (links, may be empty),
 *    "folder": "<title of the folder the link is in>" ("" = not in a folder), "pos": 2.5}
 * Folders are never inside other folders and have a name; a link whose folder has no entry
 * is moved out of it. Items are shown in "pos" order (smallest first). An item is known by
 * what it is and where: a folder by its title, a link by its folder and address, so the same
 * bookmark saved on the phone and on the PC is one entry. New entries get that as their id
 * ("F\u0001<title>", "L\u0001<folder>\u0001<url>"); entries from other devices keep theirs.
 * Renaming a folder, or moving a link into another folder, is a deletion plus a new entry.
 *
 * What changed on the phone is found by comparing the bookmarks with how they were after the
 * last sync (saved-sync.json), never with the synced list: what other devices added since then
 * is not on the phone yet, and must not look like a deletion made here.
 */
object BookmarkSync {
    data class Item(
        val isFolder: Boolean,
        /** Links: the folder they are in ("" = none). Folders: "". */
        val folder: String,
        val title: String,
        val url: String,
        val icon: String,
        val pos: Double = 0.0,
    ) {
        /** What it is and where (also the id of an entry made here). */
        fun key() = if (isFolder) "F\u0001$title" else "L\u0001$folder\u0001$url"

        /** The folder it is shown in ("" = the top level). */
        fun parent() = if (isFolder) "" else folder

        fun toObj(id: String, t: Long?): JSONObject {
            val o = JSONObject().put("id", id)
            if (t != null) o.put("t", t)
            o.put("kind", if (isFolder) "folder" else "link").put("title", title)
            if (!isFolder) o.put("url", url).put("icon", icon).put("folder", folder)
            return o.put("pos", pos)
        }
    }

    fun link(folder: String, title: String, url: String, icon: String): Item {
        // Only web addresses as icons (no big data: images in the file).
        val ic = if (icon.startsWith("http") && icon.length <= 2048) icon else ""
        return Item(false, folder, title, url, ic)
    }

    fun folder(title: String) = Item(true, "", title, "", "")

    fun fromObj(o: JSONObject): Item? {
        val st = { k: String -> o.optString(k) }
        val it = when (o.optString("kind")) {
            // A folder without a name would be the top level itself.
            "folder" -> if (st("title").isNotEmpty()) folder(st("title")) else return null
            "link" -> if (st("url").isNotEmpty()) link(st("folder"), st("title"), st("url"), st("icon")) else return null
            else -> return null
        }
        val p = o.optDouble("pos")
        return it.copy(pos = if (p.isFinite()) p else 0.0)
    }

    private fun idOf(o: JSONObject) = o.optString("id")
    private fun timeOf(o: JSONObject) = o.optLong("t")
    private fun isDeleted(o: JSONObject) = o.optBoolean("del")

    private fun tombstone(id: String, now: Long) = JSONObject().put("id", id).put("del", true).put("t", now)

    /** Puts an entry into the list (replacing the one with its id). */
    fun upsert(list: MutableList<JSONObject>, o: JSONObject) {
        val i = list.indexOfFirst { idOf(it) == idOf(o) }
        if (i < 0) list.add(o) else list[i] = o
    }

    /**
     * Places (ascending) for the items of one folder, in their order: the longest run of items
     * still in the order they had keeps its old places, the others get new ones between their
     * neighbours. So moving one item changes only it.
     */
    fun place(old: List<Double?>): List<Double> {
        val n = old.size
        // Longest increasing run of old places (patience sorting).
        val idx = (0 until n).filter { old[it] != null }
        val v = { k: Int -> old[idx[k]]!! }
        val tails = ArrayList<Int>()
        val prev = IntArray(idx.size) { -1 }
        for (k in idx.indices) {
            var lo = 0
            var hi = tails.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (v(tails[mid]) < v(k)) lo = mid + 1 else hi = mid
            }
            if (lo > 0) prev[k] = tails[lo - 1]
            if (lo == tails.size) tails.add(k) else tails[lo] = k
        }
        val keep = BooleanArray(n)
        var k = tails.lastOrNull() ?: -1
        while (k != -1) {
            keep[idx[k]] = true
            k = prev[k]
        }
        val pos = DoubleArray(n)
        var low: Double? = null
        var i = 0
        while (i < n) {
            if (keep[i]) {
                pos[i] = old[i]!!
                low = pos[i]
                i++
                continue
            }
            val start = i
            while (i < n && !keep[i]) i++
            val high = if (i < n) old[i] else null
            val count = (i - start).toDouble()
            for (x in start until i) {
                val j = (x - start + 1).toDouble()
                val l = low
                pos[x] = when {
                    l != null && high != null -> l + (high - l) * j / (count + 1.0)
                    l != null -> floor(l) + j
                    high != null -> ceil(high) - (count + 1.0 - j)
                    else -> j
                }
            }
        }
        // After very many moves two places may no longer differ: new places for all.
        for (x in 1 until n) if (!(pos[x - 1] < pos[x])) return (1..n).map { it.toDouble() }
        return pos.toList()
    }

    /**
     * The phone's bookmarks (in order, each folder followed by its links) as entries (id, item
     * with its place). Items that were there at the last sync keep their id and, if still in the
     * same order, their place. The same item twice counts once.
     */
    fun entries(items: List<Item>, base: BookmarkBase): List<Pair<String, Item>> {
        val seen = HashSet<String>()
        val out = items.filter { seen.add(it.key()) }.map { (base[it.key()]?.first ?: it.key()) to it }.toMutableList()
        val parents = ArrayList<String>()
        val groups = HashMap<String, MutableList<Int>>()
        out.forEachIndexed { i, (_, it) ->
            groups.getOrPut(it.parent()) { parents.add(it.parent()); mutableListOf() }.add(i)
        }
        for (p in parents) {
            val ids = groups.getValue(p)
            val old = ids.map { base[out[it].second.key()]?.second?.pos }
            place(old).forEachIndexed { k, pos -> val i = ids[k]; out[i] = out[i].first to out[i].second.copy(pos = pos) }
        }
        return out
    }

    fun baseOf(entries: List<Pair<String, Item>>): BookmarkBase = entries.associate { (id, it) -> it.key() to (id to it) }

    /** What changed on the phone since the last sync: new or changed entries, and the ids of entries that are gone. */
    fun localChanges(cur: List<Pair<String, Item>>, base: BookmarkBase): Pair<List<Pair<String, Item>>, List<String>> {
        val keys = cur.map { it.second.key() }.toHashSet()
        val changed = cur.filter { (_, it) -> base[it.key()]?.second != it }
        val gone = base.filter { it.key !in keys }.map { it.value.first }.sorted()
        return changed to gone
    }

    /** Writes the phone's changes into the synced list. Returns true if anything changed. */
    fun applyLocal(list: MutableList<JSONObject>, changed: List<Pair<String, Item>>, gone: List<String>, now: Long): Boolean {
        // (an index: on a first sync every bookmark is new, and there may be thousands)
        val at = HashMap<String, Int>()
        list.forEachIndexed { i, o -> at.putIfAbsent(idOf(o), i) }
        val put = { o: JSONObject ->
            val i = at[idOf(o)]
            if (i == null) { at[idOf(o)] = list.size; list.add(o) } else list[i] = o
        }
        for ((id, it) in changed) put(it.toObj(id, now))
        for (id in gone) put(tombstone(id, now))
        return changed.isNotEmpty() || gone.isNotEmpty()
    }

    /**
     * The bookmarks from the synced list. [items]: in order, top-level items by place, each
     * folder followed by its links. [fixes]: entries to write back into the list: an item that
     * is there twice (from two devices) keeps its newer entry; a link whose folder was deleted
     * (on another device, while it was added here) moves out of the folder.
     */
    class Rebuilt(val items: List<Pair<String, Item>>, val fixes: List<JSONObject>)

    fun rebuild(list: List<JSONObject>, now: Long): Rebuilt {
        val fixes = ArrayList<JSONObject>()
        // One entry per item (key): the newest.
        val byKey = LinkedHashMap<String, Triple<String, Item, Long>>()
        for (o in list) {
            if (isDeleted(o)) continue
            val it = fromObj(o) ?: continue
            val id = idOf(o)
            val t = timeOf(o)
            if (id.isEmpty()) continue
            val old = byKey[it.key()]
            when {
                old != null && (old.third > t || (old.third == t && old.first >= id)) -> fixes.add(tombstone(id, now))
                old != null -> {
                    fixes.add(tombstone(old.first, now))
                    byKey[it.key()] = Triple(id, it, t)
                }
                else -> byKey[it.key()] = Triple(id, it, t)
            }
        }
        // Links in a folder that is gone: to the top level, after what is there.
        val folders = byKey.values.filter { it.second.isFolder }.map { it.second.title }.toHashSet()
        var topMax = floor(byKey.values.filter { it.second.parent().isEmpty() }.map { it.second.pos }.fold(0.0) { a, b -> maxOf(a, b) })
        val orphans = ArrayList<Triple<String, Item, Long>>()
        val keep = byKey.entries.iterator()
        while (keep.hasNext()) {
            val (id, it, t) = keep.next().value
            if (it.isFolder || it.folder.isEmpty() || it.folder in folders) continue
            orphans.add(Triple(id, it, t))
            keep.remove()
        }
        orphans.sortWith(compareBy<Triple<String, Item, Long>> { it.second.pos }.thenBy { it.first })
        for ((id, orphan, _) in orphans) {
            fixes.add(tombstone(id, now))
            topMax += 1.0
            val it = orphan.copy(folder = "", pos = topMax)
            if (byKey.containsKey(it.key())) continue // that address is at the top level already
            val newId = it.key()
            fixes.add(it.toObj(newId, now))
            byKey[it.key()] = Triple(newId, it, now)
        }
        // In order.
        val all = byKey.values.map { it.first to it.second }.sortedWith(compareBy<Pair<String, Item>> { it.second.pos }.thenBy { it.second.key() })
        val items = ArrayList<Pair<String, Item>>(all.size)
        for (e in all) {
            if (e.second.parent().isNotEmpty()) continue
            items.add(e)
            if (e.second.isFolder) items.addAll(all.filter { (_, l) -> !l.isFolder && l.folder == e.second.title })
        }
        return Rebuilt(items, fixes)
    }

    /**
     * A sync starts: what changed on the phone since the last sync ([base]; null: never synced
     * here) goes into [list], the synced list from then. Returns, on the first sync, the ids of
     * the phone's items (for [pull]), else null.
     */
    fun push(list: MutableList<JSONObject>, saved: List<Item>, base: BookmarkBase?, now: Long): Set<String>? {
        val b = base ?: emptyMap()
        val (changed, gone) = localChanges(entries(saved, b), b)
        applyLocal(list, changed, gone, now)
        return if (base == null) changed.map { it.first }.toSet() else null
    }

    /**
     * Merged with the file ([remote]: its list, null if there was no file): the bookmarks to show,
     * and their fixes put into [list]. [fresh]: from [push].
     */
    fun pull(list: MutableList<JSONObject>, remote: List<JSONObject>?, fresh: Set<String>?, now: Long): Rebuilt {
        if (fresh != null && remote != null) placeAfter(list, remote, fresh)
        val r = rebuild(list, now)
        r.fixes.forEach { upsert(list, it) }
        return r
    }

    /**
     * The phone's first sync into a file that has bookmarks of other devices already: the
     * phone's own items ([fresh] ids) go after those (instead of being mixed in between); an
     * item both had keeps its place.
     */
    fun placeAfter(list: MutableList<JSONObject>, remote: List<JSONObject>, fresh: Set<String>) {
        val parent = { o: JSONObject -> if (o.optString("kind") == "folder") "" else o.optString("folder") }
        val pos = { o: JSONObject -> o.optDouble("pos").let { if (it.isFinite()) it else 0.0 } }
        val live = remote.filter { !isDeleted(it) }
        val theirs = live.associate { idOf(it) to pos(it) }
        val max = HashMap<String, Double>()
        for (o in live) max[parent(o)] = maxOf(max[parent(o)] ?: -Double.MAX_VALUE, pos(o))
        val mine = ArrayList<Triple<String, Double, Int>>()
        list.forEachIndexed { i, o ->
            val id = idOf(o)
            if (isDeleted(o) || id !in fresh) return@forEachIndexed
            val p = theirs[id]
            if (p != null) o.put("pos", p) else mine.add(Triple(parent(o), pos(o), i))
        }
        mine.sortWith(compareBy<Triple<String, Double, Int>> { it.first }.thenBy { it.second })
        val next = HashMap<String, Double>()
        for ((p, _, i) in mine) {
            val m = max[p] ?: continue // nothing of theirs there
            val n = (next[p] ?: floor(m)) + 1.0
            next[p] = n
            list[i].put("pos", n)
        }
    }
}
