package com.postpole.dozelog.timers

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.io.File

/** The notifier, handlers and repositories over in-memory Room, with Robolectric's notification manager. */
class NotifEnv(dir: File, babyNames: List<String> = listOf("Zoe")) : AutoCloseable {
    val context: Context = ApplicationProvider.getApplicationContext()
    val env = DbEnv(dir)
    val sink = RecordingSink()
    private val telemetry = GuardedTelemetry(sink, debug = true)
    val guarded: com.postpole.dozelog.telemetry.Telemetry get() = telemetry
    val timers = env.timerRepo(telemetry)
    val notifier = TimerNotifier(context, timers, env.babies, telemetry, env.clock)
    val actions = TimerActionHandler(timers, notifier, env.babies)
    val restore = TimerRestoreHandler(notifier)
    val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)

    init {
        // Android 13+ posts only with the permission; the user has granted it.
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking {
            babyNames.forEachIndexed { i, name -> env.babies.add(baby("baby-${i + 1}").copy(name = name)) }
        }
    }

    fun posted(): List<Notification> = shadowOf(manager).allNotifications

    fun postedFor(entryId: String): Notification? = shadowOf(manager).getNotification(TimerNotifier.notificationId(entryId))

    fun clearAll() = manager.cancelAll()

    override fun close() = env.close()
}

fun Notification.title(): String? = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()

fun Notification.text(): String? = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()

fun Notification.actionTitles(): List<String> = actions.orEmpty().map { it.title.toString() }
