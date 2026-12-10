package com.postpole.dozelog.timers

import android.content.Context
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * What the two receivers need from Hilt. Kotlin cannot call `super.onReceive` on an `@AndroidEntryPoint`
 * receiver (the base method is abstract until Hilt's bytecode step), so the receivers read their
 * dependencies from the application component here instead.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TimerReceiverEntryPoint {
    fun actions(): TimerActions

    fun restore(): TimerRestore

    fun telemetry(): Telemetry

    companion object {
        fun from(context: Context): TimerReceiverEntryPoint =
            EntryPointAccessors.fromApplication(context.applicationContext, TimerReceiverEntryPoint::class.java)
    }
}
