package com.postpole.dozelog.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

private const val VISUAL_SEPARATOR = " · "

/**
 * The one TalkBack sentence for a list row, for example "Bottle, 120 ml, 08:00". [title] is the row type and
 * [summary] is the visible summary line, already formatted in the user's units and clock; its " · " separators
 * become commas so the screen reader pauses instead of reading a symbol.
 */
fun rowDescription(title: String, summary: String): String =
    (listOf(title) + summary.split(VISUAL_SEPARATOR)).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

/** Reads [description] as one item and exposes [actions] (label to handler) as TalkBack custom actions. */
fun Modifier.rowSemantics(description: String, actions: List<Pair<String, () -> Unit>>): Modifier =
    semantics(mergeDescendants = true) {
        contentDescription = description
        customActions = actions.map { (label, run) -> CustomAccessibilityAction(label) { run(); true } }
    }
