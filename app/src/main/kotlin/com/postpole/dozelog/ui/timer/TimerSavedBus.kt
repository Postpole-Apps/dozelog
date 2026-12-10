package com.postpole.dozelog.ui.timer

import com.postpole.dozelog.ui.today.TodayEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carries "a timer was saved" from the timer screen to Today, which shows the "<type> saved" snackbar with
 * Undo and then hands over to the Pro prompt at its rest point. Buffered, so the event waits for Today.
 */
@Singleton
class TimerSavedBus @Inject constructor() {
    private val channel = Channel<TodayEvent.Saved>(Channel.BUFFERED)

    val events: Flow<TodayEvent.Saved> = channel.receiveAsFlow()

    fun post(event: TodayEvent.Saved) {
        channel.trySend(event)
    }
}
