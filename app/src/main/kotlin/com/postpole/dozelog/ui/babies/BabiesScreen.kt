package com.postpole.dozelog.ui.babies

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.AgeLabel
import com.postpole.dozelog.domain.AgeUnit
import com.postpole.dozelog.domain.ageLabel
import com.postpole.dozelog.domain.deleteNameMatches
import com.postpole.dozelog.domain.initialOf
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalDate

/** Sentinel for "the add sheet is open" in the saved sheet target. */
private const val NEW_BABY = ""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BabiesScreen(
    onBack: () -> Unit,
    onOpenPro: () -> Unit,
    viewModel: BabiesViewModel = hiltViewModel(),
) {
    val all by viewModel.all.collectAsStateWithLifecycle()
    val limitDraft by viewModel.limitDraft.collectAsStateWithLifecycle()
    val price by viewModel.price.collectAsStateWithLifecycle()
    val babies = all.orEmpty()
    val today = viewModel.today

    var sheetTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var showArchivePicker by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.deleted.collect { deleted ->
            val result = snackbar.showSnackbar(
                message = context.getString(R.string.babies_deleted, deleted.name),
                actionLabel = context.getString(R.string.undo),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(deleted.id)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.babies_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(Sizes.touchTargetMin)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { sheetTarget = NEW_BABY }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = stringResource(R.string.babies_add))
                    }
                },
            )
        },
    ) { padding ->
        BabyList(babies, today, padding, onOpen = { sheetTarget = it.id })
    }

    sheetTarget?.let { target ->
        val baby = babies.firstOrNull { it.id == target }
        if (target == NEW_BABY || baby != null) {
            BabyEditSheet(
                baby = baby,
                defaultColorTag = (0 until BabyTags.COUNT).firstOrNull { tag -> babies.none { it.colorTag == tag } } ?: 0,
                today = today,
                onSave = { draft ->
                    viewModel.save(draft) { sheetTarget = null }
                },
                onDelete = {
                    deleteTarget = target
                    sheetTarget = null
                },
                onDismiss = { sheetTarget = null },
            )
        }
    }

    limitDraft?.let {
        FreeLimitSheet(
            price = price,
            onGetPro = {
                viewModel.dismissLimit()
                onOpenPro()
            },
            onArchive = { showArchivePicker = true },
            onNotNow = viewModel::dismissLimit,
        )
    }

    if (showArchivePicker && limitDraft != null) {
        ArchivePickerDialog(
            candidates = babies.filter { !it.archived },
            onConfirm = {
                viewModel.archiveAndRetry(it)
                showArchivePicker = false
            },
            onDismiss = { showArchivePicker = false },
        )
    }

    deleteTarget?.let { id ->
        babies.firstOrNull { it.id == id }?.let { baby ->
            DeleteBabyDialog(
                name = baby.name,
                onConfirm = {
                    viewModel.delete(baby.id)
                    deleteTarget = null
                },
                onDismiss = { deleteTarget = null },
            )
        }
    }
}

@Composable
private fun BabyList(babies: List<Baby>, today: LocalDate, padding: PaddingValues, onOpen: (Baby) -> Unit) {
    val active = babies.filter { !it.archived }
    val archived = babies.filter { it.archived }
    LazyColumn(Modifier.fillMaxSize().padding(padding)) {
        items(active, key = { it.id }) { BabyRow(it, today, onClick = { onOpen(it) }) }
        if (archived.isNotEmpty()) {
            item(key = "archived-header") {
                Text(
                    stringResource(R.string.babies_archived),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = Sizes.screenMargin, top = Spacing.l, end = Sizes.screenMargin, bottom = Spacing.xs),
                )
            }
            items(archived, key = { it.id }) { BabyRow(it, today, onClick = { onOpen(it) }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BabyRow(baby: Baby, today: LocalDate, onClick: () -> Unit) {
    val colors = LocalDozelogColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Sizes.listRowMin)
            .clickable(onClick = onClick)
            .padding(horizontal = Sizes.screenMargin, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(BabyTags.color(baby.colorTag, colors)),
            contentAlignment = Alignment.Center,
        ) {
            Text(initialOf(baby.name), style = MaterialTheme.typography.titleMedium, color = colors.onBabyTag, maxLines = 1)
        }
        Column(Modifier.weight(1f).padding(horizontal = Spacing.l)) {
            Text(baby.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ageLabel(baby.birthDate, today)?.let {
                Text(
                    ageText(LocalContext.current, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (baby.archived) {
            AssistChip(onClick = onClick, label = { Text(stringResource(R.string.babies_archived)) })
        }
    }
}

internal fun ageText(context: Context, age: AgeLabel): String {
    val plural = when (age.unit) {
        AgeUnit.DAYS -> R.plurals.age_days
        AgeUnit.WEEKS -> R.plurals.age_weeks
        AgeUnit.MONTHS -> R.plurals.age_months
        AgeUnit.YEARS -> R.plurals.age_years
    }
    return context.resources.getQuantityString(plural, age.count, age.count)
}

@Composable
private fun ArchivePickerDialog(candidates: List<Baby>, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.free_limit_archive_pick)) },
        text = {
            Column {
                candidates.forEach { baby ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Sizes.listRowMin)
                            .selectable(selected = picked == baby.id, role = Role.RadioButton, onClick = { picked = baby.id }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = picked == baby.id, onClick = null)
                        Text(
                            baby.name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = Spacing.m),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { picked?.let(onConfirm) }, enabled = picked != null) {
                Text(stringResource(R.string.archive))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DeleteBabyDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.babies_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.m)) {
                Text(stringResource(R.string.babies_delete_body, name))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.babies_delete_type_hint, name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.fieldMinHeight),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = deleteNameMatches(typed, name)) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
