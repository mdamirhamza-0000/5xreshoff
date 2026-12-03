package com.reshoff.shortsguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Watches YouTube / Instagram / Facebook / Snapchat short-video screens.
 * Locks the screen if the same video loops 5 times (or stays on screen for the
 * configured number of seconds) with no user interaction.
 *
 * Detection runs on a 1-second timer, NOT only on accessibility events, because a
 * playing video produces almost no events.
 *
 * Reads only: view ids, on-screen text (hashed immediately), progress-bar value.
 * Nothing is logged or sent anywhere. A small status (numbers only) is written to
 * private preferences so the app screen can show what the service currently sees.
 */
class ShortsAccessibilityService : AccessibilityService() {

    private val detector = LoopDetector(targetPlays = 5)
    private val handler = Handler(Looper.getMainLooper())
    private var lastPackage: String? = null
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { poll() } catch (_: Exception) { /* never crash the service */ }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        handler.post(tick)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        running = false
        handler.removeCallbacksAndMessages(null)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> detector.onUserInteraction() // user is awake
        }
    }

    override fun onInterrupt() = detector.reset()

    private fun poll() {
        val root = rootInActiveWindow
        if (root == null) {
            detector.reset()
            saveStatus(null, false, false)
            return
        }
        try {
            val pkg = root.packageName?.toString()
            if (pkg != lastPackage) {
                detector.reset()
                lastPackage = pkg
            }
            if (pkg == null || pkg !in WATCHED) {
                saveStatus(pkg, false, false)
                return
            }

            val snap = scan(root)
            if (!snap.isShortScreen || snap.signature == null) {
                detector.reset()
                saveStatus(pkg, snap.isShortScreen, false)
                return
            }

            val fallbackMs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_FALLBACK_SEC, DEFAULT_FALLBACK_SEC) * 1000L
            val lock = detector.onSnapshot(snap.signature, snap.progress, SystemClock.elapsedRealtime(), fallbackMs)
            saveStatus(pkg, true, snap.progress != null)
            if (lock) {
                detector.reset()
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) // API 28+
            }
        } finally {
            if (Build.VERSION.SDK_INT < 33) root.recycle()
        }
    }

    private fun saveStatus(pkg: String?, shortScreen: Boolean, progressReadable: Boolean) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PKG, pkg ?: "")
            .putBoolean(KEY_SHORT, shortScreen)
            .putBoolean(KEY_PROGRESS, progressReadable)
            .putInt(KEY_WRAPS, detector.wraps)
            .putLong(KEY_SECONDS, detector.secondsOnSameVideo)
            .putLong(KEY_UPDATED, System.currentTimeMillis())
            .apply()
    }

    private class Snapshot(val signature: Int?, val progress: Float?, val isShortScreen: Boolean)

    private fun scan(root: AccessibilityNodeInfo): Snapshot {
        val texts = ArrayList<String>()
        var progress: Float? = null
        var isShort = false
        var visited = 0

        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (visited++ >= MAX_NODES || depth > MAX_DEPTH) return

            val id = node.viewIdResourceName?.lowercase()
            if (id != null && SHORT_ID_HINTS.any { id.contains(it) }) isShort = true

            val ri = node.rangeInfo
            if (ri != null && progress == null && ri.max > ri.min) {
                progress = ((ri.current - ri.min) / (ri.max - ri.min)).coerceIn(0f, 1f)
            }

            val t = (node.text ?: node.contentDescription)?.toString()
            if (t != null && t.length >= 4 && !VOLATILE.matches(t)) texts.add(t)

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
                if (Build.VERSION.SDK_INT < 33) child.recycle()
            }
        }
        walk(root, 0)

        // Only an Int hash survives; the raw text is dropped when this function returns.
        val sig = if (texts.isEmpty()) null else texts.joinToString("|").hashCode()
        return Snapshot(sig, progress, isShort)
    }

    companion object {
        const val PREFS = "status"
        const val KEY_PKG = "pkg"
        const val KEY_SHORT = "short"
        const val KEY_PROGRESS = "progress"
        const val KEY_WRAPS = "wraps"
        const val KEY_SECONDS = "seconds"
        const val KEY_UPDATED = "updated"
        const val KEY_FALLBACK_SEC = "fallback_sec"
        const val DEFAULT_FALLBACK_SEC = 120

        private const val POLL_MS = 1000L
        private const val MAX_NODES = 400
        private const val MAX_DEPTH = 30

        private val WATCHED = setOf(
            "com.google.android.youtube",
            "com.instagram.android",
            "com.facebook.katana",
            "com.snapchat.android",
        )

        // Resource-id fragments that appear on short-video screens (ids vary by app version).
        private val SHORT_ID_HINTS = listOf("reel", "shorts", "clips", "spotlight", "story_viewer")

        // Texts that change while the same video plays: like/comment counts ("1.2K"),
        // times ("0:15", "2 min"), and "x days ago".
        private val VOLATILE = Regex(
            "^[\\d.,:\\s]+([KkMmBb]|sec|secs|min|mins|hr|hrs|days?|ago)?.*$|.*\\bago\\b.*",
            RegexOption.IGNORE_CASE
        )
    }
}
