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

    @Test fun requestedOnTheFirstTimerStart_onApi33AndUp() {
        assertTrue(NotificationPermissionPolicy.shouldRequestOnTimerStart(api33, alreadyAsked = false, granted = false))
        assertTrue(NotificationPermissionPolicy.shouldRequestOnTimerStart(36, alreadyAsked = false, granted = false))
    }

    @Test fun notRequestedBelowApi33_whenAlreadyAsked_orWhenGranted() {
        assertFalse(NotificationPermissionPolicy.shouldRequestOnTimerStart(api32, alreadyAsked = false, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnTimerStart(api33, alreadyAsked = true, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequestOnTimerStart(api33, alreadyAsked = false, granted = true))
    }

    @Test fun askedOnlyOnce_acrossTimerStarts() = runBlocking {
        val settings = settings()
        var requests = 0
        repeat(3) {
            val asked = settings.notifPermissionAsked.first()
            if (NotificationPermissionPolicy.shouldRequestOnTimerStart(api33, asked, granted = false)) {
                requests++
                settings.setNotifPermissionAsked() // what the timer screen does before it launches the system dialog
            }
        }
        assertEquals(1, requests)
    }

    @Test fun neverAtLaunch_theFlagStartsFalse_andOnlyTheTimerScreenAsks() = runBlocking {
        assertFalse(settings().notifPermissionAsked.first())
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
