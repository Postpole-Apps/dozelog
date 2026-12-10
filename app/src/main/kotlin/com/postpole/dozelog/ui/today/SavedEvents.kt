package com.postpole.dozelog.ui.today

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saves made on a screen that closes straight away (the timer screens). Today collects them, so it can
 * show "<type> saved" with Undo and arm its Pro rest point, exactly as for its own sheets.
 */
@Singleton
class SavedEvents @Inject constructor() {
    private val channel = Channel<TodayEvent.Saved>(Channel.BUFFERED)

    val events: Flow<TodayEvent.Saved> = channel.receiveAsFlow()

    fun post(event: TodayEvent.Saved) {
        channel.trySend(event)
    }
}
