package com.postpole.dozelog.tiles

import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.TimerRepository
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.tile.TileModel
import com.postpole.dozelog.domain.tile.TileTap
import com.postpole.dozelog.domain.tile.tileModel
import com.postpole.dozelog.domain.timer.StartDecision
import com.postpole.dozelog.domain.timer.StopStep
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.timers.TimerNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** What the tile service should do after a tap. */
enum class TileOutcome { DONE, OPEN_PRO, OPEN_APP }

/**
 * The tiles' only logic. It calls the same [TimerRepository] commands as the in-app timer (so the same Room rows,
 * notification and process-death behaviour) and never starts a timer for a free user. Never throws except for cancellation.
 */
@Singleton
class TileController(
    private val proFlow: Flow<Boolean>,
    private val babyFlow: Flow<Baby?>,
    private val timers: TimerRepository,
    private val notifier: TimerNotifier,
    private val telemetry: Telemetry,
    private val clock: Clock,
) {
    @Inject constructor(
        billing: BillingRepository,
        babies: CurrentBabySource,
        timers: TimerRepository,
        notifier: TimerNotifier,
        telemetry: Telemetry,
        clock: Clock,
    ) : this(billing.isPro, babies.selection.map { it.current }, timers, notifier, telemetry, clock)

    private val mutex = Mutex()
    private val lastTap = HashMap<TimerKind, Long>()

    /** Live model for [kind]; re-emits on Pro, baby or timer changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun model(kind: TimerKind): Flow<TileModel> =
        combine(proFlow, babyFlow) { pro, baby -> pro to baby }.flatMapLatest { (pro, baby) ->
            if (baby == null) {
                flowOf(tileModel(kind, pro, null, emptyList()))
            } else {
                timers.observeRunning(baby.id).map { tileModel(kind, pro, baby, it) }
            }
        }

    suspend fun onClick(kind: TimerKind): TileOutcome = try {
        mutex.withLock { toggle(kind) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        report(e)
        TileOutcome.DONE
    }

    private suspend fun toggle(kind: TimerKind): TileOutcome {
        val pro = proFlow.first()
        val baby = babyFlow.first()
        val running = baby?.let { timers.running(it.id) }.orEmpty()
        if (pro && baby != null && !baby.deleted && !baby.archived) {
            // fall through to the toggle below
        } else {
            return when (tileModel(kind, pro, baby, running).tap) {
                TileTap.OPEN_PRO -> TileOutcome.OPEN_PRO
                else -> TileOutcome.OPEN_APP
            }
        }
        // A quick second tap must not stop the timer the first one just started.
        val now = clock.millis()
        val last = lastTap[kind]
        if (last != null && now - last in 0 until DEBOUNCE_MS) return TileOutcome.DONE
        lastTap[kind] = now

        val current = running.firstOrNull { it.kind == kind }
        if (current != null) {
            // A forgotten timer needs the end-time sheet; leave that to the app.
            if (TimerEngine.stopStep(current, now) != StopStep.SAVE_NOW) return TileOutcome.OPEN_APP
            timers.stop(current.id)
            notifier.cancel(current.id)
        } else {
            when (TimerEngine.startDecision(kind, running)) {
                StartDecision.Start ->
                    if (kind == TimerKind.SLEEP) timers.startSleep(baby.id) else timers.startBreast(baby.id, Side.LEFT)
                // A pump timer is running: replacing it needs the app's confirmation.
                is StartDecision.AskReplace -> return TileOutcome.OPEN_APP
                is StartDecision.AlreadyRunning -> Unit
            }
        }
        notifier.refresh()
        return TileOutcome.DONE
    }

    /** Sanitized non-fatal (class name and stack only); reporting itself never throws. */
    fun report(e: Throwable) {
        try {
            telemetry.recordNonFatal(e)
        } catch (_: Exception) {
            // Reporting must never be the thing that crashes.
        }
    }

    companion object {
        const val DEBOUNCE_MS = 1_000L
    }
}
