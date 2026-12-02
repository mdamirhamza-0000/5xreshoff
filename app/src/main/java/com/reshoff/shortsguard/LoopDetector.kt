package com.reshoff.shortsguard

/**
 * Pure, Android-free loop counter (easy to unit test).
 *
 * "Plays N times" == the video starts over N-1 times, so we lock after
 * (targetPlays - 1) progress wrap-arounds on the SAME video signature.
 *
 * Privacy: only an Int hash of on-screen text is kept, in memory only.
 */
class LoopDetector(
    private val targetPlays: Int = 5,
    private val fallbackMs: Long = 6 * 60_000L, // used only if no progress bar is readable
) {
    private var signature: Int? = null
    private var wraps = 0
    private var lastProgress: Float? = null
    private var sawProgress = false
    private var sameSince = 0L

    /** Returns true when the screen should be locked. */
    fun onSnapshot(sig: Int, progress: Float?, nowMs: Long): Boolean {
        if (sig != signature) {
            reset()
            signature = sig
            sameSince = nowMs
        }
        if (progress != null) {
            sawProgress = true
            val prev = lastProgress
            if (prev != null && prev >= END_ZONE && progress <= START_ZONE) wraps++
            lastProgress = progress
        }
        if (wraps >= targetPlays - 1) return true
        // Fallback: same video, no readable progress bar, nobody touched the phone.
        return !sawProgress && nowMs - sameSince >= fallbackMs
    }

    /** User tapped / scrolled -> they are awake, start over. */
    fun onUserInteraction() = reset()

    fun reset() {
        signature = null
        wraps = 0
        lastProgress = null
        sawProgress = false
        sameSince = 0L
    }

    private companion object {
        const val END_ZONE = 0.80f
        const val START_ZONE = 0.20f
    }
}
