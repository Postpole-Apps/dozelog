package com.postpole.dozelog.autobackup

import com.postpole.dozelog.data.DbEnv
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.backup.AutoBackupRetention
import com.postpole.dozelog.telemetry.GuardedTelemetry
import com.postpole.dozelog.telemetry.RecordingSink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AutoBackupRunnerTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var env: DbEnv
    private lateinit var settings: SettingsRepository
    private val folder = FakeFolder()
    private val sink = RecordingSink()
    private var exports = 0
    private var exportFails = false
    private val folderUri = "content://tree/primary%3ABackups"

    @Before fun setUp() {
        env = DbEnv(tmp.newFolder("db"))
        settings = SettingsRepository(env.settingsStore)
    }

    @After fun tearDown() = env.close()

    private fun runner() = AutoBackupRunner(
        settings,
        folder,
        BackupExporter { out ->
            if (exportFails) throw IllegalStateException("baby Ava note")
            exports++
            out.write("{}".toByteArray())
        },
        GuardedTelemetry(sink, debug = false),
        env.clock,
        ZoneOffset.UTC,
    )

    private fun today() = AutoBackupRetention.fileName(env.clock.instant().atZone(ZoneOffset.UTC).toLocalDate())

    private suspend fun configure() = settings.setAutoBackupFolder(folderUri)

    @Test fun successWritesTrimsAndRecordsTheTime() = runBlocking {
        configure()
        val old = (1..5).map { AutoBackupRetention.fileName(LocalDate.of(2000, 1, it)) }
        old.forEach { folder.files[it] = byteArrayOf(1) }
        folder.files["holiday.jpg"] = byteArrayOf(2)
        folder.files["dozelog-backup.json"] = byteArrayOf(3)

        assertEquals(AutoBackupResult.WROTE, runner().run())

        assertEquals("{}", String(folder.files.getValue(today())))
        assertEquals(old.takeLast(3).toSet() + today() + setOf("holiday.jpg", "dozelog-backup.json"), folder.files.keys)
        assertEquals(env.clock.millis(), settings.lastBackupAt.first())
        assertFalse(settings.autoBackupNeedsAttention.first())
        assertTrue(sink.nonFatals.isEmpty())
    }

    @Test fun aDuplicateRunOnTheSameDayOverwritesThatFile() = runBlocking {
        configure()
        runner().run()
        runner().run()
        assertEquals(listOf(today()), folder.files.keys.toList())
        assertEquals(2, exports)
    }

    @Test fun revokedPermissionEndsWithOneSanitizedReportAndNoThrow() = runBlocking {
        configure()
        folder.permissionGone = true
        assertEquals(AutoBackupResult.FAILED, runner().run())
        assertEquals(1, sink.nonFatals.size)
        assertTrue(settings.autoBackupNeedsAttention.first())
        assertNull(settings.lastBackupAt.first())
    }

    @Test fun writeFailureEndsWithOneSanitizedReportAndNoThrow() = runBlocking {
        configure()
        folder.failWrite = true
        folder.files["dozelog-backup-2000-01-01.json"] = byteArrayOf(1)
        assertEquals(AutoBackupResult.FAILED, runner().run())
        assertEquals(1, sink.nonFatals.size)
        assertFalse(sink.nonFatals.single().message.orEmpty().contains("storage"))
        assertTrue(settings.autoBackupNeedsAttention.first())
        assertNull(settings.lastBackupAt.first())
        assertTrue(folder.files.containsKey("dozelog-backup-2000-01-01.json"))
    }

    @Test fun exportFailureNeverLeaksTheMessage() = runBlocking {
        configure()
        exportFails = true
        assertEquals(AutoBackupResult.FAILED, runner().run())
        assertFalse(sink.nonFatals.single().message.orEmpty().contains("Ava"))
        assertEquals(0, folder.writes)
    }

    @Test fun aFailedTrimStillCountsAsABackup() = runBlocking {
        configure()
        folder.failList = true
        assertEquals(AutoBackupResult.WROTE, runner().run())
        assertNotNull(settings.lastBackupAt.first())
        assertFalse(settings.autoBackupNeedsAttention.first())
        assertEquals(1, sink.nonFatals.size)
    }

    @Test fun aLaterSuccessClearsTheAttentionFlag() = runBlocking {
        configure()
        folder.failWrite = true
        runner().run()
        folder.failWrite = false
        runner().run()
        assertFalse(settings.autoBackupNeedsAttention.first())
    }

    @Test fun noFolderMeansNothingHappens() = runBlocking {
        assertEquals(AutoBackupResult.SKIPPED, runner().run())
        assertEquals(0, folder.writes)
        assertTrue(sink.nonFatals.isEmpty())
    }
}
