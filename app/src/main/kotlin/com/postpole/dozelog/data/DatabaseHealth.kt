package com.postpole.dozelog.data

import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.reportQuietly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Whether the database can be opened and read. */
enum class DatabaseState { CHECKING, HEALTHY, UNREADABLE }

/** The unreadable files set aside by [DatabaseHealth.quarantine]; [DatabaseHealth.rollback] puts them back. */
class Quarantine internal constructor(internal val moves: List<Pair<File, File>>)

/**
 * The one place that finds out whether the database opens. [check] runs off the main thread and does one trivial read
 * (plus opening the file, which runs any migration). A failure becomes [DatabaseState.UNREADABLE] and one sanitized
 * non-fatal (class name and stack only: no file path, no row contents). It never catches cancellation.
 *
 * "Start fresh" never deletes: [quarantine] renames `dozelog.db` to `dozelog.db.broken` (and its `-wal`, `-shm` and
 * `-journal` files alongside it). A name that is already taken gets a number, so nothing is ever overwritten.
 */
class DatabaseHealth(
    private val db: AppDatabase,
    private val dbFile: File,
    private val telemetry: Telemetry,
) {
    private val _state = MutableStateFlow(DatabaseState.CHECKING)
    val state: StateFlow<DatabaseState> = _state.asStateFlow()

    @Volatile private var reported = false

    /** Opens and reads the database, updates [state] and returns whether it is healthy. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) {
        val ok = try {
            if (isEmptyFile()) error("empty database file")
            // writableDatabase: opens the file, creates or migrates the schema; a read-only file fails here too.
            db.openHelper.writableDatabase.query("SELECT 1 FROM sqlite_master LIMIT 1").use { it.moveToFirst() }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            report(e)
            false
        }
        _state.value = if (ok) DatabaseState.HEALTHY else DatabaseState.UNREADABLE
        ok
    }

    /**
     * Closes the database and renames the unreadable files out of the way, so the next open creates an empty one.
     * Returns null, with everything put back, if any rename fails.
     */
    suspend fun quarantine(): Quarantine? = withContext(Dispatchers.IO) {
        runCatching { db.close() }
        val moves = mutableListOf<Pair<File, File>>()
        val target = freeName()
        var failed = false
        for (suffix in SIDE_FILES) {
            val from = File(dbFile.path + suffix)
            if (!from.exists()) continue
            val to = File(target.path + suffix)
            if (from.renameTo(to)) {
                moves += from to to
            } else {
                failed = true
                break
            }
        }
        if (failed) {
            moves.asReversed().forEach { (from, to) -> to.renameTo(from) }
            null
        } else {
            Quarantine(moves)
        }
    }

    /** Throws away the empty database made since [quarantine] and puts the set-aside files back. */
    suspend fun rollback(q: Quarantine) = withContext(Dispatchers.IO) {
        runCatching { db.close() }
        SIDE_FILES.forEach { File(dbFile.path + it).delete() }
        q.moves.asReversed().forEach { (from, to) -> to.renameTo(from) }
        _state.value = DatabaseState.UNREADABLE
    }

    private fun isEmptyFile(): Boolean {
        if (!dbFile.exists() || dbFile.length() > 0L) return false
        // In WAL mode the first rows can sit in the -wal file while the main file is still small.
        return File(dbFile.path + "-wal").length() == 0L
    }

    private fun freeName(): File {
        var candidate = File(dbFile.path + ".broken")
        var n = 1
        while (SIDE_FILES.any { File(candidate.path + it).exists() }) candidate = File(dbFile.path + ".broken." + n++)
        return candidate
    }

    private fun report(e: Exception) {
        if (reported) return
        reported = true
        telemetry.reportQuietly(e)
    }

    private companion object {
        val SIDE_FILES = listOf("", "-wal", "-shm", "-journal")
    }
}
