package com.suppa.browser

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates (updater.rs): once a day AndroidCraft asks GitHub for the newest release
 * (only the version number is read). A release with AndroidCraft-<version>-android.apk
 * can be installed with one tap; Android asks to confirm the install.
 */
object Updater {
    private const val API = "https://api.github.com/repos/Un1que0ff/AndroidCraft/releases"
    private const val PAGE = "https://github.com/Un1que0ff/AndroidCraft/releases"
    private fun stampFile() = File(U.dataDir(), "update_check.txt")
    private fun lastRunFile() = File(U.dataDir(), "last_version.txt")

    private fun get(url: String): JSONObject? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "AndroidCraft/${U.version()}")
        val r = if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().use { it.readText() }) else null
        c.disconnect()
        r
    } catch (e: Exception) {
        U.log("update check: $e")
        null
    }

    /** Start: after an update, What's new; once a day, look for a newer version. */
    fun onStart() {
        val last = U.readText(lastRunFile())?.trim() ?: ""
        if (last.isNotEmpty() && last != U.version()) U.later(1500) { whatsNew(U.version()) }
        U.writeAtomic(lastRunFile(), U.version())
        if (!Prefs.autoUpdate) return
        val at = U.readText(stampFile())?.trim()?.toLongOrNull() ?: 0
        if (System.currentTimeMillis() - at > 86_400_000) U.later(8000) { check(manual = false) }
    }

    fun check(manual: Boolean) {
        U.bg {
            val rel = get("$API/latest")
            // (Offline at the time: asked again at the next start, not a day later.)
            if (rel != null) U.writeAtomic(stampFile(), System.currentTimeMillis().toString())
            U.ui {
                if (rel == null) {
                    if (manual) Popup.message("Check for updates", "Could not reach GitHub. Try again later.")
                    return@ui
                }
                val tag = rel.optString("tag_name").removePrefix("v")
                val apk = rel.optJSONArray("assets")?.let { a ->
                    (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") }
                }
                if (!U.newer(tag, U.version())) {
                    if (manual) Popup.message("AndroidCraft is up to date", I18n.f("You have the newest version, {}.", U.version()))
                    return@ui
                }
                pending = Release(tag, apk?.optString("browser_download_url") ?: "", apk?.optString("name") ?: "")
                Bar.updateAvailable = true
                Bar.postUpdate()
                val notes = rel.optString("body").take(1200)
                if (apk == null) {
                    Popup.dialog(I18n.f("AndroidCraft {} is available", tag), notes, listOf("Open the download page", "Later")) { i ->
                        if (i == 0) Tabs.newTab(PAGE)
                    }
                } else {
                    Popup.dialog(I18n.f("AndroidCraft {} is available", tag), notes, listOf("Update now", "Later")) { i ->
                        if (i == 0) installPending()
                    }
                }
            }
        }
    }

    class Release(val tag: String, val url: String, val name: String)

    /** A newer version found on GitHub (the Update button installs it). */
    var pending: Release? = null
        private set
    private var installing = false
    private var installingAt = 0L

    /** Update (≡ or the button): the new version found on GitHub. */
    fun installPending() {
        val r = pending ?: return
        if (r.url.isEmpty()) Tabs.newTab(PAGE) else install(r.url, r.name)
    }

    private fun install(url: String, name: String) {
        val act = MainActivity.act
        if (!act.packageManager.canRequestPackageInstalls()) {
            Popup.dialog(
                "Allow AndroidCraft to install its update",
                "Android asks once: turn on \"Allow from this source\" for AndroidCraft, then come back and tap Update again.",
                listOf("Open the setting", "Cancel"),
            ) { i ->
                if (i == 0) act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
            }
            return
        }
        // A download that never reported back (cancelled in the notification...): start again.
        if (installing && System.currentTimeMillis() - installingAt > 120_000) installing = false
        if (installing) {
            Popup.message("Downloading the update", "The update is already downloading. Android asks to install it when it is done.")
            return
        }
        installing = true
        installingAt = System.currentTimeMillis()
        Popup.message("Downloading the update", I18n.f("AndroidCraft downloads {} and then asks Android to install it.", name))
        try {
            // An older download of the same file would make Android save this one under another name.
            act.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)?.let { File(it, name).delete() }
            Downloads.internal(url, name) { uri ->
                if (uri == null) {
                    installing = false
                    Popup.message("Update failed", "The download did not finish. Try again later.")
                    return@internal
                }
                Tabs.saveSession()
                U.bg { installApk(uri) }
            }
        } catch (e: Exception) {
            installing = false
            U.log("update download: $e")
            Tabs.newTab(PAGE)
        }
    }

    private const val ACTION_INSTALLED = "com.suppa.browser.UPDATE_STATUS"
    private var receiver: android.content.BroadcastReceiver? = null

    /** Hands the downloaded APK to Android's installer (it asks you to confirm). */
    private fun installApk(uri: Uri) {
        val ctx = U.ctx
        try {
            val pi = ctx.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(ctx.packageName)
            val id = pi.createSession(params)
            pi.openSession(id).use { session ->
                ctx.contentResolver.openInputStream(uri)!!.use { input ->
                    session.openWrite("update.apk", 0, -1).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                U.ui { listen() }
                val intent = Intent(ACTION_INSTALLED).setPackage(ctx.packageName)
                val sender = android.app.PendingIntent.getBroadcast(
                    ctx, id, intent, android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(sender.intentSender)
            }
        } catch (e: Exception) {
            U.log("update install: $e")
            U.ui {
                installing = false
                Popup.dialog("Update failed", I18n.f("Android did not take the update ({}). You can download it from the releases page.", e.message ?: e.javaClass.simpleName),
                    listOf("Open the download page", "Cancel")) { if (it == 0) Tabs.newTab(PAGE) }
            }
        }
    }

    /** What Android's installer says: ask you to confirm, or the install failed. */
    private fun listen() {
        if (receiver != null) return
        val r = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, i: Intent) {
                val status = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999)
                when (status) {
                    android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        try { confirm?.let { MainActivity.act.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: Exception) { U.log("update confirm: $e") }
                    }
                    android.content.pm.PackageInstaller.STATUS_SUCCESS -> installing = false
                    else -> {
                        installing = false
                        val msg = i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                        U.log("update install status $status: $msg")
                        if (status != android.content.pm.PackageInstaller.STATUS_FAILURE_ABORTED) {
                            Popup.dialog("Update failed", (I18n.t("Android could not install the update.") + " " + msg).trim() +
                                if (status == android.content.pm.PackageInstaller.STATUS_FAILURE_CONFLICT || status == android.content.pm.PackageInstaller.STATUS_FAILURE_INCOMPATIBLE)
                                    "\n" + I18n.t("The update is signed with another key: back up (≡ -> Backup and import), uninstall AndroidCraft and install the new version from the releases page.") else "",
                                listOf("Open the download page", "Cancel")) { if (it == 0) Tabs.newTab(PAGE) }
                        }
                    }
                }
            }
        }
        U.ctx.registerReceiver(r, android.content.IntentFilter(ACTION_INSTALLED), android.content.Context.RECEIVER_NOT_EXPORTED)
        receiver = r
    }

    /** The release notes of [version] from GitHub. */
    fun whatsNew(version: String) {
        U.bg {
            val rel = get("$API/tags/v$version") ?: get("$API/tags/$version")
            U.ui {
                if (rel == null) Popup.message(I18n.f("What's new in AndroidCraft {}", version), "The release notes could not be loaded.\n$PAGE")
                else Popup.message(I18n.f("What's new in AndroidCraft {}", version), rel.optString("body").take(2000).ifEmpty { "No notes for this version." })
            }
        }
    }
}
