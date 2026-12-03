package com.postpole.dozelog.data.id

import java.time.Clock
import kotlin.random.Random

/**
 * A lowercase 36-char UUID v7: 48-bit unix-ms timestamp, version nibble 7, variant `10xx`, and
 * random bits for the rest. Ids made in different milliseconds sort in creation order.
 */
fun newId(clock: Clock, random: Random): String {
    val millis = clock.millis() and 0xFFFF_FFFF_FFFFL
    val randA = random.nextInt(0x1000).toLong()
    val randB = random.nextLong() and 0x3FFF_FFFF_FFFF_FFFFL
    val high = (millis shl 16) or (0x7L shl 12) or randA
    val low = (0x2L shl 62) or randB
    return buildString(36) {
        appendHex(high ushr 32, 8)
        append('-')
        appendHex((high ushr 16) and 0xFFFF, 4)
        append('-')
        appendHex(high and 0xFFFF, 4)
        append('-')
        appendHex(low ushr 48, 4)
        append('-')
        appendHex(low and 0xFFFF_FFFF_FFFFL, 12)
    }
}

private fun StringBuilder.appendHex(value: Long, digits: Int) {
    val hex = java.lang.Long.toHexString(value)
    repeat(digits - hex.length) { append('0') }
    append(hex)
}
