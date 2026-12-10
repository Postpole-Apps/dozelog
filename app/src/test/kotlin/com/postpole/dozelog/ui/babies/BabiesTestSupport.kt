package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.ads.BabyPromptHooks
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Counts what the Babies screen tells the coordinator. Thread-safe. */
class RecordingHooks : BabyPromptHooks {
    val countChanges = CopyOnWriteArrayList<Pair<Int, Int>>()
    val hardGates = AtomicInteger()

    override suspend fun onBabyCountChanged(old: Int, new: Int) {
        countChanges += old to new
    }

    override suspend fun onHardGateShown() {
        hardGates.incrementAndGet()
    }
}

/** A controller over the in-memory database, with Pro switchable. */
class BabiesHarness(val env: DbEnv, hooks: BabyPromptHooks = RecordingHooks(), pro: Boolean = false) {
    val sink = RecordingSink()
    val hooks = hooks
    @Volatile var isPro = pro
    val controller = BabiesController(
        babies = env.babies,
        hooks = hooks,
        telemetry = GuardedTelemetry(sink, debug = true),
        isPro = { isPro },
        clock = env.clock,
        random = Random(7),
        defaultName = "Baby",
    )

    suspend fun addActive(vararg ids: String) = ids.forEach { env.babies.add(baby(it)) }

    suspend fun addArchived(id: String) = env.babies.add(baby(id, archived = true))

    fun draft(id: String? = null, archived: Boolean = false, name: String = "New") =
        BabyDraft(id = id, name = name, birthDate = null, colorTag = 0, archived = archived)

    fun limitEvents() = sink.events.filter { it.first == "free_limit_hit" }
}
