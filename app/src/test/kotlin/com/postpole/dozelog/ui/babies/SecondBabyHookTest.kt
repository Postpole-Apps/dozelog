package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.ads.ProTrigger
import com.postpole.dozelog.ads.PromptHarness
import com.postpole.dozelog.billing.Entitlements
import com.postpole.dozelog.data.baby
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecondBabyHookTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var prompts: PromptHarness
    private lateinit var hooks: FakeHooks
    private lateinit var h: BabyHarness

    @Before fun setUp() {
        prompts = PromptHarness(tmp.newFolder("prompts"))
        hooks = FakeHooks(CoordinatorHooks(prompts.coordinator))
        h = BabyHarness(tmp.newFolder("db"), hooks = hooks)
    }

    @After fun tearDown() {
        h.close()
        prompts.close()
    }

    private suspend fun secondBabyPending() = prompts.pending().count { it.trigger == ProTrigger.SECOND_BABY_ADDED }

    @Test
    fun goingFromOneToTwoActiveCallsTheHookOnceAndFiresSecondBabyAdded() = runBlocking {
        h.env.babies.add(baby("a"))

        h.manager.save(h.draft("Second"))

        assertEquals(listOf(1 to 2), hooks.countChanges.toList())
        assertEquals(1, secondBabyPending())
    }

    @Test
    fun goingFromTwoToThreeAsProDoesNotFireSecondBabyAdded() = runBlocking {
        h.pro = true
        prompts.entitlements.value = Entitlements(ownsPro = true)
        h.env.babies.add(baby("a"))
        h.env.babies.add(baby("b"))

        h.manager.save(h.draft("Third"))

        assertEquals(listOf(2 to 3), hooks.countChanges.toList())
        assertEquals(0, secondBabyPending())
        assertTrue(prompts.pending().isEmpty())
    }

    @Test
    fun editingWithoutChangingTheActiveCountCallsNoHook() = runBlocking {
        h.env.babies.add(baby("a"))

        h.manager.save(h.draft("Renamed", id = "a"))

        assertTrue(hooks.countChanges.isEmpty())
    }
}
