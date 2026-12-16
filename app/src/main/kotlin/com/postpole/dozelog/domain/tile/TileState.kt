package com.postpole.dozelog.domain.tile

import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot

/** How a Quick Settings tile looks. */
enum class TileAppearance { UNAVAILABLE, INACTIVE, ACTIVE }

/** What a tap on the tile does. */
enum class TileTap { OPEN_PRO, OPEN_APP, TOGGLE }

/** Pure data: no Android types, and none of it goes to analytics. */
data class TileModel(val appearance: TileAppearance, val tap: TileTap)

/**
 * Maps the current data to a tile. [kind] is [TimerKind.SLEEP] for the Sleep tile and [TimerKind.BREAST] for the Feed tile.
 * Free: unavailable, tap opens Pro. No (or a deleted or archived) baby: inactive, tap opens the app.
 */
fun tileModel(kind: TimerKind, isPro: Boolean, baby: Baby?, running: List<TimerSnapshot>): TileModel {
    if (!isPro) return TileModel(TileAppearance.UNAVAILABLE, TileTap.OPEN_PRO)
    if (baby == null || baby.deleted || baby.archived) return TileModel(TileAppearance.INACTIVE, TileTap.OPEN_APP)
    val active = running.any { it.babyId == baby.id && it.kind == kind }
    return TileModel(if (active) TileAppearance.ACTIVE else TileAppearance.INACTIVE, TileTap.TOGGLE)
}
