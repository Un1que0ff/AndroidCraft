package com.suppa.browser

import android.Manifest
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest

/**
 * A website asks for the camera, microphone or location: AndroidCraft asks you
 * once per site and remembers the answer (Settings -> Browsing -> Site permissions,
 * or ≡ -> This page -> Site info to change it), like BrowserCraft.
 */
object Perms {
    private fun key(origin: String, what: String) = origin.trimEnd('/') + "|" + what

    /**
     * The remembered answer: true = allow, false = block, null = ask. An incognito tab gets the
     * blocks, not the allows (like Chrome), and its own answers are never remembered.
     */
    private fun answer(origin: String, what: List<String>, incognito: Boolean): Boolean? {
        val a = what.map { Prefs.sitePerms[key(origin, it)] }
        return when {
            a.any { it == false } -> false
            a.all { it == true } && !incognito -> true
            else -> null
        }
    }

    private fun remember(origin: String, what: List<String>, allow: Boolean, incognito: Boolean) {
        if (incognito) return
        what.forEach { Prefs.sitePerms[key(origin, it)] = allow }
        Prefs.save()
    }

    /** The question's buttons: Allow, Block, Only this time (incognito: Allow, Block, both for this time only). */
    private fun buttons(incognito: Boolean) = if (incognito) listOf("Allow", "Block") else listOf("Allow", "Block", "Only this time")

    private fun note(incognito: Boolean) = if (incognito) "" else "AndroidCraft remembers your answer for this site."

    fun webRequest(req: PermissionRequest, incognito: Boolean) {
        val origin = req.origin.toString()
        val want = req.resources.filter {
            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE ||
                it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
        }
        if (want.isEmpty()) {
            req.deny()
            return
        }
        // Protected media (DRM video) only: allowed without asking, like Chrome.
        if (want.all { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }) {
            req.grant(want.toTypedArray())
            return
        }
        val names = want.mapNotNull {
            when (it) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "camera"
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "microphone"
                else -> null
            }
        }
        val grant = {
            val android = mutableListOf<String>()
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in want) android.add(Manifest.permission.CAMERA)
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in want) android.add(Manifest.permission.RECORD_AUDIO)
            MainActivity.act.requestPerms(android.toTypedArray()) { _ ->
                // Only what Android allowed (camera allowed, microphone not: the camera only).
                val ok = want.filter {
                    when (it) {
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> has(Manifest.permission.CAMERA)
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> has(Manifest.permission.RECORD_AUDIO)
                        else -> true
                    }
                }
                if (ok.any { it != PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }) req.grant(ok.toTypedArray()) else req.deny()
            }
        }
        when (answer(origin, names, incognito)) {
            true -> { grant(); return }
            false -> { req.deny(); return }
            null -> {}
        }
        Popup.dialog(
            I18n.f(
                when {
                    "camera" in names && "microphone" in names -> "{} wants to use your camera and microphone."
                    "camera" in names -> "{} wants to use your camera."
                    else -> "{} wants to use your microphone."
                },
                U.siteOf(origin),
            ),
            note(incognito), buttons(incognito), center = true,
        ) { i ->
            when (i) {
                0 -> { remember(origin, names, true, incognito); grant() }
                2 -> grant()
                1 -> { remember(origin, names, false, incognito); req.deny() }
                else -> req.deny()
            }
        }
    }

    fun location(origin: String, cb: GeolocationPermissions.Callback, incognito: Boolean) {
        val ask = {
            MainActivity.act.requestPerms(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) { ok ->
                cb.invoke(origin, ok, false)
            }
        }
        when (answer(origin, listOf("location"), incognito)) {
            true -> { ask(); return }
            false -> { cb.invoke(origin, false, false); return }
            null -> {}
        }
        Popup.dialog(
            I18n.f("{} wants to know your location.", U.siteOf(origin)),
            note(incognito), buttons(incognito), center = true,
        ) { i ->
            when (i) {
                0 -> { remember(origin, listOf("location"), true, incognito); ask() }
                2 -> ask()
                1 -> { remember(origin, listOf("location"), false, incognito); cb.invoke(origin, false, false) }
                else -> cb.invoke(origin, false, false)
            }
        }
    }

    fun has(p: String) = MainActivity.act.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
}
