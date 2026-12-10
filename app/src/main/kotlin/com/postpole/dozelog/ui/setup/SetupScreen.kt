package com.postpole.dozelog.ui.setup

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.common.BabyNameField
import com.postpole.dozelog.ui.common.BirthDateField
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalDate

/** Route `setup`: one screen, no top bar, no toolbar, no ads. [onDone] opens Today. */
@Composable
fun SetupScreen(onDone: () -> Unit, viewModel: SetupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val done by viewModel.done.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val defaultName = stringResource(R.string.default_baby_name)
    LaunchedEffect(done) { if (done) onDone() }
    SetupContent(
        state = state,
        today = viewModel.today,
        is24Hour = DateFormat.is24HourFormat(context),
        onName = viewModel::setName,
        onBirthDate = viewModel::setBirthDate,
        onVolume = viewModel::setVolume,
        onWeight = viewModel::setWeight,
        onLength = viewModel::setLength,
        onAdultConfirmed = viewModel::setAdultConfirmed,
        onStart = { viewModel.start(defaultName) },
    )
}

@Composable
fun SetupContent(
    state: SetupUiState,
    today: LocalDate,
    is24Hour: Boolean,
    onName: (String) -> Unit,
    onBirthDate: (LocalDate?) -> Unit,
    onVolume: (VolumeUnit) -> Unit,
    onWeight: (WeightUnit) -> Unit,
    onLength: (LengthUnit) -> Unit,
    onAdultConfirmed: (Boolean) -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(Sizes.screenMargin),
        verticalArrangement = Arrangement.spacedBy(Spacing.l),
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
            selected = state.units.volume,
            onSelect = onVolume,
        )
        UnitRow(
            options = listOf(WeightUnit.KG to R.string.unit_kg, WeightUnit.LB_OZ to R.string.unit_lb_oz),
            selected = state.units.weight,
            onSelect = onWeight,
        )
        UnitRow(
            options = listOf(LengthUnit.CM to R.string.unit_cm, LengthUnit.IN to R.string.unit_in),
            selected = state.units.length,
            onSelect = onLength,
        )
        Text(
            stringResource(
                R.string.setup_time_format,
                stringResource(if (is24Hour) R.string.time_24h else R.string.time_12h),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        AdultConfirmRow(checked = state.adultConfirmed, onCheckedChange = onAdultConfirmed)

        val disabledState = stringResource(R.string.setup_start_disabled_state)
        Button(
            onClick = onStart,
            enabled = state.canStart,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.buttonHeight)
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

/** The whole row is the touch target. No fixed height, so it grows with the font size. */
@Composable
private fun AdultConfirmRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.listRowMin)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(vertical = Spacing.s),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(Spacing.m))
        Column {
            Text(stringResource(R.string.setup_adult_confirm), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.setup_adult_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun <T> UnitRow(options: List<Pair<T, Int>>, selected: T, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
            ) {
                // Wraps instead of clipping at large font sizes.
                Text(stringResource(label))
            }
        }
    }
}
