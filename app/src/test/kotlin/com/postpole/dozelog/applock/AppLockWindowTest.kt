package com.postpole.dozelog.applock

import android.app.Activity
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockWindowTest {
    private val api32 = 32
    private val api33 = 33

    private fun secure(activity: Activity) =
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private fun activity() = Robolectric.buildActivity(Activity::class.java).create().get()

    @Test fun lockOnKeepsFlagSecureOnOlderVersionsEvenWhileOpen() {
        assertTrue(AppLockWindow.secureFlag(true, LockGate.OPEN, api32))
        assertFalse(AppLockWindow.recentsScreenshotEnabled(true))
    }

    @Test fun lockOnTurnsTheRecentsScreenshotOffFromApi33() {
        assertFalse(AppLockWindow.recentsScreenshotEnabled(true))
        // Open: no flag needed, the recents API covers the thumbnail.
        assertFalse(AppLockWindow.secureFlag(true, LockGate.OPEN, api33))
    }

    @Test fun lockedOrLoadingIsAlwaysSecure() {
        for (sdk in listOf(api32, api33)) {
            assertTrue(AppLockWindow.secureFlag(true, LockGate.LOCKED, sdk))
            assertTrue(AppLockWindow.secureFlag(null, LockGate.LOADING, sdk))
        }
    }

    @Test fun whileTheSettingLoadsTheRecentsScreenshotStaysOff() {
        assertFalse(AppLockWindow.recentsScreenshotEnabled(null))
    }

    @Test fun lockOffClearsBoth() {
        for (sdk in listOf(api32, api33)) assertFalse(AppLockWindow.secureFlag(false, LockGate.OPEN, sdk))
        assertTrue(AppLockWindow.recentsScreenshotEnabled(false))
    }

    @Test fun applySetsAndClearsTheWindowFlag() {
        val a = activity()
        AppLockWindow.apply(a, lockEnabled = true, gate = LockGate.OPEN, sdk = api32)
        assertTrue(secure(a))
        AppLockWindow.apply(a, lockEnabled = false, gate = LockGate.OPEN, sdk = api32)
        assertFalse(secure(a))
        AppLockWindow.apply(a, lockEnabled = true, gate = LockGate.LOCKED, sdk = api33)
        assertTrue(secure(a))
        AppLockWindow.apply(a, lockEnabled = true, gate = LockGate.OPEN, sdk = api33)
        assertFalse(secure(a))
        assertEquals(false, AppLockWindow.recentsScreenshotEnabled(true))
    }
}
