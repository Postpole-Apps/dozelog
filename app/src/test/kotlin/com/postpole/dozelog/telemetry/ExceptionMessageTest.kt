package com.postpole.dozelog.telemetry

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Exception messages in data/ and domain/ must never interpolate values (they could be baby data). */
class ExceptionMessageTest {
    private val templated = Regex("""(?:Exception|Error)\(\s*"[^"\n]*\$""")

    @Test fun noInterpolatedExceptionMessagesInDataOrDomain() {
        val base = File("src/main/kotlin/com/postpole/dozelog")
        val files = listOf("data", "domain").flatMap { dir ->
            File(base, dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
        assertTrue("expected data/domain sources", files.isNotEmpty())
        val hits = files.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line -> if (templated.containsMatchIn(line)) "${f.name}:${i + 1}" else null }
        }
        assertTrue("Interpolated exception messages: $hits", hits.isEmpty())
    }

    @Test fun detectorCatchesTheBadPattern() {
        assertTrue(templated.containsMatchIn("""throw IllegalStateException("Feed ${'$'}amount")"""))
        assertTrue(!templated.containsMatchIn("""throw IllegalStateException("Entry not found")"""))
    }
}
