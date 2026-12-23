package com.postpole.dozelog.ui.today

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.onboarding.Checklist
import com.postpole.dozelog.domain.onboarding.ChecklistStep
import com.postpole.dozelog.domain.onboarding.StepStatus
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/**
 * The stateful card. The three steps that need Today (or Settings) are passed on through [onStep]; the widget step is
 * handled here: Pro gets a hint on how to add it, free users get the Pro card.
 */
@Composable
fun GettingStartedHost(
    modifier: Modifier,
    onStep: (ChecklistStep) -> Unit,
    onOpenPro: () -> Unit,
    viewModel: GettingStartedViewModel = hiltViewModel(),
) {
    val checklist by viewModel.checklist.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val hint = stringResource(R.string.getting_started_widget_hint)
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshWidget()
        onPauseOrDispose { }
    }
    GettingStartedCard(
        checklist = checklist,
        onStep = { step ->
            when {
                step != ChecklistStep.WIDGET -> onStep(step)
                viewModel.isPro -> Toast.makeText(context, hint, Toast.LENGTH_LONG).show()
                else -> onOpenPro()
            }
        },
        onHide = viewModel::hide,
        modifier = modifier,
    )
}

object GettingStartedTags {
    const val CARD = "getting_started_card"
    const val HIDE = "getting_started_hide"
}

private val MIN_TARGET = 48.dp

private fun ChecklistStep.label(): Int = when (this) {
    ChecklistStep.FIRST_FEED -> R.string.getting_started_step_feed
    ChecklistStep.SLEEP_TIMER -> R.string.getting_started_step_sleep
    ChecklistStep.FEED_REMINDER -> R.string.getting_started_step_reminder
    ChecklistStep.WIDGET -> R.string.getting_started_step_widget
}

/**
 * The collapsible "Getting started" card. Draws nothing without a [Checklist]. The title row is one merged
 * semantic group with expand and collapse actions; each step is its own 48dp-high target with a "done" or
 * "not done" state description, so TalkBack can still act on every step.
 */
@Composable
fun GettingStartedCard(
    checklist: Checklist?,
    onStep: (ChecklistStep) -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (checklist == null) return
    var expanded by rememberSaveable { mutableStateOf(true) }
    val stateText = stringResource(if (expanded) R.string.getting_started_expanded else R.string.getting_started_collapsed)
    Column(
        modifier
            .padding(horizontal = Sizes.screenMargin)
            .fillMaxWidth()
            .testTag(GettingStartedTags.CARD)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = Sizes.cardPadding, vertical = Spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = MIN_TARGET)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .semantics(mergeDescendants = true) {
                        stateDescription = stateText
                        if (expanded) {
                            collapse { expanded = false; true }
                        } else {
                            expand { expanded = true; true }
                        }
                    }
                    .padding(vertical = Spacing.xs),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(R.string.getting_started_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.getting_started_progress, checklist.doneCount, checklist.steps.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onHide,
                modifier = Modifier.heightIn(min = MIN_TARGET).testTag(GettingStartedTags.HIDE),
            ) { Text(stringResource(R.string.getting_started_hide)) }
        }
        if (expanded) {
            checklist.steps.forEach { status -> StepRow(status, onClick = { onStep(status.step) }) }
        }
    }
}

@Composable
private fun StepRow(status: StepStatus, onClick: () -> Unit) {
    val state = stringResource(if (status.done) R.string.getting_started_done else R.string.getting_started_not_done)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MIN_TARGET)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Display only: the whole row is the single tap target.
        Checkbox(checked = status.done, onCheckedChange = null)
        Text(
            stringResource(status.step.label()),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = Spacing.s, end = Spacing.xs),
        )
    }
}
