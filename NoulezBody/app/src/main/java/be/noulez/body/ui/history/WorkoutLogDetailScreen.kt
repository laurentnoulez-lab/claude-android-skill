package be.noulez.body.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogWithSets
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.AddExerciseToWorkoutUseCase
import be.noulez.body.domain.usecase.WorkoutSummaryUseCase
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.DateField
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.NumberField
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.StatTile
import be.noulez.body.ui.components.StatTileRow
import be.noulez.body.ui.exercises.ExercisePickerDialog
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.parseDecimal
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.navigation.WorkoutLogDetailRoute
import be.noulez.body.ui.programs.CheckRow
import be.noulez.body.ui.workout.NoteDialog
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DetailDialog {
    data class EditSet(val set: SetLogEntity, val measure: MeasureType) : DetailDialog
    data object Note : DetailDialog
    data object Delete : DetailDialog
    /** Nom, date, heure et durée de la séance (1.6.0). */
    data object EditInfo : DetailDialog
    /** Exercice oublié à ajouter (1.6.0). */
    data object AddExercise : DetailDialog
    /** Confirmation du retrait d'un exercice (1.6.0). */
    data class DeleteExercise(val log: ExerciseLogWithSets) : DetailDialog
}

data class WorkoutDetailState(
    val loading: Boolean = true,
    val workout: WorkoutWithExercises? = null,
    val dialog: DetailDialog? = null,
    val deleted: Boolean = false,
    val exercises: List<ExerciseEntity> = emptyList(),
)

@HiltViewModel
class WorkoutLogDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: WorkoutRepository,
    exerciseRepository: ExerciseRepository,
    private val addExerciseToWorkout: AddExerciseToWorkoutUseCase,
) : MessageViewModel() {
    private val workoutId = savedStateHandle.toRoute<WorkoutLogDetailRoute>().workoutId
    private val dialog = MutableStateFlow<DetailDialog?>(null)
    private val deleted = MutableStateFlow(false)

    val state: StateFlow<WorkoutDetailState> = combine(
        repository.observeWorkout(workoutId), dialog, deleted, exerciseRepository.observeExercises(),
    ) { w, d, del, ex ->
        WorkoutDetailState(false, w, d, del, ex.filter { !it.archived }.sortedBy { it.name.lowercase() })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkoutDetailState())

    fun openDialog(d: DetailDialog?) { dialog.value = d }

    fun saveSet(set: SetLogEntity) = viewModelScope.launch {
        dialog.value = null
        repository.updateSet(set.copy(completedAt = if (set.completed) set.completedAt ?: state.value.workout?.workout?.startedAt else null))
    }

    fun deleteSet(set: SetLogEntity) = viewModelScope.launch {
        dialog.value = null
        repository.deleteSet(set)
        message(R.string.history_set_deleted, undo = { repository.insertSet(set) })
    }

    fun saveNote(text: String) = viewModelScope.launch {
        dialog.value = null
        state.value.workout?.workout?.let { repository.updateWorkout(it.copy(notes = text.trim())) }
    }

    /** Nom, début (date + heure locales) et durée effective corrigés. */
    fun saveInfo(name: String, date: LocalDate, hour: Int, minute: Int, durationMin: Int) = viewModelScope.launch {
        dialog.value = null
        val start = LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (repository.updateWorkoutInfo(workoutId, name, start, durationMin * 60_000L)) message(R.string.history_info_saved)
    }

    /** Série oubliée : copie réalisée de la dernière série, à corriger ensuite. */
    fun addSet(log: ExerciseLogWithSets) = viewModelScope.launch { repository.addHistorySet(log.exerciseLog.id) }

    fun addExercise(exerciseId: Long) = viewModelScope.launch {
        dialog.value = null
        if (addExerciseToWorkout(workoutId, exerciseId, forHistory = true) != null) message(R.string.history_exercise_added)
    }

    fun deleteExercise(log: ExerciseLogWithSets) = viewModelScope.launch {
        dialog.value = null
        if (repository.deleteExerciseFromWorkout(log.exerciseLog.id)) message(R.string.history_exercise_deleted)
    }

    /**
     * Supprime la séance PUIS ferme l'écran. Auparavant l'écran se fermait d'abord : la fermeture
     * annulait le traitement du ViewModel et la suppression pouvait ne jamais être écrite.
     */
    fun deleteWorkout() = viewModelScope.launch {
        dialog.value = null
        withContext(NonCancellable) { repository.deleteWorkout(workoutId) }
        deleted.value = true
    }
}

@Composable
fun WorkoutLogDetailScreen(onBack: () -> Unit, viewModel: WorkoutLogDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val f = rememberFormatter()
    LaunchedEffect(state.loading, state.workout, state.deleted) {
        if (!state.loading && (state.workout == null || state.deleted)) onBack()
    }
    Scaffold(
        topBar = {
            NoulezTopBar(state.workout?.workout?.sessionNameSnapshot.orEmpty(), onBack = onBack) {
                IconButton(onClick = { viewModel.openDialog(DetailDialog.EditInfo) }) { Icon(Icons.Filled.Edit, stringResource(R.string.history_edit_info)) }
                IconButton(onClick = { viewModel.openDialog(DetailDialog.Note) }) { Icon(Icons.AutoMirrored.Filled.Notes, stringResource(R.string.workout_workout_note)) }
                IconButton(onClick = { viewModel.openDialog(DetailDialog.Delete) }) { Icon(Icons.Filled.Delete, stringResource(R.string.action_delete)) }
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val w = state.workout ?: return@Scaffold
        val totals = WorkoutSummaryUseCase.totals(w)
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(f.date(w.workout.startedAt) + " · " + f.time(w.workout.startedAt), style = MaterialTheme.typography.titleMedium)
                    if (w.workout.programNameSnapshot.isNotBlank()) Text(w.workout.programNameSnapshot, style = MaterialTheme.typography.bodyMedium)
                    if (w.workout.status == WorkoutStatus.ABANDONED) Badge(stringResource(R.string.status_abandoned))
                    StatTileRow {
                        StatTile(stringResource(R.string.summary_duration), f.workoutDuration(totals.durationMs), Modifier.weight(1f))
                        StatTile(stringResource(R.string.summary_volume), f.volume(totals.volume), Modifier.weight(1f))
                        StatTile(stringResource(R.string.summary_sets), totals.setCount.toString(), Modifier.weight(1f))
                    }
                    if (w.workout.notes.isNotBlank()) Text(w.workout.notes, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.history_edit_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(w.sortedExercises, key = { it.exerciseLog.id }) { ex -> ExerciseBlock(ex, f, viewModel) }
            item(key = "add-exercise") {
                OutlinedButton(
                    onClick = { viewModel.openDialog(DetailDialog.AddExercise) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.workout_add_exercise))
                }
            }
        }
    }

    when (val d = state.dialog) {
        null -> Unit
        is DetailDialog.EditSet -> EditDoneSetDialog(d.set, d.measure, onDismiss = { viewModel.openDialog(null) }, onSave = viewModel::saveSet, onDelete = { viewModel.deleteSet(d.set) })
        DetailDialog.Note -> NoteDialog(stringResource(R.string.workout_workout_note), state.workout?.workout?.notes.orEmpty(), { viewModel.openDialog(null) }, viewModel::saveNote)
        DetailDialog.Delete -> ConfirmDialog(
            title = stringResource(R.string.history_delete_title), body = stringResource(R.string.history_delete_body),
            confirmLabel = stringResource(R.string.action_delete), onConfirm = viewModel::deleteWorkout, onDismiss = { viewModel.openDialog(null) },
        )
        DetailDialog.EditInfo -> state.workout?.workout?.let { w ->
            EditWorkoutInfoDialog(w, onDismiss = { viewModel.openDialog(null) }, onSave = viewModel::saveInfo)
        }
        DetailDialog.AddExercise -> ExercisePickerDialog(
            exercises = state.exercises, multiSelect = false, onDismiss = { viewModel.openDialog(null) },
            onConfirm = { ids -> ids.firstOrNull()?.let { viewModel.addExercise(it) } ?: viewModel.openDialog(null) },
            onCreateRequest = null,
        )
        is DetailDialog.DeleteExercise -> ConfirmDialog(
            title = stringResource(R.string.history_delete_exercise_title),
            body = stringResource(R.string.history_delete_exercise_body, d.log.exerciseLog.exerciseNameSnapshot),
            confirmLabel = stringResource(R.string.action_delete), onConfirm = { viewModel.deleteExercise(d.log) },
            onDismiss = { viewModel.openDialog(null) },
        )
    }
}

@Composable
private fun ExerciseBlock(ex: ExerciseLogWithSets, f: Formatter, viewModel: WorkoutLogDetailViewModel) {
    SectionCard(title = ex.exerciseLog.exerciseNameSnapshot + if (ex.exerciseLog.skipped) " (" + stringResource(R.string.history_skipped) + ")" else "") {
        var n = 0
        ex.sortedSets.forEach { s ->
            val label = if (s.isWarmup) stringResource(R.string.editor_warmup_short) else stringResource(R.string.editor_set_label, ++n)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { viewModel.openDialog(DetailDialog.EditSet(s, ex.exerciseLog.measureTypeSnapshot)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(0.35f))
                Text(f.performed(s.actualWeightKg, s.actualReps, s.actualDurationSec), modifier = Modifier.weight(0.5f))
                Icon(
                    if (s.completed) Icons.Filled.Check else Icons.Filled.Close,
                    stringResource(if (s.completed) R.string.history_completed else R.string.history_skipped),
                    tint = if (s.completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
            }
        }
        if (ex.exerciseLog.notes.isNotBlank()) Text(ex.exerciseLog.notes, style = MaterialTheme.typography.bodySmall)
        // Corrections : série oubliée, exercice saisi par erreur (1.6.0).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ex.sets.isNotEmpty()) {
                TextButton(onClick = { viewModel.addSet(ex) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.workout_add_set))
                }
            }
            TextButton(onClick = { viewModel.openDialog(DetailDialog.DeleteExercise(ex)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.history_delete_exercise))
            }
        }
    }
}

/** Nom, date, heure de début et durée d'une séance de l'historique (1.6.0). */
@Composable
private fun EditWorkoutInfoDialog(
    workout: WorkoutLogEntity,
    onDismiss: () -> Unit,
    onSave: (name: String, date: LocalDate, hour: Int, minute: Int, durationMin: Int) -> Unit,
) {
    val start = remember(workout.startedAt) { Instant.ofEpochMilli(workout.startedAt).atZone(ZoneId.systemDefault()) }
    var name by rememberSaveable { mutableStateOf(workout.sessionNameSnapshot) }
    var date by rememberSaveable { mutableStateOf(start.toLocalDate()) }
    var hour by rememberSaveable { mutableStateOf(start.hour.toString()) }
    var minute by rememberSaveable { mutableStateOf("%02d".format(start.minute)) }
    var duration by rememberSaveable { mutableStateOf(((workout.activeDurationMs() + 30_000) / 60_000).toString()) }
    val h = hour.toIntOrNull()?.takeIf { it in 0..23 }
    val m = minute.toIntOrNull()?.takeIf { it in 0..59 }
    val d = duration.toIntOrNull()?.takeIf { it in 0..MAX_DURATION_MIN }
    val valid = name.isNotBlank() && h != null && m != null && d != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_edit_info)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.history_info_name)) }, modifier = Modifier.fillMaxWidth(),
                )
                DateField(stringResource(R.string.history_info_date), date, { date = it })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(hour, { hour = it }, stringResource(R.string.history_info_hour), Modifier.weight(1f), decimal = false, isError = h == null)
                    NumberField(minute, { minute = it }, stringResource(R.string.history_info_minute), Modifier.weight(1f), decimal = false, isError = m == null)
                }
                NumberField(duration, { duration = it }, stringResource(R.string.history_info_duration), decimal = false, isError = d == null)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onSave(name, date, h!!, m!!, d!!) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Durée maximale saisissable : 24 h. */
private const val MAX_DURATION_MIN = 24 * 60

@Composable
private fun EditDoneSetDialog(set: SetLogEntity, measure: MeasureType, onDismiss: () -> Unit, onSave: (SetLogEntity) -> Unit, onDelete: () -> Unit) {
    val isDuration = measure == MeasureType.DURATION
    var weight by rememberSaveable { mutableStateOf(set.actualWeightKg?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',') }.orEmpty()) }
    var reps by rememberSaveable { mutableStateOf(set.actualReps?.toString().orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(set.actualDurationSec?.toString().orEmpty()) }
    var completed by rememberSaveable { mutableStateOf(set.completed) }
    val valid = (weight.isBlank() || parseDecimal(weight) != null) && (if (isDuration) duration.toIntOrNull() != null else reps.toIntOrNull() != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.history_edit_set)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                NumberField(weight, { weight = it }, stringResource(R.string.workout_weight), supportingText = stringResource(R.string.editor_weight_hint))
                if (isDuration) NumberField(duration, { duration = it }, stringResource(R.string.workout_duration), decimal = false)
                else NumberField(reps, { reps = it }, stringResource(R.string.workout_reps), decimal = false)
                CheckRow(stringResource(R.string.history_completed), completed) { completed = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    set.copy(
                        actualWeightKg = parseDecimal(weight)?.takeIf { it > 0 },
                        actualReps = if (isDuration) set.actualReps else reps.toIntOrNull(),
                        actualDurationSec = if (isDuration) duration.toIntOrNull() else set.actualDurationSec,
                        completed = completed,
                    ),
                )
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}
