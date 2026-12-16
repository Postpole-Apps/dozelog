package com.postpole.dozelog.ui.timer

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The notification permission (Android 13+, API 33): asked in context on the first timer start, once, never at launch. */
@RunWith(RobolectricTestRunner::class)
class NotificationPermissionTest {
    @get:Rule val tmp = TemporaryFolder()
    private var env: DbEnv? = null

    @After fun tearDown() = env?.close() ?: Unit

    private val api33 = 33
    private val api32 = 32
    private val day = 24L * 60 * 60 * 1000

    @Test fun firstAsk_onApi33AndUp() {
        assertTrue(NotificationPermissionPolicy.shouldRequest(api33, denialCount = 0, granted = false))
        assertTrue(NotificationPermissionPolicy.shouldRequest(36, denialCount = 0, granted = false))
    }

    @Test fun oneDenial_stillAsksAgainInContext() {
        assertTrue(NotificationPermissionPolicy.shouldRequest(api33, denialCount = 1, granted = false))
    }

    @Test fun twoDenials_neverAsksAgain() {
        assertFalse(NotificationPermissionPolicy.shouldRequest(api33, denialCount = 2, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(api33, denialCount = 5, granted = false))
    }

    @Test fun granted_orBelowApi33_neverAsks() {
        assertFalse(NotificationPermissionPolicy.shouldRequest(api33, denialCount = 0, granted = true))
        assertFalse(NotificationPermissionPolicy.shouldRequest(api32, denialCount = 0, granted = false))
    }

    @Test fun denialsAreCounted_andStopTheAsking() = runBlocking {
        val settings = settings()
        var requests = 0
        repeat(4) {
            val denials = settings.notifDenialCount.first()
            if (NotificationPermissionPolicy.shouldRequest(api33, denials, granted = false)) {
                requests++
                settings.recordNotifDenied() // what the screens do when the system dialog is refused
            }
        }
        assertEquals(2, requests)
        assertEquals(2, settings.notifDenialCount.first())
    }

    @Test fun neverAtLaunch_theCountStartsAtZero_andOnlyTheTimerScreenAndSettingsAsk() = runBlocking {
        assertEquals(0, settings().notifDenialCount.first())
        // The request lives in the timer host and, on an explicit tap, the Settings feed reminder switch;
        // the launch path (Application, MainActivity, nav host) never asks.
        val main = File("src/main/kotlin/com/postpole/dozelog")
        val askers = main.walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.readText().lines().any { it.trim().let { l -> !l.startsWith("//") && !l.startsWith("*") && "POST_NOTIFICATIONS" in l && "launch" in l } } }
            .map { it.name }.toList()
        assertEquals(listOf("SettingsScreen.kt", "TimerHost.kt"), askers.sorted())
    }

    @Test fun denied_theTimerStillRuns_andTheCardShows() = runBlocking {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        e.babies.add(com.postpole.dozelog.data.baby())
        val entry = e.timers.startSleep("baby-1") // starting never depends on the permission
        assertTrue(e.timers.snapshot(entry.id) != null)
        assertTrue(NotificationPermissionPolicy.shouldShowDeniedCard(notificationsEnabled = false, dismissedAt = null, now = T0))
        assertFalse(NotificationPermissionPolicy.shouldShowDeniedCard(notificationsEnabled = true, dismissedAt = null, now = T0))
    }

    @Test fun dismissingTheCard_isRememberedFor30Days() = runBlocking {
        val settings = settings()
        assertNull(settings.notifDeniedDismissedAt.first())
        settings.dismissNotifDeniedCard(T0)

        val dismissedAt = settings.notifDeniedDismissedAt.first()
        assertEquals(T0, dismissedAt)
        fun shown(now: Long) = NotificationPermissionPolicy.shouldShowDeniedCard(false, dismissedAt, now)
        assertFalse(shown(T0))
        assertFalse(shown(T0 + 30 * day - 1)) // n-1
        assertTrue(shown(T0 + 30 * day)) // n
        assertTrue(shown(T0 + 30 * day + 1)) // n+1
    }

    @Test fun theDismissalSurvivesANewSettingsInstance() = runBlocking {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        SettingsRepository(e.settingsStore).dismissNotifDeniedCard(T0)
        assertEquals(T0, SettingsRepository(e.settingsStore).notifDeniedDismissedAt.first())
    }

    private fun settings(): SettingsRepository {
        val e = DbEnv(tmp.newFolder()).also { env = it }
        return SettingsRepository(e.settingsStore)
    }
}
