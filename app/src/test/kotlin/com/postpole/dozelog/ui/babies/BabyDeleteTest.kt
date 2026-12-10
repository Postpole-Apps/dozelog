package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BabyDeleteTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var env: DbEnv
    private lateinit var h: BabiesHarness

    @Before fun setUp() {
        env = DbEnv(tmp.newFolder())
        h = BabiesHarness(env)
    }

    @After fun tearDown() = env.close()

    @Test fun deleteIsEnabledOnlyWhenTheTypedNameMatches() {
        assertFalse(deleteConfirmed("Robin", ""))
        assertFalse(deleteConfirmed("Robin", "Rob"))
        assertFalse(deleteConfirmed("Robin", "Robins"))
        assertTrue(deleteConfirmed("Robin", "Robin"))
        assertTrue(deleteConfirmed("Robin", "  rOBIN  "))
        assertTrue(deleteConfirmed("Robin ", "robin"))
    }

    @Test fun softDeleteCascadesAndUndoRestoresEveryRow() = runBlocking {
        h.addActive("b1", "b2")
        env.db.logEntryDao().insert(logEntry("e1", babyId = "b1"))
        env.db.logEntryDao().insert(logEntry("e2", babyId = "b1", startAt = DAY))
        env.db.logEntryDao().insert(logEntry("other", babyId = "b2"))
        env.db.growthDao().insert(growth("g1", babyId = "b1"))

        assertTrue(h.controller.delete("b1"))

        assertEquals(listOf("b2"), env.babies.observeAll().first().map { it.id })
        assertTrue(env.db.babyDao().getById("b1")!!.deleted)
        assertTrue(env.db.logEntryDao().getById("e1")!!.deleted)
        assertTrue(env.db.logEntryDao().getById("e2")!!.deleted)
        assertTrue(env.db.growthDao().getById("g1")!!.deleted)
        assertFalse(env.db.logEntryDao().getById("other")!!.deleted)

        h.controller.undoDelete("b1")

        assertEquals(setOf("b1", "b2"), env.babies.observeAll().first().map { it.id }.toSet())
        assertFalse(env.db.logEntryDao().getById("e1")!!.deleted)
        assertFalse(env.db.logEntryDao().getById("e2")!!.deleted)
        assertFalse(env.db.growthDao().getById("g1")!!.deleted)
    }

    @Test fun deletingTheOnlyBabyIsAllowed() = runBlocking {
        h.addActive("only")
        assertTrue(h.controller.delete("only"))
        assertTrue(env.babies.observeAll().first().isEmpty())
    }

    @Test fun deletingAnUnknownBabyDoesNothing() = runBlocking {
        assertFalse(h.controller.delete("missing"))
    }
}
