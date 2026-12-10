package com.postpole.dozelog.ui.babies

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Records what the coordinator would have been told. */
class FakeHooks(private val delegate: BabyPromptHooks? = null) : BabyPromptHooks {
    val countChanges = CopyOnWriteArrayList<Pair<Int, Int>>()
    val hardGates = AtomicInteger()

    override suspend fun onBabyCountChanged(old: Int, new: Int) {
        countChanges += old to new
        delegate?.onBabyCountChanged(old, new)
    }

    override suspend fun onHardGateShown() {
        hardGates.incrementAndGet()
        delegate?.onHardGateShown()
    }
}

/** In-memory Room, a recording telemetry sink and a [BabyManager] over them. */
class BabyHarness(dir: File, @Volatile var pro: Boolean = false, hooks: FakeHooks = FakeHooks()) : AutoCloseable {
    val env = DbEnv(dir)
    val sink = RecordingSink()
    val hooks = hooks
    val manager = BabyManager(env.babies, { pro }, GuardedTelemetry(sink, debug = true), hooks, env.clock, Random(42))

    fun draft(name: String, id: String? = null, archived: Boolean = false) =
        BabyDraft(id = id, name = name, birthDate = null, colorTag = 0, archived = archived)

    suspend fun active() = env.babies.observeAll().first().filter { !it.archived }

    suspend fun archivedBabies() = env.babies.observeAll().first().filter { it.archived }

    fun limitEvents() = sink.events.filter { it.first == "free_limit_hit" }

    override fun close() = env.close()
}
