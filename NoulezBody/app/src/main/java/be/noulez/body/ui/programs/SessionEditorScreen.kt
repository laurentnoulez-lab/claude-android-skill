package be.noulez.body.ui.programs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.SessionExerciseWithDetails
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.exercises.ExerciseEditDialog
import be.noulez.body.ui.exercises.ExercisePickerDialog
import be.noulez.body.ui.exercises.incrementFor
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.rememberFormatter
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Élément de la liste à plat : en-tête d'exercice, série, pied (actions). */
private sealed interface Row_ {
    val key: String
    data class Header(val item: SessionExerciseWithDetails) : Row_ { override val key = "h${item.sessionExercise.id}" }
    data class SetRow(val item: SessionExerciseWithDetails, val set: PlannedSetEntity, val number: Int?) : Row_ {
        override val key = "s${set.id}"
    }
    data class Footer(val item: SessionExerciseWithDetails) : Row_ { override val key = "f${item.sessionExercise.id}" }
}

private fun flatten(items: List<SessionExerciseWithDetails>): List<Row_> = buildList {
    items.forEach { item ->
        add(Row_.Header(item))
        var n = 0
        item.sortedSets.forEach { set -> add(Row_.SetRow(item, set, if (set.isWarmup) null else ++n)) }
        add(Row_.Footer(item))
    }
}

@Composable
fun SessionEditorScreen(
    onBack: () -> Unit,
    onOpenWorkout: (Long) -> Unit,
    onOpenExercise: (Long) -> Unit,
    viewModel: SessionEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    LaunchedEffect(Unit) { viewModel.launcher.openWorkout.collect(onOpenWorkout) }
    LaunchedEffect(state.loading, state.session) { if (!state.loading && state.session == null) onBack() }
    val f = rememberFormatter()

    Scaffold(
        topBar = {
            NoulezTopBar(state.session?.name.orEmpty(), onBack = onBack) {
                if (state.reorderMode) {
                    IconButton(onClick = { viewModel.setReorderMode(false) }) { Icon(Icons.Filled.Check, stringResource(R.string.action_done)) }
                } else {
                    IconButton(onClick = { state.session?.let { viewModel.openDialog(EditorDialog.EditSession(it)) } }) {
                        Icon(Icons.Filled.Edit, stringResource(R.string.session_edit))
                    }
                    if (state.items.size > 1) {
                        IconButton(onClick = { viewModel.setReorderMode(true) }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.editor_reorder_exercises))
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!state.reorderMode) {
                ExtendedFloatingActionButton(
                    onClick = { viewModel.openDialog(EditorDialog.Picker) },
                    icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.editor_add_exercise)) },
                )
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                state.loading -> Unit
                state.items.isEmpty() -> EmptyState(
                    icon = Icons.Filled.FitnessCenter, title = stringResource(R.string.editor_empty_title),
                    body = stringResource(R.string.editor_empty_body), actionLabel = stringResource(R.string.editor_add_exercise),
                    onAction = { viewModel.openDialog(EditorDialog.Picker) },
                )
                state.reorderMode -> ExerciseReorderList(state.items, f, viewModel::reorderExercises)
                else -> EditorList(state, f, viewModel, onOpenExercise)
            }
        }
    }

    EditorDialogs(state, viewModel)
}

@Composable
private fun EditorList(
    state: SessionEditorState,
    f: Formatter,
    viewModel: SessionEditorViewModel,
    onOpenExercise: (Long) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var rows by remember(state.items) { mutableStateOf(flatten(state.items)) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fromIdx = rows.indexOfFirst { it.key == from.key }
        val toIdx = rows.indexOfFirst { it.key == to.key }
        val a = rows.getOrNull(fromIdx) as? Row_.SetRow
        val b = rows.getOrNull(toIdx) as? Row_.SetRow
        // Une série ne peut être déplacée qu'à l'intérieur de son exercice.
        if (a != null && b != null && a.item.sessionExercise.id == b.item.sessionExercise.id) {
            rows = rows.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 160.dp),
    ) {
        items(rows, key = { it.key }) { row ->
            when (row) {
                is Row_.Header -> ExerciseHeader(row.item, f, viewModel, onOpenExercise)
                is Row_.SetRow -> ReorderableItem(reorder, key = row.key) { dragging ->
                    SetRowContent(
                        row, f, dragging,
                        onClick = { viewModel.openDialog(EditorDialog.EditSet(row.item, row.set)) },
                        onDuplicate = { viewModel.duplicateSet(row.set) },
                        onDelete = { viewModel.deleteSet(row.set) },
                        handle = {
                            Icon(
                                Icons.Filled.DragIndicator, stringResource(R.string.action_drag),
                                modifier = Modifier.padding(12.dp).draggableHandle(
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                    onDragStopped = {
                                        val id = row.item.sessionExercise.id
                                        viewModel.reorderSets(id, rows.filterIsInstance<Row_.SetRow>().filter { it.item.sessionExercise.id == id }.map { it.set.id })
                                    },
                                ),
                            )
                        },
                    )
                }
                is Row_.Footer -> ExerciseFooter(row.item, viewModel)
            }
        }
        item(key = "start") {
            Button(
                onClick = viewModel::start, modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 56.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.editor_start_session))
            }
        }
    }
}

@Composable
private fun ExerciseHeader(item: SessionExerciseWithDetails, f: Formatter, viewModel: SessionEditorViewModel, onOpenExercise: (Long) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val se = item.sessionExercise
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable { onOpenExercise(item.exercise.id) }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
            ) {
                Text(item.exercise.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (item.exercise.measureType == MeasureType.DURATION) stringResource(R.string.editor_duration_range, se.durationRangeMinSec, se.durationRangeMaxSec)
                    else stringResource(R.string.editor_rep_range, se.repRangeMin, se.repRangeMax),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(stringResource(R.string.editor_rest_after_exercise, f.rest(se.restAfterExerciseSec)), style = MaterialTheme.typography.bodySmall)
                if (se.notes.isNotBlank()) Text(se.notes, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.editor_exercise_settings)) }, onClick = {
                        menu = false; viewModel.openDialog(EditorDialog.Settings(item))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.editor_apply_all)) }, onClick = {
                        menu = false; viewModel.openDialog(EditorDialog.ApplyAll(item))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.editor_add_identical_sets)) }, onClick = {
                        menu = false; viewModel.openDialog(EditorDialog.AddSets(item))
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = {
                        menu = false; viewModel.duplicateExercise(item)
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = {
                        menu = false; viewModel.removeExercise(item)
                    })
                }
            }
        }
    }
}

@Composable
private fun SetRowContent(
    row: Row_.SetRow,
    f: Formatter,
    dragging: Boolean,
    onClick: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    handle: @Composable () -> Unit,
) {
    val s = row.set
    val label = row.number?.let { stringResource(R.string.editor_set_label, it) } ?: stringResource(R.string.editor_warmup)
    val text = f.setText(s.targetWeightKg, s.targetReps, s.targetDurationSec, row.item.exercise.isBodyweight)
    val rest = stringResource(R.string.editor_rest_after, f.rest(s.restAfterSetSec))
    Surface(
        tonalElevation = if (dragging) 6.dp else 0.dp,
        shadowElevation = if (dragging) 6.dp else 0.dp,
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                handle()
                Row(
                    Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 8.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "$label, $text, $rest" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (row.number == null) Badge(stringResource(R.string.editor_warmup_short))
                    else Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(64.dp))
                    Column(Modifier.weight(1f)) {
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                        Text(rest, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = onDuplicate) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.action_duplicate)) }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete)) }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun ExerciseFooter(item: SessionExerciseWithDetails, viewModel: SessionEditorViewModel) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.addSet(item) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.editor_add_set))
        }
        OutlinedButton(onClick = { viewModel.openDialog(EditorDialog.AddSets(item)) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.editor_add_n_sets))
        }
    }
}

@Composable
private fun ExerciseReorderList(items: List<SessionExerciseWithDetails>, f: Formatter, onReorder: (List<Long>) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var order by remember(items) { mutableStateOf(items) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val a = order.indexOfFirst { it.sessionExercise.id == from.key }
        val b = order.indexOfFirst { it.sessionExercise.id == to.key }
        if (a >= 0 && b >= 0) {
            order = order.toMutableList().apply { add(b, removeAt(a)) }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    LazyColumn(
        state = listState, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(order, key = { it.sessionExercise.id }) { item ->
            ReorderableItem(reorder, key = item.sessionExercise.id) { dragging ->
                Card(
                    elevation = CardDefaults.cardElevation(if (dragging) 8.dp else 0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.DragIndicator, stringResource(R.string.action_drag),
                            modifier = Modifier.padding(16.dp).draggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                onDragStopped = { onReorder(order.map { it.sessionExercise.id }) },
                            ),
                        )
                        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            Text(item.exercise.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                item.sortedSets.joinToString(" · ") { f.setText(it.targetWeightKg, it.targetReps, it.targetDurationSec, item.exercise.isBodyweight) },
                                style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorDialogs(state: SessionEditorState, viewModel: SessionEditorViewModel) {
    val dismiss = { viewModel.openDialog(null) }
    when (val d = state.dialog) {
        null -> Unit
        EditorDialog.Picker -> ExercisePickerDialog(
            exercises = state.exercises, multiSelect = true, onDismiss = dismiss,
            onConfirm = viewModel::addExercises, onCreateRequest = viewModel::requestCreate,
        )
        is EditorDialog.CreateExercise -> ExerciseEditDialog(
            initial = d.exercise, defaultIncrement = { state.settings.incrementFor(it) }, errorRes = d.errorRes,
            onDismiss = dismiss, onSave = viewModel::createExercise,
        )
        is EditorDialog.EditSet -> SetDialog(d.item, d.set, addMode = false, onDismiss = dismiss) { _, set -> viewModel.saveSet(set) }
        is EditorDialog.AddSets -> {
            val template = d.item.sortedSets.lastOrNull { !it.isWarmup } ?: PlannedSetEntity(
                sessionExerciseId = d.item.sessionExercise.id,
                targetReps = if (d.item.exercise.measureType == MeasureType.REPS) 10 else null,
                targetDurationSec = if (d.item.exercise.measureType == MeasureType.DURATION) 30 else null,
                restAfterSetSec = state.settings.defaultRestBetweenSetsSec,
            )
            SetDialog(d.item, template.copy(isWarmup = false), addMode = true, onDismiss = dismiss) { n, set ->
                viewModel.addIdenticalSets(d.item, n, set)
            }
        }
        is EditorDialog.ApplyAll -> ApplyAllDialog(d.item, dismiss) { field, value, warm -> viewModel.applyToAll(d.item, field, value, warm) }
        is EditorDialog.Settings -> ExerciseSettingsDialog(d.item, dismiss, viewModel::saveExerciseSettings)
        is EditorDialog.EditSession -> NameDialog(
            title = stringResource(R.string.session_edit), nameLabel = stringResource(R.string.session_name),
            secondLabel = stringResource(R.string.session_notes), initialName = d.session.name, initialSecond = d.session.notes,
            onDismiss = dismiss, onSave = viewModel::saveSession,
        )
    }
}
