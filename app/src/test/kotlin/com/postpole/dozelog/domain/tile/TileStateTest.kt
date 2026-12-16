package com.postpole.dozelog.domain.tile

import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class TileStateTest {
    private val b = baby("baby-1")
    private fun running(type: EntryType, babyId: String = "baby-1") =
        TimerSnapshot(logEntry("t-$type", babyId = babyId, type = type, endAt = null))

    @Test fun noBaby_opensTheApp() {
        assertEquals(TileModel(TileAppearance.INACTIVE, TileTap.OPEN_APP), tileModel(TimerKind.SLEEP, true, null, emptyList()))
    }

    @Test fun free_isUnavailable_andOpensPro_evenWithATimerRunning() {
        val m = tileModel(TimerKind.SLEEP, false, b, listOf(running(EntryType.SLEEP)))
        assertEquals(TileModel(TileAppearance.UNAVAILABLE, TileTap.OPEN_PRO), m)
        assertEquals(TileModel(TileAppearance.UNAVAILABLE, TileTap.OPEN_PRO), tileModel(TimerKind.BREAST, false, null, emptyList()))
    }

    @Test fun proIdle_isInactive_andToggles() {
        assertEquals(TileModel(TileAppearance.INACTIVE, TileTap.TOGGLE), tileModel(TimerKind.BREAST, true, b, emptyList()))
    }

    @Test fun proRunning_isActive_forItsOwnKindOnly() {
        val list = listOf(running(EntryType.SLEEP))
        assertEquals(TileAppearance.ACTIVE, tileModel(TimerKind.SLEEP, true, b, list).appearance)
        assertEquals(TileAppearance.INACTIVE, tileModel(TimerKind.BREAST, true, b, list).appearance)
    }

    @Test fun anotherBabysTimer_doesNotLightTheTile() {
        val list = listOf(running(EntryType.SLEEP, babyId = "baby-2"))
        assertEquals(TileAppearance.INACTIVE, tileModel(TimerKind.SLEEP, true, b, list).appearance)
    }

    @Test fun deletedOrArchivedBaby_opensTheApp() {
        val expected = TileModel(TileAppearance.INACTIVE, TileTap.OPEN_APP)
        assertEquals(expected, tileModel(TimerKind.SLEEP, true, baby("baby-1", deleted = true), emptyList()))
        assertEquals(expected, tileModel(TimerKind.SLEEP, true, baby("baby-1", archived = true), emptyList()))
    }
}
