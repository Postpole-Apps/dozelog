package com.postpole.dozelog.domain

import java.text.BreakIterator

const val MAX_BABY_NAME = 40

/** Trimmed and capped; blank or only spaces becomes [default]. */
fun babyName(input: String, default: String): String = input.trim().take(MAX_BABY_NAME).trim().ifBlank { default }

/** The first user-perceived character (an emoji or accented letter stays whole), upper-cased. */
fun initialOf(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    val it = BreakIterator.getCharacterInstance()
    it.setText(trimmed)
    val end = it.next()
    return trimmed.substring(0, if (end == BreakIterator.DONE) trimmed.length else end).uppercase()
}

/** Delete is allowed only when the typed text equals the name, ignoring case and outer spaces. */
fun deleteNameMatches(typed: String, name: String): Boolean = typed.trim().equals(name.trim(), ignoreCase = true)
