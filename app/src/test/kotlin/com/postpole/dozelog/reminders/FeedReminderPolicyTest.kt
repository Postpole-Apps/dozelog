package com.postpole.dozelog.reminders

import com.postpole.dozelog.domain.reminder.FeedReminderPolicy
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FeedReminderPolicyTest {
    private val hour = 60 * 60_000L
    private val now = 10 * hour

    @Test fun nextTimeIsTheLastFeedPlusTheInterval() {
        assertEquals(10 * hour + hour, FeedReminderPolicy.nextTriggerAt(true, 8 * hour, 180, now))
    }

    @Test fun noFeedMeansNoReminder() {
        assertNull(FeedReminderPolicy.nextTriggerAt(true, null, 180, now))
    }

    @Test fun disabledMeansNoReminder() {
        assertNull(FeedReminderPolicy.nextTriggerAt(false, 9 * hour, 180, now))
        assertTrue(FeedReminderPolicy.plan(false, true, 120, mapOf("a" to 9 * hour), now).isEmpty())
    }

    @Test fun anAlreadyPassedMomentIsNotScheduled() {
        assertNull(FeedReminderPolicy.nextTriggerAt(true, 1 * hour, 180, now))
        assertNull(FeedReminderPolicy.nextTriggerAt(true, 7 * hour, 180, 10 * hour))
    }

    @Test fun loggingANewFeedReplacesTheReminder() {
        val before = FeedReminderPolicy.plan(true, false, null, mapOf("a" to 8 * hour), now)
        val after = FeedReminderPolicy.plan(true, false, null, mapOf("a" to 9 * hour), now)
        assertEquals(11 * hour, before["a"])
        assertEquals(12 * hour, after["a"])
    }

    @Test fun deletingTheLatestFeedRecomputesFromThePreviousOneOrCancels() {
        val previousFeed = FeedReminderPolicy.plan(true, false, null, mapOf("a" to 8 * hour), now)
        assertEquals(11 * hour, previousFeed["a"])
        val noFeedLeft = FeedReminderPolicy.plan(true, false, null, mapOf("a" to null), now)
        assertFalse("a" in noFeedLeft)
    }

    @Test fun eachBabyHasItsOwnReminder() {
        val plan = FeedReminderPolicy.plan(true, false, null, mapOf("a" to 8 * hour, "b" to 9 * hour, "c" to null), now)
        assertEquals(mapOf("a" to 11 * hour, "b" to 12 * hour), plan)
    }

    @Test fun freeIsAlwaysThreeHours() {
        FeedReminderPolicy.PRO_INTERVALS_MIN.forEach { assertEquals(180, FeedReminderPolicy.intervalMinutes(false, it)) }
        assertEquals(180, FeedReminderPolicy.intervalMinutes(false, null))
    }

    @Test fun proChoosesFromTheSixIntervals() {
        assertEquals(listOf(90, 120, 150, 180, 210, 240), FeedReminderPolicy.PRO_INTERVALS_MIN)
        FeedReminderPolicy.PRO_INTERVALS_MIN.forEach { assertEquals(it, FeedReminderPolicy.intervalMinutes(true, it)) }
        assertEquals(180, FeedReminderPolicy.intervalMinutes(true, null))
        assertEquals(180, FeedReminderPolicy.intervalMinutes(true, 45))
    }

    @Test fun proIntervalIsUsedInThePlan() {
        assertEquals(8 * hour + 90 * 60_000L, FeedReminderPolicy.plan(true, true, 90, mapOf("a" to 8 * hour), 0)["a"])
    }

    @Test fun askingForPermissionOnlyOnAndroid13PlusWhenNotGranted() {
        assertTrue(NotificationPermissionPolicy.shouldRequest(33, denialCount = 0, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(33, denialCount = 0, granted = true))
        assertFalse(NotificationPermissionPolicy.shouldRequest(32, denialCount = 0, granted = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(33, denialCount = 2, granted = false))
    }

    /** The notification is built from a fixed string and takes no baby data (see FeedReminderScheduler.build). */
    @Test fun notificationTextIsGenericAndHasNoBabyData() {
        val strings = File("src/main/res/values/strings.xml").readText()
        val text = Regex("""<string name="feed_reminder_notification">([^<]*)</string>""").find(strings)!!.groupValues[1]
        assertEquals("Time to check on feeding", text)
        assertFalse("no format placeholders", text.contains("%"))
        val source = File("src/main/kotlin/com/postpole/dozelog/reminders/FeedReminderScheduler.kt").readText()
        val build = source.substringAfter("fun build(").substringBefore(".build()")
        assertTrue("build takes only a Context", source.contains("fun build(context: Context)"))
        assertFalse(build.contains("baby", ignoreCase = true))
        assertFalse(build.contains("ml", ignoreCase = false) && build.contains("amount", ignoreCase = true))
    }
}
