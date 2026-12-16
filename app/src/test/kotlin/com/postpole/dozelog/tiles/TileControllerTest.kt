package com.postpole.dozelog.tiles

import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.tile.TileAppearance
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.telemetry.SanitizedThrowable
import com.postpole.dozelog.timers.NotifEnv
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TileControllerTest {
    @get:Rule val tmp = TemporaryFolder()
    private var n: NotifEnv? = null
    private val pro = MutableStateFlow(true)

    @After fun tearDown() = n?.close() ?: Unit

    private fun controller(withBaby: Boolean = true): Pair<TileController, NotifEnv> {
        val e = NotifEnv(tmp.newFolder(), if (withBaby) listOf("Zoe") else emptyList()).also { n = it }
        val baby = MutableStateFlow<Baby?>(runBlockingFirst(e))
        return TileController(pro, baby, e.timers, e.notifier, e.guarded, e.env.clock) to e
    }

    private fun runBlockingFirst(e: NotifEnv): Baby? = runBlocking { e.env.babies.observeActive().first().firstOrNull() }

    private suspend fun rows(e: NotifEnv) = e.env.db.logEntryDao().runningAll().first()

    @Test fun tapStartsASleepTimer_thenStopsIt_withOneSavedEntry() = runBlocking {
        val (c, e) = controller()
        assertEquals(TileOutcome.DONE, c.onClick(TimerKind.SLEEP))
        assertEquals(1, e.timers.running("baby-1").size)

        e.env.clock.nowMs += 5 * MIN
        assertEquals(TileOutcome.DONE, c.onClick(TimerKind.SLEEP))
        assertTrue(e.timers.running("baby-1").isEmpty())
        assertEquals(1, e.sink.events.count { it.first == "entry_saved" })
        assertTrue(e.sink.nonFatals.isEmpty())
    }

    @Test fun feedTile_startsABreastTimer_likeTheApp() = runBlocking {
        val (c, e) = controller()
        c.onClick(TimerKind.BREAST)
        val running = e.timers.running("baby-1")
        assertEquals(listOf(TimerKind.BREAST), running.map { it.kind })
        assertEquals(1, running.single().segments.size)
        assertNotNull(e.postedFor(running.single().id))
    }

    @Test fun tappingTwiceQuickly_createsOneTimerAndOneEntry() = runBlocking {
        val (c, e) = controller()
        c.onClick(TimerKind.SLEEP)
        e.env.clock.nowMs += 200
        c.onClick(TimerKind.SLEEP)
        assertEquals(1, e.timers.running("baby-1").size)
        assertEquals(1, rows(e).size)
        assertTrue(e.sink.events.none { it.first == "entry_saved" })
    }

    @Test fun freeUser_neverStartsATimer_andIsSentToPro() = runBlocking {
        val (c, e) = controller()
        pro.value = false
        assertEquals(TileOutcome.OPEN_PRO, c.onClick(TimerKind.SLEEP))
        assertEquals(TileOutcome.OPEN_PRO, c.onClick(TimerKind.BREAST))
        assertTrue(rows(e).isEmpty())
        assertEquals(TileAppearance.UNAVAILABLE, c.model(TimerKind.SLEEP).first().appearance)
    }

    @Test fun noBaby_opensTheApp_andStartsNothing() = runBlocking {
        val (c, e) = controller(withBaby = false)
        assertEquals(TileOutcome.OPEN_APP, c.onClick(TimerKind.SLEEP))
        assertTrue(rows(e).isEmpty())
    }

    @Test fun aPumpTimerRunning_sendsTheFeedTileToTheApp() = runBlocking {
        val (c, e) = controller()
        e.timers.startPump("baby-1", com.postpole.dozelog.data.db.PumpMode.BOTH)
        assertEquals(TileOutcome.OPEN_APP, c.onClick(TimerKind.BREAST))
        assertEquals(1, rows(e).size)
    }

    @Test fun modelFollowsTheRunningTimer() = runBlocking {
        val (c, _) = controller()
        assertEquals(TileAppearance.INACTIVE, c.model(TimerKind.SLEEP).first().appearance)
        c.onClick(TimerKind.SLEEP)
        assertEquals(TileAppearance.ACTIVE, c.model(TimerKind.SLEEP).first().appearance)
    }

    @Test fun failures_areReportedWithoutFreeText_andDoNotThrow() = runBlocking {
        val (_, e) = controller()
        val secret = "Zoe 120 ml wet nappy at night"
        val failing = TileController(pro, kotlinx.coroutines.flow.flow { throw IllegalStateException(secret, RuntimeException(secret)) },
            e.timers, e.notifier, e.guarded, e.env.clock)
        assertEquals(TileOutcome.DONE, failing.onClick(TimerKind.SLEEP))

        val reported = e.sink.nonFatals.single()
        assertTrue(reported is SanitizedThrowable)
        assertFalse(reported.message.orEmpty().contains("Zoe"))
        assertEquals(IllegalStateException::class.java.name, reported.message)
        assertEquals(RuntimeException::class.java.name, reported.cause?.message)
    }
}
