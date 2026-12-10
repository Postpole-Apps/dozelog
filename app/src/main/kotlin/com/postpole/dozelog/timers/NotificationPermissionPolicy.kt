package com.postpole.dozelog.timers

import android.os.Build
import com.postpole.dozelog.data.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * When to ask for `POST_NOTIFICATIONS` (Android 13+) and when to show the "notifications are off" card.
 * The permission is asked in context, the first time any timer starts, once ever; never at launch.
 */
@Singleton
class NotificationPermissionPolicy @Inject constructor(
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    /** Call when a timer starts. True means: launch the system request now. Marks it asked. */
    suspend fun shouldRequestOnTimerStart(granted: Boolean, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU || granted) return false
        if (settings.notifPermissionAsked.first()) return false
        settings.markNotifPermissionAsked()
        return true
    }

    /** The card shows while notifications are off, unless it was dismissed less than 30 days ago. */
    fun cardVisible(notificationsEnabled: Boolean): Flow<Boolean> =
        settings.notifCardDismissedAt.map { dismissedAt ->
            !notificationsEnabled && (dismissedAt == null || clock.millis() - dismissedAt >= DISMISS_MS)
        }

    suspend fun dismissCard() = settings.setNotifCardDismissedAt(clock.millis())

    companion object {
        const val DISMISS_MS = 30L * 24 * 60 * 60 * 1000
    }
}
