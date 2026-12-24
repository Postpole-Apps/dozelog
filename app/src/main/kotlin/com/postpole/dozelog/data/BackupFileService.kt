package com.postpole.dozelog.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** How a backup attempt ended. [CANCELLED] means the user closed the picker: not an error, nothing is reported. */
enum class BackupOutcome { DONE, FAILED, CANCELLED }

/** Opens the user-chosen files. A seam so tests can use streams that fail. */
interface BackupStreams {
    fun openOutput(uri: Uri): OutputStream?
    fun openInput(uri: Uri): InputStream?

    /** Removes a half-written destination where the provider allows it. Never throws. */
    fun discard(uri: Uri)
}

class ContentResolverBackupStreams @Inject constructor(
    @ApplicationContext private val context: Context,
) : BackupStreams {
    override fun openOutput(uri: Uri): OutputStream? = context.contentResolver.openOutputStream(uri, "wt")
    override fun openInput(uri: Uri): InputStream? = context.contentResolver.openInputStream(uri)
    override fun discard(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }
}

/**
 * Backup and restore against a picked `Uri`. Every failure (I/O, `SecurityException`, out of memory) becomes a
 * result for the screen and a sanitized non-fatal (class name and stack only; never a name, note, amount or path).
 * It never throws, except for coroutine cancellation.
 */
@Singleton
class BackupFileService @Inject constructor(
    private val backup: BackupRepository,
    private val streams: BackupStreams,
    private val telemetry: Telemetry,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    /** Writes the backup to [uri]; a null [uri] is a cancelled picker. A failed write removes the partial file. */
    suspend fun backUp(uri: Uri?): BackupOutcome {
        if (uri == null) return BackupOutcome.CANCELLED
        return withContext(Dispatchers.IO) {
            try {
                val out = streams.openOutput(uri)
                if (out == null) {
                    BackupOutcome.FAILED
                } else {
                    out.use { backup.export(it) }
                    recordSuccess()
                    BackupOutcome.DONE
                }
            } catch (e: CancellationException) {
                streams.discard(uri)
                throw e
            } catch (e: Exception) {
                failedBackup(uri, e)
            } catch (e: OutOfMemoryError) {
                failedBackup(uri, e)
            }
        }
    }

    /** Restores from [uri]; a null [uri] is a cancelled picker. A failure changes nothing. */
    suspend fun restore(uri: Uri?): RestoreResult? {
        if (uri == null) return null
        return withContext(Dispatchers.IO) {
            try {
                val input = streams.openInput(uri)
                if (input == null) {
                    RestoreResult.Failed(RestoreFailure.UNREADABLE)
                } else {
                    input.use { backup.restore(it, onError = ::report) }.also {
                        // A restore counts as a backup for the "save a backup" card.
                        if (it is RestoreResult.Success) recordSuccess()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
                RestoreResult.Failed(RestoreFailure.UNREADABLE)
            } catch (e: OutOfMemoryError) {
                report(e)
                RestoreResult.Failed(RestoreFailure.TOO_LARGE)
            }
        }
    }

    /**
     * Reads [uri] like [restore] does but writes nothing; a null [uri] is a cancelled picker. Failures are reported
     * as sanitized non-fatals and come back as a [PreviewResult.Failed].
     */
    suspend fun preview(uri: Uri?): PreviewResult? {
        if (uri == null) return null
        return withContext(Dispatchers.IO) {
            try {
                val input = streams.openInput(uri)
                if (input == null) {
                    PreviewResult.Failed(RestoreFailure.UNREADABLE)
                } else {
                    input.use { backup.preview(it, onError = ::report) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
                PreviewResult.Failed(RestoreFailure.UNREADABLE)
            } catch (e: OutOfMemoryError) {
                report(e)
                PreviewResult.Failed(RestoreFailure.TOO_LARGE)
            }
        }
    }

    /** Remembers when a backup or restore last worked. A failed save of the time never fails the backup itself. */
    private suspend fun recordSuccess() {
        try {
            settings.recordBackup(clock.millis())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
        }
    }

    private fun failedBackup(uri: Uri, t: Throwable): BackupOutcome {
        streams.discard(uri)
        report(t)
        return BackupOutcome.FAILED
    }

    private fun report(t: Throwable) {
        runCatching { telemetry.recordNonFatal(t) }
    }
}
