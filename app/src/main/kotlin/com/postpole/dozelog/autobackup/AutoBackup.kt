package com.postpole.dozelog.autobackup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.BackupRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.domain.backup.AutoBackupRetention
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.reportQuietly
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.Clock
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** The existing backup export, as a seam so tests can fake it. */
fun interface BackupExporter {
    suspend fun export(out: OutputStream)
}

class RepositoryBackupExporter @Inject constructor(private val backup: BackupRepository) : BackupExporter {
    override suspend fun export(out: OutputStream) = backup.export(out)
}

/**
 * The chosen folder, reached only through the Storage Access Framework. Every method may throw (I/O, or
 * `SecurityException` when the permission is gone); callers report and carry on.
 */
interface BackupFolder {
    /** Display names of the files directly inside [folder]. */
    fun listNames(folder: Uri): List<String>

    /** Writes [name] in [folder], replacing a file with that name. A failed write removes the partial file. */
    fun write(folder: Uri, name: String, block: (OutputStream) -> Unit)

    /** Deletes the file called [name] in [folder]. */
    fun delete(folder: Uri, name: String)
}

class SafBackupFolder @Inject constructor(
    @ApplicationContext private val context: Context,
) : BackupFolder {
    private val resolver get() = context.contentResolver

    private data class Child(val documentId: String, val name: String)

    private fun requireWritable(folder: Uri) {
        val granted = resolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
        if (!granted) throw SecurityException("Folder permission is gone")
    }

    private fun children(folder: Uri): List<Child> {
        requireWritable(folder)
        val parent = DocumentsContract.getTreeDocumentId(folder)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(folder, parent)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val found = mutableListOf<Child>()
        val cursor = resolver.query(uri, columns, null, null, null) ?: throw java.io.IOException("Folder unreadable")
        cursor.use {
            while (it.moveToNext()) found += Child(it.getString(0), it.getString(1) ?: "")
        }
        return found
    }

    override fun listNames(folder: Uri): List<String> = children(folder).map { it.name }

    override fun write(folder: Uri, name: String, block: (OutputStream) -> Unit) {
        val existing = children(folder).firstOrNull { it.name == name }
        val target = existing?.let { DocumentsContract.buildDocumentUriUsingTree(folder, it.documentId) }
            ?: DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder)),
                BackupRepository.MIME_TYPE,
                name,
            )
            ?: throw java.io.IOException("Could not create the file")
        try {
            val out = resolver.openOutputStream(target, "wt") ?: throw java.io.IOException("Could not open the file")
            out.use(block)
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, target) }
            throw e
        }
    }

    override fun delete(folder: Uri, name: String) {
        children(folder).filter { it.name == name }.forEach {
            DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(folder, it.documentId))
        }
    }
}

/** How a run ended. Neither case throws; [Failed] has already been reported and shown in Settings. */
enum class AutoBackupResult { WROTE, SKIPPED, FAILED }

/**
 * One automatic backup run: writes today's file, keeps the newest four automatic files, records the time.
 * Never throws (except coroutine cancellation). Any failure is reported once, sanitized, and flags Settings.
 */
@Singleton
class AutoBackupRunner @Inject constructor(
    private val settings: SettingsRepository,
    private val folder: BackupFolder,
    private val exporter: BackupExporter,
    private val telemetry: Telemetry,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    suspend fun run(): AutoBackupResult = withContext(Dispatchers.IO) {
        val folderUri = try {
            settings.autoBackupFolder.first()?.let(Uri::parse)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext fail(e)
        } ?: return@withContext AutoBackupResult.SKIPPED
        try {
            val name = AutoBackupRetention.fileName(clock.instant().atZone(zone).toLocalDate())
            // Same name on the same day: the file is replaced, so a duplicate run is harmless.
            val bytes = java.io.ByteArrayOutputStream().also { exporter.export(it) }.toByteArray()
            folder.write(folderUri, name) { it.write(bytes) }
            settings.recordBackup(clock.millis())
            settings.setAutoBackupNeedsAttention(false)
            trim(folderUri)
            AutoBackupResult.WROTE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e)
        } catch (e: OutOfMemoryError) {
            fail(e)
        }
    }

    /** Old files that fail to delete are not a failed backup: today's copy is safe. They are reported. */
    private fun trim(folderUri: Uri) {
        try {
            AutoBackupRetention.toDelete(folder.listNames(folderUri)).forEach { folder.delete(folderUri, it) }
        } catch (e: Exception) {
            telemetry.reportQuietly(e)
        }
    }

    private suspend fun fail(t: Throwable): AutoBackupResult {
        telemetry.reportQuietly(t)
        try {
            settings.setAutoBackupNeedsAttention(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Already reported once; the flag is best effort.
        }
        return AutoBackupResult.FAILED
    }
}

/** Starts and stops the periodic job. A seam so tests do not need WorkManager. */
interface AutoBackupScheduler {
    fun schedule()
    fun cancel()
}

class WorkManagerAutoBackupScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : AutoBackupScheduler {
    override fun schedule() {
        // No constraints: no network and no charging needed. KEEP so an already-scheduled job keeps its timing.
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(7, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    override fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    private companion object {
        const val WORK_NAME = "auto_backup"
    }
}

/** Holds the persisted folder permission. A seam so tests can run without a content resolver. */
interface FolderPermissions {
    fun keep(folder: Uri)
    fun release(folder: Uri)
}

class ContentResolverFolderPermissions @Inject constructor(
    @ApplicationContext private val context: Context,
) : FolderPermissions {
    override fun keep(folder: Uri) {
        context.contentResolver.takePersistableUriPermission(
            folder,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    override fun release(folder: Uri) {
        context.contentResolver.releasePersistableUriPermission(
            folder,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }
}

/**
 * Turns the automatic backup on and off. Only one folder holds the persisted permission at a time. Turning off
 * (by the user, by losing Pro, or by Delete all data) cancels the job and releases that permission.
 */
@Singleton
class AutoBackupManager @Inject constructor(
    private val settings: SettingsRepository,
    private val billing: BillingRepository,
    private val scheduler: AutoBackupScheduler,
    private val permissions: FolderPermissions,
    private val telemetry: Telemetry,
) {
    /** Keeps [folder] only, and schedules the weekly job. Never throws; returns false if the folder was refused. */
    suspend fun enable(folder: Uri): Boolean {
        try {
            val previous = settings.autoBackupFolder.first()
            permissions.keep(folder)
            if (previous != null && previous != folder.toString()) releaseQuietly(Uri.parse(previous))
            settings.setAutoBackupFolder(folder.toString())
            scheduler.schedule()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            telemetry.reportQuietly(e)
            return false
        }
    }

    /** Cancels the job, releases the permission and forgets the folder. Never throws. */
    suspend fun disable() {
        try {
            scheduler.cancel()
        } catch (e: Exception) {
            telemetry.reportQuietly(e)
        }
        try {
            settings.autoBackupFolder.first()?.let { releaseQuietly(Uri.parse(it)) }
            settings.clearAutoBackup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            telemetry.reportQuietly(e)
        }
    }

    /** Pro is required while the folder is set. Called whenever Pro or the folder changes. */
    suspend fun reconcile(isPro: Boolean, folder: String?) {
        when {
            folder == null -> runCatching { scheduler.cancel() }
            isPro -> runCatching { scheduler.schedule() }
            else -> disable()
        }
    }

    /**
     * Applies [reconcile] for the life of [scope]. Pro is debounced so the "not loaded yet" false at start-up never
     * counts as losing Pro.
     */
    @OptIn(FlowPreview::class)
    fun start(scope: CoroutineScope) {
        scope.launch {
            try {
                combine(billing.isPro, settings.autoBackupFolder) { pro, folder -> pro to folder }
                    .debounce(PRO_SETTLE_MS)
                    .collect { (pro, folder) -> reconcile(pro, folder) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                telemetry.reportQuietly(e)
            }
        }
    }

    private fun releaseQuietly(folder: Uri) {
        try {
            permissions.release(folder)
        } catch (_: Exception) {
            // Already released, or revoked by the user in system settings.
        }
    }

    private companion object {
        const val PRO_SETTLE_MS = 3_000L
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AutoBackupEntryPoint {
    fun runner(): AutoBackupRunner
}

/** The weekly job. It always finishes with success: a failure is already reported and shown in Settings. */
class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            EntryPointAccessors.fromApplication(applicationContext, AutoBackupEntryPoint::class.java).runner().run()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The runner reports its own failures; nothing may escape the job.
        }
        return Result.success()
    }
}
