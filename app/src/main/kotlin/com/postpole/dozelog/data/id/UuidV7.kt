package com.postpole.dozelog.data.id

import java.time.Clock
import kotlin.random.Random

/**
 * Lowercase 36-char UUID v7: 48-bit Unix ms timestamp, version nibble 7, variant `10xx`, then random
 * bits. Ids made at later milliseconds sort after earlier ones. The one place ids are generated.
 */
fun newId(clock: Clock, random: Random): String {
    val ms = clock.millis() and 0xFFFF_FFFF_FFFFL
    val randA = random.nextInt(1 shl 12).toLong()
    val randB = random.nextLong() and 0x3FFF_FFFF_FFFF_FFFFL
    val msb = (ms shl 16) or (0x7L shl 12) or randA
    val lsb = (0x2L shl 62) or randB
    return buildString(36) {
        appendHex(msb ushr 32, 8)
        append('-')
        appendHex((msb ushr 16) and 0xFFFF, 4)
        append('-')
        appendHex(msb and 0xFFFF, 4)
        append('-')
        appendHex(lsb ushr 48, 4)
        append('-')
        appendHex(lsb and 0xFFFF_FFFF_FFFFL, 12)
    }
}

private fun StringBuilder.appendHex(value: Long, digits: Int) {
    for (i in digits - 1 downTo 0) append(HEX[((value ushr (i * 4)) and 0xF).toInt()])
}

private const val HEX = "0123456789abcdef"
