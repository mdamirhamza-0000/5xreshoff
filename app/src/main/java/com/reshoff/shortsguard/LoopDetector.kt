package com.reshoff.shortsguard

/**
 * Pure, Android-free loop counter (easy to unit test).
 *
 * Two independent triggers, whichever fires first:
 *  1. Progress bar wrapped (end -> start) targetPlays-1 times on the same video.
 *  2. Time fallback: the same video stayed on screen for [fallbackMs] with no touch.
 *     This works even when the app does not expose its progress bar to accessibility.
 *
 * Privacy: only Int hashes are kept, in memory only.
 */
class LoopDetector(private val targetPlays: Int = 5) {
    private var signature: Int? = null
    private var mismatches = 0
    var wraps = 0; private set
    var sawProgress = false; private set
    private var lastProgress: Float? = null
    private var sameSince = 0L
    private var lastNow = 0L

    val secondsOnSameVideo: Long get() = if (signature == null) 0 else (lastNow - sameSince) / 1000

    /** Returns true when the screen should be locked. */
    fun onSnapshot(sig: Int, progress: Float?, nowMs: Long, fallbackMs: Long): Boolean {
        lastNow = nowMs
        val current = signature
        if (current == null) {
            start(sig, nowMs)
        } else if (sig != current) {
            // Tolerate a few flapping reads (a caption or "x days ago" text changing).
            if (++mismatches >= MISMATCH_LIMIT) start(sig, nowMs)
        } else {
            mismatches = 0
        }

        if (progress != null) {
            sawProgress = true
            val prev = lastProgress
            if (prev != null && prev >= END_ZONE && progress <= START_ZONE) wraps++
            lastProgress = progress
        }
        if (wraps >= targetPlays - 1) return true
        return signature != null && nowMs - sameSince >= fallbackMs
    }

    /** User tapped / scrolled -> they are awake, start over. */
    fun onUserInteraction() = reset()

    fun reset() {
        signature = null
        mismatches = 0
        wraps = 0
        lastProgress = null
        sawProgress = false
        sameSince = 0L
    }

    private fun start(sig: Int, nowMs: Long) {
        reset()
        signature = sig
        sameSince = nowMs
    }

    private companion object {
        const val END_ZONE = 0.80f
        const val START_ZONE = 0.20f
        const val MISMATCH_LIMIT = 3
    }
}
