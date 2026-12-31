package com.postpole.dozelog.applock

import android.app.Activity
import android.os.Build
import android.view.WindowManager

/**
 * Keeps baby data out of the recents thumbnail. [lockEnabled] is null until the setting has loaded, which counts
 * as "on". While the lock is on, API 33+ turns the recents screenshot off and older versions keep FLAG_SECURE;
 * while locked or loading FLAG_SECURE is set on every version. With the lock off both are cleared.
 */
object AppLockWindow {
    fun secureFlag(lockEnabled: Boolean?, gate: LockGate, sdk: Int): Boolean =
        gate != LockGate.OPEN || (lockEnabled != false && sdk < Build.VERSION_CODES.TIRAMISU)

    fun recentsScreenshotEnabled(lockEnabled: Boolean?): Boolean = lockEnabled == false

    fun apply(activity: Activity, lockEnabled: Boolean?, gate: LockGate, sdk: Int = Build.VERSION.SDK_INT) {
        val window = activity.window
        if (secureFlag(lockEnabled, gate, sdk)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        // [sdk] only lets tests pick a branch; the real SDK check is what lint and the platform need.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && sdk >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(recentsScreenshotEnabled(lockEnabled))
        }
    }
}
