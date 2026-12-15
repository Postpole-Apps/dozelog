package com.postpole.dozelog.report

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Shares a generated report through the system share sheet, from a FileProvider in the cache. */
object ReportSharer {
    private const val DIR = "reports"
    private const val NAME = "dozelog-report.pdf"

    fun authority(context: Context): String = "${context.packageName}.fileprovider"

    /** The one report file; each report replaces the last, so old reports never pile up in the cache. */
    fun newReportFile(context: Context): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        return File(dir, NAME)
    }

    /** Returns false when no app can handle the share (or the share could not start); never throws for that. */
    fun share(context: Context, file: File, chooserTitle: String, mimeType: String = "application/pdf"): Boolean = try {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
