package com.postpole.dozelog.ui.babies

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.AgeLabel
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import java.time.LocalDate

@Composable
fun BabiesScreen(onBack: () -> Unit, onOpenPro: () -> Unit, viewModel: BabiesViewModel = hiltViewModel()) {
    val babies by viewModel.all.collectAsStateWithLifecycle()
    val limitDraft by viewModel.limitDraft.collectAsStateWithLifecycle()
    val price by viewModel.price.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val today = viewModel.today()

    // Which sheet and dialogs are open. `sheetOpen` with a null id is the add sheet.
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var pickArchive by rememberSaveable { mutableStateOf(false) }
    val editing = babies.firstOrNull { it.id == editId }

    val context = LocalContext.current
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(viewModel) {
        viewModel.deleted.collect { event ->
            val result = snackbar.showSnackbar(
                message = context.getString(R.string.babies_deleted, event.name),
                actionLabel = undoLabel,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(event.id)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BabiesTopBar(
                onBack = onBack,
                onAdd = {
                    editId = null
                    sheetOpen = true
                },
            )
            BabyList(
                babies = babies,
                today = today,
                onOpen = {
                    editId = it.id
                    sheetOpen = true
                },
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    if (sheetOpen && limitDraft == null) {
        BabyEditSheet(
            baby = editing,
            today = today,
            onSave = { draft -> viewModel.save(draft) { sheetOpen = false } },
            onDelete = { confirmDelete = true },
            onDismiss = { sheetOpen = false },
        )
    }

    if (confirmDelete && editing != null) {
        DeleteBabyDialog(
            name = editing.name,
            onConfirm = {
                confirmDelete = false
                viewModel.delete(editing) { sheetOpen = false }
            },
            onDismiss = { confirmDelete = false },
        )
    }

    if (limitDraft != null) {
        FreeLimitSheet(
            price = price,
            onGetPro = {
                viewModel.dismissLimit()
                sheetOpen = false
                onOpenPro()
            },
            onArchive = { pickArchive = true },
            onDismiss = viewModel::dismissLimit,
        )
    }

    if (pickArchive && limitDraft != null) {
        ArchivePickDialog(
            active = babies.filterNot { it.archived },
            onArchive = { picked ->
                pickArchive = false
                viewModel.archiveAndRetry(picked.id) { sheetOpen = false }
            },
            onDismiss = { pickArchive = false },
        )
    }
}

@Composable
private fun BabiesTopBar(onBack: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.statusBarsPadding().fillMaxWidth().height(64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            stringResource(R.string.babies_title),
            Modifier.weight(1f).padding(start = 8.dp),
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onAdd, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Outlined.PersonAdd,
                contentDescription = stringResource(R.string.babies_add),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BabyList(babies: List<Baby>, today: LocalDate, onOpen: (Baby) -> Unit) {
    val active = babies.filterNot { it.archived }
    val archived = babies.filter { it.archived }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(active, key = { it.id }) { BabyRow(it, today, onClick = { onOpen(it) }) }
        if (archived.isNotEmpty()) {
            item(key = "archived-header") {
                Text(
                    stringResource(R.string.babies_archived),
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            items(archived, key = { it.id }) { BabyRow(it, today, onClick = { onOpen(it) }, archived = true) }
        }
    }
}

@Composable
private fun BabyRow(baby: Baby, today: LocalDate, onClick: () -> Unit, archived: Boolean = false) {
    val colors = LocalDozelogColors.current
    val age = AgeLabel.of(baby.birthDate, today)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(colors.babyTag(baby.colorTag)),
            contentAlignment = Alignment.Center,
        ) {
            Text(initialOf(baby.name), style = MaterialTheme.typography.titleMedium, color = colors.onBabyTag)
        }
        Column(Modifier.weight(1f)) {
            Text(baby.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (age != null) {
                Text(
                    pluralStringResource(age.plural, age.count, age.count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (archived) {
            AssistChip(onClick = onClick, label = { Text(stringResource(R.string.babies_archived)) })
        }
    }
}
