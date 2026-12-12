package be.noulez.body.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.format.labelRes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseListScreen(onOpen: (Long) -> Unit, viewModel: ExerciseListViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            NoulezTopBar(stringResource(R.string.exercises_title), scrollBehavior = scroll) {
                IconToggleButton(checked = state.filters.showArchived, onCheckedChange = { viewModel.onToggleArchived() }) {
                    Icon(Icons.Filled.Archive, contentDescription = stringResource(R.string.exercises_show_archived))
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = viewModel::newExercise,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.exercises_new)) },
            )
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!state.loading && state.all.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.FitnessCenter,
                    title = stringResource(R.string.exercises_empty_title),
                    body = stringResource(R.string.exercises_empty_body),
                    actionLabel = stringResource(R.string.exercises_new),
                    onAction = viewModel::newExercise,
                )
                return@Column
            }
            OutlinedTextField(
                value = state.filters.query, onValueChange = viewModel::onQuery, singleLine = true,
                placeholder = { Text(stringResource(R.string.exercises_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            FilterRow(
                all = stringResource(R.string.exercises_all_muscles), options = MuscleGroup.entries, selected = state.filters.muscle,
                label = { stringResource(it.labelRes) }, onSelect = viewModel::onMuscle,
            )
            FilterRow(
                all = stringResource(R.string.exercises_all_equipment), options = Equipment.entries, selected = state.filters.equipment,
                label = { stringResource(it.labelRes) }, onSelect = viewModel::onEquipment,
            )
            if (state.visible.isEmpty()) {
                Text(
                    stringResource(R.string.exercises_no_result), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 96.dp)) {
                items(state.visible, key = { it.id }) { e ->
                    ExerciseRow(
                        e, onClick = { onOpen(e.id) }, onEdit = { viewModel.edit(e) },
                        onArchive = { viewModel.archive(e, !e.archived) }, onDelete = { viewModel.requestDelete(e) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    when (val d = state.dialog) {
        is ExerciseDialog.Edit -> ExerciseEditDialog(
            initial = d.exercise, defaultIncrement = { state.settings.incrementFor(it) }, errorRes = d.errorRes,
            onDismiss = viewModel::dismissDialog, onSave = viewModel::save,
        )
        is ExerciseDialog.HasHistory -> ConfirmDialog(
            title = stringResource(R.string.exercise_has_history_title),
            body = stringResource(R.string.exercise_has_history_body, d.count),
            confirmLabel = stringResource(R.string.action_archive),
            onConfirm = { viewModel.archive(d.exercise, true) }, onDismiss = viewModel::dismissDialog,
        )
        is ExerciseDialog.UsedInPlans -> ConfirmDialog(
            title = stringResource(R.string.exercise_in_plans_title),
            body = stringResource(R.string.exercise_in_plans_body, d.count),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = { viewModel.confirmDelete(d.exercise) }, onDismiss = viewModel::dismissDialog,
        )
        null -> Unit
    }
}

@Composable
private fun <T> FilterRow(all: String, options: List<T>, selected: T?, label: @Composable (T) -> String, onSelect: (T?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text(all) }) }
        items(options) { o ->
            FilterChip(selected = selected == o, onClick = { onSelect(if (selected == o) null else o) }, label = { Text(label(o)) })
        }
    }
}

@Composable
private fun ExerciseRow(
    e: ExerciseEntity,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(e.name) },
        supportingContent = { Text(exerciseSubtitle(e)) },
        overlineContent = if (e.archived) ({ Badge(stringResource(R.string.exercise_archived_label)) }) else null,
        trailingContent = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(
                        text = { Text(stringResource(if (e.archived) R.string.action_unarchive else R.string.action_archive)) },
                        onClick = { menu = false; onArchive() },
                    )
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { menu = false; onDelete() })
                }
            }
        },
        modifier = modifier.clickable(onClick = onClick),
    )
}
