package com.reshoff.shortsguard

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Watches YouTube / Instagram / Facebook / Snapchat short-video screens.
 * If the same video loops 5 times with no user interaction, locks the screen.
 *
 * Reads only: view ids, on-screen text (hashed immediately), progress-bar value.
 * Nothing is logged, stored or sent anywhere.
 */
class ShortsAccessibilityService : AccessibilityService() {

    private val detector = LoopDetector(targetPlays = 5)
    private var lastPackage: String? = null
    private var lastProcessedAt = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return

        // New app in front -> forget everything.
        if (pkg != lastPackage) {
            detector.reset()
            lastPackage = pkg
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                detector.onUserInteraction() // user is awake
                return
            }
        }

        // Throttle: progress bar updates fire many events per second.
        val now = SystemClock.elapsedRealtime()
        if (now - lastProcessedAt < MIN_INTERVAL_MS) return
        lastProcessedAt = now

        val root = rootInActiveWindow ?: return
        try {
            val snap = scan(root)
            if (!snap.isShortScreen || snap.signature == null) {
                detector.reset()
                return
            }
            if (detector.onSnapshot(snap.signature, snap.progress, now)) {
                detector.reset()
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) // API 28+
            }
        } finally {
            if (Build.VERSION.SDK_INT < 33) root.recycle()
        }
    }

    override fun onInterrupt() = detector.reset()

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
            if (t != null && t.length >= 4 && !COUNTER_LIKE.matches(t)) texts.add(t)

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

    private companion object {
        const val MIN_INTERVAL_MS = 400L
        const val MAX_NODES = 300
        const val MAX_DEPTH = 25

        // Resource-id fragments that appear on short-video screens. Ids change between
        // app versions: confirm on your device with Android Studio's Layout Inspector
        // or `adb shell uiautomator dump`, then adjust.
        val SHORT_ID_HINTS = listOf("reel", "shorts", "clips", "spotlight")

        // Likes/comment counts ("1.2K", "345", "2 M") change and would break the signature.
        val COUNTER_LIKE = Regex("^[\\d.,\\s]+[KkMmBb]?$")
    }
}
