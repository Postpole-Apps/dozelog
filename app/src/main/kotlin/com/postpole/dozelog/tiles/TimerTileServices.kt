package com.postpole.dozelog.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.postpole.dozelog.MainActivity
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.tile.TileAppearance
import com.postpole.dozelog.domain.tile.TileModel
import com.postpole.dozelog.domain.timer.TimerKind
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@EntryPoint
@InstallIn(SingletonComponent::class)
interface TileEntryPoint {
    fun tileController(): TileController
}

/**
 * Shared by the two tiles. State comes from [TileController] (which reads `TimerRepository`); a tap runs the same
 * timer commands as the app. Every callback catches errors and reports a sanitized non-fatal.
 */
abstract class TimerTileService(private val kind: TimerKind, private val labelRes: Int) : TileService() {
    private var scope: CoroutineScope? = null

    private fun controller(): TileController? = try {
        EntryPointAccessors.fromApplication(applicationContext, TileEntryPoint::class.java).tileController()
    } catch (_: Exception) {
        null
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            controller()?.report(e)
        }
    }

    override fun onStartListening() = safely {
        super.onStartListening()
        val controller = controller() ?: return@safely
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also { scope = it }
        s.launch {
            controller.model(kind)
                .distinctUntilChanged()
                .catch { if (it is CancellationException) throw it else controller.report(it) }
                .collect { render(it) }
        }
        Unit
    }

    override fun onStopListening() = safely {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onDestroy() = safely {
        scope?.cancel()
        scope = null
        super.onDestroy()
    }

    override fun onClick() = safely {
        super.onClick()
        val controller = controller() ?: return@safely
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                val outcome = withTimeout(CLICK_BOUND_MS) { controller.onClick(kind) }
                when (outcome) {
                    TileOutcome.DONE -> Unit
                    TileOutcome.OPEN_PRO -> openApp(pro = true)
                    TileOutcome.OPEN_APP -> openApp(pro = false)
                }
            } catch (e: CancellationException) {
                if (e is kotlinx.coroutines.TimeoutCancellationException) controller.report(e) else throw e
            } catch (e: Exception) {
                controller.report(e)
            }
        }
        Unit
    }

    private fun render(model: TileModel) = safely {
        val tile = qsTile ?: return@safely
        tile.label = getString(labelRes)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_timer)
        // An unavailable tile never receives clicks, so a free user's tile is drawn inactive with a "Pro" subtitle:
        // the tap still opens the Pro screen and can never start a timer.
        tile.state = when (model.appearance) {
            TileAppearance.ACTIVE -> Tile.STATE_ACTIVE
            TileAppearance.INACTIVE, TileAppearance.UNAVAILABLE -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (model.appearance) {
                TileAppearance.UNAVAILABLE -> getString(R.string.nav_pro)
                TileAppearance.ACTIVE -> getString(R.string.qs_tile_running)
                TileAppearance.INACTIVE -> null
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openApp(pro: Boolean) = safely {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(if (pro) MainActivity.EXTRA_OPEN_PRO else MainActivity.EXTRA_OPEN_TODAY, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pending)
        } else {
            startActivityAndCollapse(intent)
        }
    }

    private companion object {
        const val CLICK_BOUND_MS = 8_000L
    }
}

class SleepTileService : TimerTileService(TimerKind.SLEEP, R.string.qs_tile_sleep)

class FeedTileService : TimerTileService(TimerKind.BREAST, R.string.qs_tile_feed)
