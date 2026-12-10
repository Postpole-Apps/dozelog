package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ads.PromptHarness
import com.postpole.dozelog.data.DbEnv
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecondBabyHookTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var env: DbEnv
    private lateinit var prompts: PromptHarness

    @Before fun setUp() {
        env = DbEnv(tmp.newFolder())
        prompts = PromptHarness(tmp.newFolder())
    }

    @After fun tearDown() {
        prompts.close()
        env.close()
    }

    @Test fun oneToTwoCallsTheHookOnce() = runBlocking {
        val hooks = RecordingHooks()
        val h = BabiesHarness(env, hooks)
        h.addActive("a")
        h.controller.save(h.draft())
        assertEquals(listOf(1 to 2), hooks.countChanges.toList())
    }

    @Test fun oneToTwoQueuesTheSecondBabyPromptOnce() = runBlocking {
        val h = BabiesHarness(env, prompts.coordinator)
        h.addActive("a")
        h.controller.save(h.draft())
        assertEquals(listOf(ProTrigger.SECOND_BABY_ADDED), prompts.pending().map { it.trigger })
    }

    @Test fun twoToThreeOnProReportsTheChange() = runBlocking {
        val hooks = RecordingHooks()
        val h = BabiesHarness(env, hooks, pro = true)
        h.addActive("a", "b")
        h.controller.save(h.draft())
        assertEquals(listOf(2 to 3), hooks.countChanges.toList())
    }

    @Test fun twoToThreeOnProDoesNotFireSecondBabyAdded() = runBlocking {
        val h = BabiesHarness(env, prompts.coordinator, pro = true)
        h.addActive("a", "b")
        h.controller.save(h.draft())
        assertEquals(emptyList<ProTrigger>(), prompts.pending().map { it.trigger })
    }

    @Test fun archiveAndUnarchiveReportTheCountChange() = runBlocking {
        val hooks = RecordingHooks()
        val h = BabiesHarness(env, hooks)
        h.addActive("a", "b")
        h.controller.save(h.draft(id = "a", archived = true))
        h.controller.save(h.draft(id = "a", archived = false))
        h.controller.delete("b")
        assertEquals(listOf(2 to 1, 1 to 2, 2 to 1), hooks.countChanges.toList())
    }
}
