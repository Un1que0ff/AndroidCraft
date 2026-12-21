package com.suppa.browser

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Process

/**
 * Restarts AndroidCraft (Update, Restore): runs in its own small process, ends
 * AndroidCraft's main process, then opens AndroidCraft again with the same tabs.
 */
class Restarter : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val pid = intent.getIntExtra("pid", 0)
        if (pid > 0) Process.killProcess(pid)
        // (A window made again in an old process: the link it was opened for comes along.)
        @Suppress("DEPRECATION")
        val next = intent.getParcelableExtra<Intent>("next")
        val main = (next ?: Intent(this, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        // A moment for the old process to be gone before the new one starts.
        window.decorView.postDelayed({
            startActivity(main)
            finish()
            Runtime.getRuntime().exit(0)
        }, 250)
    }
}
