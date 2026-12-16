package com.postpole.dozelog.export

import com.postpole.dozelog.domain.export.CSV_HEADER
import com.postpole.dozelog.domain.export.CsvWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.Writer

class CsvCrashSafetyTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun rows(n: Int) = List(n) { i -> listOf("1/1/26", "10:00", "Baby", "Bottle", "Formula", "$i", "ml", "note $i") }

    /** Counts rows and records the largest single write: proof the text is streamed, not built whole. */
    private class CountingWriter : Writer() {
        var lines = 0
        var largestWrite = 0
        override fun write(cbuf: CharArray, off: Int, len: Int) {
            largestWrite = maxOf(largestWrite, len)
        }
        override fun append(csq: CharSequence?): Writer {
            val s = csq.toString()
            largestWrite = maxOf(largestWrite, s.length)
            if (s == "\r\n") lines++
            return this
        }
        override fun append(c: Char): Writer = append(c.toString())
        override fun flush() = Unit
        override fun close() = Unit
    }

    @Test fun twentyThousandRowsStreamInSmallPieces() {
        val w = CountingWriter()
        CsvWriter.writeTo(w, CSV_HEADER, rows(20_000))
        assertEquals(20_001, w.lines)
        assertTrue("largest write ${w.largestWrite}", w.largestWrite < 200)
    }

    @Test fun streamedOutputEqualsTheWholeStringVersion() {
        val data = rows(50) + listOf(listOf("=x", "a,b", "q\"r", "", "", "", "", "multi\nline"))
        val sb = StringBuilder()
        CsvWriter.writeTo(sb, CSV_HEADER, data)
        assertEquals(CsvWriter.write(CSV_HEADER, data), sb.toString())
    }

    @Test fun largeFileIsWrittenWithABomAndAllRows() {
        val file = tmp.newFile("big.csv").also { it.delete() }
        writeCsvFile(file, rows(20_000))
        val text = file.readText(Charsets.UTF_8)
        assertTrue(text.startsWith("﻿date,time"))
        assertEquals(20_002, text.split("\r\n").size) // header + rows + trailing empty piece
    }

    private class FailingOut(val onWrite: Throwable? = null, val onClose: Throwable? = null) : OutputStream() {
        override fun write(b: Int) { onWrite?.let { throw it } }
        override fun write(b: ByteArray, off: Int, len: Int) { onWrite?.let { throw it } }
        override fun flush() { onWrite?.let { throw it } }
        override fun close() { onClose?.let { throw it } }
    }

    private fun assertFailsAndLeavesNoFile(throwable: Class<out Throwable>, out: () -> OutputStream) {
        val file = File(tmp.root, "export.csv")
        try {
            writeCsvFile(file, rows(10)) { f -> f.writeText("partial"); out() }
            fail("expected ${throwable.simpleName}")
        } catch (t: Throwable) {
            assertTrue("was ${t.javaClass}", throwable.isInstance(t))
        }
        assertFalse("partial file left behind", file.exists())
    }

    @Test fun writeFailureLeavesNoPartialFile() =
        assertFailsAndLeavesNoFile(IOException::class.java) { FailingOut(onWrite = IOException("disk full")) }

    @Test fun closeFailureLeavesNoPartialFile() =
        assertFailsAndLeavesNoFile(IOException::class.java) { FailingOut(onClose = IOException("closed")) }

    @Test fun securityExceptionLeavesNoPartialFile() =
        assertFailsAndLeavesNoFile(SecurityException::class.java) { FailingOut(onWrite = SecurityException("revoked")) }

    @Test fun outOfMemoryLeavesNoPartialFile() =
        assertFailsAndLeavesNoFile(OutOfMemoryError::class.java) { FailingOut(onWrite = OutOfMemoryError("oom")) }
}
