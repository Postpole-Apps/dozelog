package com.postpole.dozelog.ui.today

import android.net.Uri
import com.postpole.dozelog.data.BackupFileService
import com.postpole.dozelog.data.BackupRepository
import com.postpole.dozelog.data.BackupStreams
import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BackupNudgeViewModelTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private lateinit var scope: CoroutineScope
    private val uri: Uri = Uri.parse("content://example/backup.json")
    private var outputFails = false

    private val streams = object : BackupStreams {
        override fun openOutput(uri: Uri): OutputStream? = if (outputFails) null else ByteArrayOutputStream()
        override fun openInput(uri: Uri): InputStream? = ByteArrayInputStream(ByteArray(0))
        override fun discard(uri: Uri) = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        env = DbEnv(tmp.newFolder("db"))
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() {
        scope.cancel()
        env.close()
        Dispatchers.resetMain()
    }

    private fun days(n: Long) = TimeUnit.DAYS.toMillis(n)

    private fun viewModel(installedDaysAgo: Long = 100): BackupNudgeViewModel {
        val telemetry = GuardedTelemetry(RecordingSink(), debug = true)
        val repo = BackupRepository(
            env.db.backupDao(), env.db.babyDao(), env.db.logEntryDao(), env.db.breastSegmentDao(),
            env.db.growthDao(), env.transactor, settings,
        )
        val vm = BackupNudgeViewModel(
            BackupFileService(repo, streams, telemetry, settings, env.clock),
            settings, env.entries, env.timers, telemetry, env.clock,
            InstallTimeSource { env.clock.nowMs - days(installedDaysAgo) },
        )
        scope.launch { vm.visible.collect {} }
        return vm
    }

    private fun addEntries(count: Int) = runBlocking {
        env.babies.add(baby("baby-1"))
        repeat(count) { env.entries.insert(logEntry("e$it", startAt = T0 - it * 1_000L)) }
    }

    private suspend fun awaitVisible(vm: BackupNudgeViewModel, expected: Boolean) {
        withTimeout(5_000) { vm.visible.first { it == expected } }
    }

    @Test fun showsWhenEnoughEntriesAndNoBackup() = runBlocking {
        addEntries(20)
        awaitVisible(viewModel(), true)
    }

    @Test fun hiddenBelowTwentyEntries() = runBlocking {
        addEntries(19)
        val vm = viewModel()
        Thread.sleep(200)
        assertFalse(vm.visible.value)
    }

    @Test fun hiddenInTheFirstThreeDaysAfterInstall() = runBlocking {
        addEntries(25)
        val vm = viewModel(installedDaysAgo = 2)
        Thread.sleep(200)
        assertFalse(vm.visible.value)
    }

    @Test fun backUpNowRoutesToTheBackupFlow() = runBlocking {
        addEntries(20)
        val vm = viewModel()
        vm.onBackUpNow()
        assertEquals(BackupNudgeEvent.OpenBackupPicker, withTimeout(5_000) { vm.events.first() })
    }

    @Test fun successfulBackupRecordsTheTimeAndHidesTheCard() = runBlocking {
        addEntries(20)
        val vm = viewModel()
        awaitVisible(vm, true)

        vm.backUpTo(uri)

        awaitVisible(vm, false)
        assertEquals(env.clock.nowMs, settings.lastBackupAt.first())
    }

    @Test fun failedBackupKeepsTheCardAndRecordsNothing() = runBlocking {
        addEntries(20)
        outputFails = true
        val vm = viewModel()
        awaitVisible(vm, true)

        vm.backUpTo(uri)

        assertEquals(BackupNudgeEvent.BackupFailed, withTimeout(5_000) { vm.events.first() })
        assertTrue(vm.visible.value)
        assertEquals(null, settings.lastBackupAt.first())
    }

    @Test fun cancelledPickerChangesNothing() = runBlocking {
        addEntries(20)
        val vm = viewModel()
        awaitVisible(vm, true)
        vm.backUpTo(null)
        assertTrue(vm.visible.value)
        assertEquals(null, settings.lastBackupAt.first())
    }

    @Test fun notNowHidesTheCardAndStoresTheTime() = runBlocking {
        addEntries(20)
        val vm = viewModel()
        awaitVisible(vm, true)

        vm.onNotNow()

        awaitVisible(vm, false)
        assertEquals(env.clock.nowMs, settings.backupNudgeDismissedAt.first())
    }

    @Test fun cardComesBackFourteenDaysAfterNotNow() = runBlocking {
        addEntries(20)
        settings.dismissBackupNudge(env.clock.nowMs - days(15))
        awaitVisible(viewModel(), true)
    }

    @Test fun runningTimerHidesTheCard() = runBlocking {
        addEntries(20)
        val vm = viewModel()
        awaitVisible(vm, true)

        env.entries.insert(
            logEntry("running", type = com.postpole.dozelog.data.db.EntryType.SLEEP, startAt = T0, endAt = null),
        )

        awaitVisible(vm, false)
    }
}
