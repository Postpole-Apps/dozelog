package com.postpole.dozelog.applock

import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AppLockViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settings: SettingsRepository
    private lateinit var controller: AppLockController

    private class FakeAuthenticator(var canAuth: Boolean = true, var succeeds: Boolean = true) : AppAuthenticator {
        var prompts = 0
        override fun canAuthenticate() = canAuth
        override suspend fun authenticate(): Boolean {
            prompts++
            return succeeds
        }
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "s.preferences_pb") }
        settings = SettingsRepository(store)
        controller = AppLockController(settings)
    }

    @After fun tearDown() {
        // Stop the ViewModels' coroutines first so none touches Dispatchers.Main while other tests set it.
        created.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
        scope.cancel()
    }

    private val created = mutableListOf<AppLockViewModel>()

    private fun vm(auth: AppAuthenticator) = AppLockViewModel(settings, controller, auth).also { created += it }

    private fun enabled() = runBlocking { settings.appLockEnabled.first() }

    /** Waits for the stored setting to reach [want]; the write runs on the DataStore's own dispatcher. */
    private fun awaitEnabled(want: Boolean): Boolean {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (enabled() != want && System.nanoTime() < deadline) {
            // The ViewModel resumes on the (paused) Robolectric main looper after the DataStore write.
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return enabled()
    }

    /** Waits for the gate to reach [want]. */
    private fun awaitGate(vm: AppLockViewModel, want: LockGate) = runBlocking {
        withTimeout(5_000) { vm.gate.first { it == want } }
    }

    /** The first gate after the setting has loaded. */
    private fun settledGate(vm: AppLockViewModel) = runBlocking {
        withTimeout(5_000) { vm.gate.first { it != LockGate.LOADING } }
    }

    @Test fun lockIsOffByDefaultAndTheAppIsOpen() {
        val vm = vm(FakeAuthenticator())
        assertFalse(enabled())
        assertEquals(LockGate.OPEN, settledGate(vm))
    }

    @Test fun successUnlocks() {
        runBlocking { settings.setAppLockEnabled(true) }
        val vm = vm(FakeAuthenticator(succeeds = true))
        assertEquals(LockGate.LOCKED, settledGate(vm))
        vm.unlock()
        awaitGate(vm, LockGate.OPEN)
    }

    @Test fun cancelStaysLockedAndCanBeRetried() {
        runBlocking { settings.setAppLockEnabled(true) }
        val auth = FakeAuthenticator(succeeds = false)
        val vm = vm(auth)
        vm.unlock()
        assertEquals(LockGate.LOCKED, settledGate(vm))
        auth.succeeds = true
        vm.unlock()
        assertEquals(2, auth.prompts)
        awaitGate(vm, LockGate.OPEN)
    }

    @Test fun backgroundingForOverAMinuteLocksAgain() {
        runBlocking { settings.setAppLockEnabled(true) }
        val vm = vm(FakeAuthenticator())
        vm.unlock()
        awaitGate(vm, LockGate.OPEN)
        vm.onBackgrounded(1_000L)
        vm.onForegrounded(1_000L + 30_000L)
        assertEquals(LockGate.OPEN, vm.gate.value)
        vm.onBackgrounded(100_000L)
        vm.onForegrounded(100_000L + 61_000L)
        awaitGate(vm, LockGate.LOCKED)
    }

    @Test fun noScreenLockKeepsTheSwitchOffAndSaysSo() {
        val auth = FakeAuthenticator(canAuth = false)
        val vm = vm(auth)
        vm.setEnabled(true)
        assertFalse(enabled())
        assertEquals(0, auth.prompts)
        assertEquals(AppLockEvent.NoScreenLock, runBlocking { withTimeout(5_000) { vm.events.first() } })
    }

    @Test fun enablingNeedsOneSuccessfulAuthentication() {
        val auth = FakeAuthenticator(succeeds = false)
        val vm = vm(auth)
        vm.setEnabled(true)
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(enabled())
        auth.succeeds = true
        vm.setEnabled(true)
        assertTrue(awaitEnabled(true))
        assertEquals(2, auth.prompts)
        // The person who just proved it is them is not locked out of the Settings screen.
        awaitGate(vm, LockGate.OPEN)
    }

    @Test fun turningOffNeedsASuccessfulAuthentication() {
        runBlocking { settings.setAppLockEnabled(true) }
        val auth = FakeAuthenticator(succeeds = false)
        val vm = vm(auth)
        vm.setEnabled(false)
        assertEquals(1, auth.prompts)
        // Cancelled or failed: the lock stays on, nothing was written.
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(enabled())
        auth.succeeds = true
        vm.setEnabled(false)
        assertFalse(awaitEnabled(false))
        assertEquals(2, auth.prompts)
    }

    @Test fun turningOffWithoutAScreenLockStillNeedsTheAuthenticationResult() {
        runBlocking { settings.setAppLockEnabled(true) }
        val auth = FakeAuthenticator(canAuth = false, succeeds = false)
        vm(auth).setEnabled(false)
        assertEquals(1, auth.prompts)
        Thread.sleep(100)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(enabled())
    }

    @Test fun returningPastTheTimeoutLocksAtOnceWithoutAnUnlockedFrame() {
        runBlocking { settings.setAppLockEnabled(true) }
        val vm = vm(FakeAuthenticator())
        vm.unlock()
        awaitGate(vm, LockGate.OPEN)
        vm.onBackgrounded(10_000L)
        // No waiting and no looper idling: the gate is already LOCKED when onStart returns.
        vm.onForegrounded(10_000L + 61_000L)
        assertEquals(LockGate.LOCKED, vm.gate.value)
    }

    @Test fun lockEnabledIsNullUntilLoadedThenFollowsTheSetting() {
        val vm = vm(FakeAuthenticator())
        runBlocking { withTimeout(5_000) { vm.lockEnabled.first { it == false } } }
        runBlocking { settings.setAppLockEnabled(true) }
        runBlocking { withTimeout(5_000) { vm.lockEnabled.first { it == true } } }
    }
}
