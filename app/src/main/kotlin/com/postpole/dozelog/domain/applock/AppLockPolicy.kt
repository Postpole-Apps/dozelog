package com.postpole.dozelog.domain.applock

/**
 * When the optional app lock asks for the device screen lock again. Pure: the caller passes the times, taken
 * from one monotonic clock (`elapsedRealtime`), so a wall-clock change cannot hide the lock.
 */
object AppLockPolicy {
    /** The app locks when it comes back after being in the background for more than this. */
    const val RELOCK_AFTER_MS = 60_000L

    /**
     * True when the lock screen must show now.
     * - [enabled] false: never.
     * - [backgroundedAtMs] null: a cold start (nothing was ever backgrounded in this process), so lock.
     * - [nowMs] before [backgroundedAtMs]: the clock moved backwards (or the device restarted), so the time away
     *   is unknown and the app locks.
     * - Otherwise lock only when the time away is more than [RELOCK_AFTER_MS] (exactly one minute stays open).
     */
    fun shouldLock(enabled: Boolean, backgroundedAtMs: Long?, nowMs: Long): Boolean {
        if (!enabled) return false
        if (backgroundedAtMs == null) return true
        if (nowMs < backgroundedAtMs) return true
        return nowMs - backgroundedAtMs > RELOCK_AFTER_MS
    }
}
