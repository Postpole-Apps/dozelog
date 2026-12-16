package com.postpole.dozelog.ui.today

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.R
import com.postpole.dozelog.data.BabySelection
import com.postpole.dozelog.data.CurrentBabySource
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.AgeLabel
import com.postpole.dozelog.domain.AgeUnit
import com.postpole.dozelog.domain.ageLabel
import com.postpole.dozelog.domain.initialOf
import com.postpole.dozelog.ui.babies.BabyTags
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class BabySwitcherViewModel @Inject constructor(
    private val source: CurrentBabySource,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {
    val selection: StateFlow<BabySelection?> =
        source.selection.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    fun select(id: String) {
        viewModelScope.launch { source.select(id) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

/** The top-bar title of Today: the baby switcher. Renders nothing until the babies have loaded. */
@Composable
fun BabySwitcherHost(onManageBabies: () -> Unit, viewModel: BabySwitcherViewModel = hiltViewModel()) {
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val current = selection?.current ?: return
    BabySwitcher(
        current = current,
        active = selection?.active.orEmpty(),
        today = viewModel.today(),
        onSelect = viewModel::select,
        onManageBabies = onManageBabies,
    )
}

/**
 * A 48 dp pill with the baby's colour tag and initial, name and age. With two or more active babies it
 * has an arrow and opens a menu of them plus "Manage babies"; with one it is plain and does nothing.
 */
@Composable
fun BabySwitcher(
    current: Baby,
    active: List<Baby>,
    today: LocalDate,
    onSelect: (String) -> Unit,
    onManageBabies: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val multiple = active.size >= 2
    var open by remember { mutableStateOf(false) }
    val switcherDescription = stringResource(R.string.cd_baby_switcher, current.name)
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(
                    if (multiple) {
                        Modifier
                            .clickable(role = Role.Button) { open = true }
                            .semantics(mergeDescendants = true) { contentDescription = switcherDescription }
                    } else {
                        Modifier
                    },
                )
                .padding(start = Spacing.s, end = if (multiple) Spacing.xs else Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TagCircle(current, Modifier.size(32.dp))
            Column(Modifier.padding(start = Spacing.s).widthIn(max = 140.dp)) {
                Text(current.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ageLabel(current.birthDate, today)?.let {
                    Text(
                        ageText(LocalContext.current, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            if (multiple) {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            active.forEach { baby ->
                DropdownMenuItem(
                    leadingIcon = { TagCircle(baby, Modifier.size(24.dp)) },
                    text = { Text(baby.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onSelect(baby.id)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.today_manage_babies)) },
                onClick = {
                    open = false
                    onManageBabies()
                },
            )
        }
    }
}

@Composable
private fun TagCircle(baby: Baby, modifier: Modifier) {
    val colors = LocalDozelogColors.current
    Box(modifier.clip(CircleShape).background(BabyTags.color(baby.colorTag, colors)), contentAlignment = Alignment.Center) {
        Text(initialOf(baby.name), style = MaterialTheme.typography.labelLarge, color = colors.onBabyTag, maxLines = 1)
    }
}

private fun ageText(context: Context, age: AgeLabel): String {
    val plural = when (age.unit) {
        AgeUnit.DAYS -> R.plurals.age_days
        AgeUnit.WEEKS -> R.plurals.age_weeks
        AgeUnit.MONTHS -> R.plurals.age_months
        AgeUnit.YEARS -> R.plurals.age_years
    }
    return context.resources.getQuantityString(plural, age.count, age.count)
}
