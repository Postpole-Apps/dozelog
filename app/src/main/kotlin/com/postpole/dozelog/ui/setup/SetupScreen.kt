package com.postpole.dozelog.ui.setup

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.common.BabyNameField
import com.postpole.dozelog.ui.common.BirthDateField
import java.time.LocalDate

const val SETUP_ADULT_ROW_TAG = "setup_adult_row"
const val SETUP_CTA_TAG = "setup_cta"

/** First-run setup: no top bar, no toolbar, no ads. [onDone] runs once the first baby is saved. */
@Composable
fun SetupScreen(onDone: () -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.done.collect { onDone() } }
    SetupContent(
        state = state,
        today = viewModel.today(),
        onName = viewModel::onName,
        onBirthDate = viewModel::onBirthDate,
        onVolume = viewModel::onVolume,
        onWeight = viewModel::onWeight,
        onLength = viewModel::onLength,
        onAdultConfirmed = viewModel::onAdultConfirmed,
        onStart = viewModel::start,
    )
}

@Composable
fun SetupContent(
    state: SetupUiState,
    today: LocalDate,
    onName: (String) -> Unit,
    onBirthDate: (LocalDate?) -> Unit,
    onVolume: (VolumeUnit) -> Unit,
    onWeight: (WeightUnit) -> Unit,
    onLength: (LengthUnit) -> Unit,
    onAdultConfirmed: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val timeFormat = stringResource(
        if (DateFormat.is24HourFormat(LocalContext.current)) R.string.time_24h else R.string.time_12h,
    )
    val disabledState = stringResource(R.string.setup_start_disabled_state)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.setup_headline), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.privacy_line),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BabyNameField(state.name, onName)
        BirthDateField(state.birthDate, today, onBirthDate)

        Text(
            stringResource(R.string.setup_units_label).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        UnitRow(
            options = listOf(
                VolumeUnit.ML to R.string.unit_ml,
                VolumeUnit.US_FL_OZ to R.string.unit_fl_oz_us,
                VolumeUnit.UK_FL_OZ to R.string.unit_fl_oz_uk,
            ),
            selected = state.volume,
            onSelect = onVolume,
        )
        UnitRow(
            options = listOf(WeightUnit.KG to R.string.unit_kg, WeightUnit.LB_OZ to R.string.unit_lb_oz),
            selected = state.weight,
            onSelect = onWeight,
        )
        UnitRow(
            options = listOf(LengthUnit.CM to R.string.unit_cm, LengthUnit.IN to R.string.unit_in),
            selected = state.length,
            onSelect = onLength,
        )
        Text(
            stringResource(R.string.setup_time_format, timeFormat),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // The whole row is the touch target, and it grows with the font size.
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag(SETUP_ADULT_ROW_TAG)
                .toggleable(value = state.adultConfirmed, role = Role.Checkbox, onValueChange = onAdultConfirmed),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = state.adultConfirmed, onCheckedChange = null)
            Column(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
                Text(stringResource(R.string.setup_adult_confirm), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.setup_adult_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Button(
            onClick = onStart,
            enabled = state.canStart,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag(SETUP_CTA_TAG)
                .semantics { if (!state.canStart) stateDescription = disabledState },
        ) {
            Text(stringResource(R.string.setup_start))
        }

        Text(
            stringResource(R.string.disclaimer, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> UnitRow(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(label), textAlign = TextAlign.Center)
            }
        }
    }
}
