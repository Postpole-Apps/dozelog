package com.postpole.dozelog.autobackup

import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/** An in-memory folder. Set [failList], [failWrite] or [permissionGone] to make it misbehave. */
class FakeFolder : BackupFolder {
    val files = linkedMapOf<String, ByteArray>()
    var permissionGone = false
    var failWrite = false
    var failList = false
    var writes = 0

    override fun listNames(folder: Uri): List<String> {
        if (permissionGone) throw SecurityException("gone")
        if (failList) throw IOException("list")
        return files.keys.toList()
    }

    override fun write(folder: Uri, name: String, block: (OutputStream) -> Unit) {
        if (permissionGone) throw SecurityException("gone")
        if (failWrite) throw IOException("storage full")
        val out = ByteArrayOutputStream().also(block)
        files[name] = out.toByteArray()
        writes++
    }

    override fun delete(folder: Uri, name: String) {
        files.remove(name)
    }
}

class FakeScheduler : AutoBackupScheduler {
    var scheduled = 0
    var cancelled = 0
    override fun schedule() { scheduled++ }
    override fun cancel() { cancelled++ }
}

class FakePermissions : FolderPermissions {
    val held = mutableSetOf<Uri>()
    override fun keep(folder: Uri) { held += folder }
    override fun release(folder: Uri) { held -= folder }
}
