package be.noulez.body.ui.workout

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogWithSets
import be.noulez.body.data.db.entity.ExercisePerformanceRow
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.domain.calc.PersonalRecords
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.roundTo
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.ReplaceExerciseUseCase
import be.noulez.body.timer.RestTimerManager
import be.noulez.body.timer.RestTimerState
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.navigation.ActiveWorkoutRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

/** Champ d'une série modifiable en séance. */
enum class SetValueField { WEIGHT, REPS, DURATION, RPE }

/** Historique d'un exercice antérieur à la séance en cours. */
data class ExerciseContext(
    val last: ExercisePerformanceRow? = null,
    val records: PersonalRecords = PersonalRecords(),
)

sealed interface WorkoutDialog {
    data class Value(val set: SetLogEntity, val field: SetValueField, val decimal: Boolean) : WorkoutDialog
    data class ExerciseNote(val log: ExerciseLogWithSets) : WorkoutDialog
    data object WorkoutNote : WorkoutDialog
    data class Replace(val log: ExerciseLogWithSets) : WorkoutDialog
    data object Finish : WorkoutDialog
    data object Abandon : WorkoutDialog
}

/** Chronomètre d'une série en durée (horloge `elapsedRealtime`). */
data class Chrono(val setId: Long, val startElapsed: Long)

data class ActiveWorkoutState(
    val loading: Boolean = true,
    val workout: WorkoutWithExercises? = null,
    val exercises: Map<Long, ExerciseEntity> = emptyMap(),
    val context: Map<Long, ExerciseContext> = emptyMap(),
    val settings: AppSettings = AppSettings(),
    val timer: RestTimerState = RestTimerState(),
    val dialog: WorkoutDialog? = null,
    val chrono: Chrono? = null,
)

sealed interface WorkoutEvent {
    data class GoToExercise(val index: Int) : WorkoutEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActiveWorkoutViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val workoutRepository: WorkoutRepository,
    exerciseRepository: ExerciseRepository,
    settingsRepository: SettingsRepository,
    private val timer: RestTimerManager,
    private val replaceExercise: ReplaceExerciseUseCase,
) : MessageViewModel() {
    val workoutId = savedStateHandle.toRoute<ActiveWorkoutRoute>().workoutId
    private val dialog = MutableStateFlow<WorkoutDialog?>(null)
    private val chrono = MutableStateFlow<Chrono?>(null)
    private val events = Channel<WorkoutEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()
    /** Sérialise les écritures pour éviter qu'un double appui ne perde une modification. */
    private val writeLock = Mutex()

    private val workoutFlow = workoutRepository.observeWorkout(workoutId)

    /** Dernière réalisation et records de chaque exercice, recalculés si la liste d'exercices change. */
    private val contextFlow = workoutFlow.filterNotNull()
        .map { w -> w.workout.startedAt to w.exercises.map { it.exerciseLog.exerciseId }.distinct().sorted() }
        .distinctUntilChanged()
        .mapLatest { (startedAt, ids) ->
            ids.associateWith { id ->
                val before = workoutRepository.getPerformances(id).filter { it.workoutStartedAt < startedAt }
                ExerciseContext(
                    last = before.maxByOrNull { it.workoutStartedAt },
                    records = RecordsCalculator.records(before.map { it.toExerciseSession() }),
                )
            }
        }
        .onStart { emit(emptyMap()) }

    private val base = combine(
        workoutFlow, exerciseRepository.observeExercises(), contextFlow, settingsRepository.settings,
    ) { w, ex, ctx, s -> Triple(w, ex.associateBy { it.id }, ctx) to s }

    val state: StateFlow<ActiveWorkoutState> = combine(base, timer.state, dialog, chrono) { (t, s), timerState, d, c ->
        ActiveWorkoutState(
            loading = false, workout = t.first, exercises = t.second, context = t.third, settings = s,
            timer = timerState.takeIf { it.workoutId == workoutId || it.workoutId == null } ?: RestTimerState(),
            dialog = d, chrono = c,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveWorkoutState())

    fun openDialog(d: WorkoutDialog?) { dialog.value = d }

    private fun exerciseOf(set: SetLogEntity): Pair<ExerciseLogWithSets, ExerciseEntity?>? {
        val s = state.value
        val log = s.workout?.exercises?.firstOrNull { it.exerciseLog.id == set.exerciseLogId } ?: return null
        return log to s.exercises[log.exerciseLog.exerciseId]
    }

    private fun write(block: suspend () -> Unit) = viewModelScope.launch { writeLock.withLock { block() } }

    /** Toujours repartir de la version en base pour ne pas écraser une modification concurrente. */
    private fun updateSet(id: Long, transform: (SetLogEntity) -> SetLogEntity) = write {
        workoutRepository.getSet(id)?.let { workoutRepository.updateSet(transform(it)) }
    }

    // --- Steppers et saisie directe ---------------------------------------------------------------
    fun step(set: SetLogEntity, field: SetValueField, direction: Int) {
        val increment = exerciseOf(set)?.second?.weightIncrementKg ?: 2.5
        updateSet(set.id) { s ->
            when (field) {
                SetValueField.WEIGHT -> s.copy(actualWeightKg = ((s.actualWeightKg ?: 0.0) + direction * increment).coerceAtLeast(0.0).roundTo(2))
                SetValueField.REPS -> s.copy(actualReps = ((s.actualReps ?: 0) + direction).coerceAtLeast(0))
                SetValueField.DURATION -> s.copy(actualDurationSec = ((s.actualDurationSec ?: 0) + direction * DURATION_STEP).coerceAtLeast(0))
                SetValueField.RPE -> s.copy(rpe = ((s.rpe ?: 7) + direction).coerceIn(1, 10))
            }
        }
    }

    fun setValue(set: SetLogEntity, field: SetValueField, value: Double?) {
        dialog.value = null
        updateSet(set.id) { s ->
            when (field) {
                SetValueField.WEIGHT -> s.copy(actualWeightKg = value?.roundTo(2))
                SetValueField.REPS -> s.copy(actualReps = value?.toInt())
                SetValueField.DURATION -> s.copy(actualDurationSec = value?.toInt())
                SetValueField.RPE -> s.copy(rpe = value?.toInt()?.coerceIn(1, 10))
            }
        }
    }

    // --- Validation d'une série --------------------------------------------------------------------
    fun toggleDone(set: SetLogEntity, nextLabel: (ExerciseLogWithSets, Int) -> String) {
        if (set.completed) {
            if (timer.state.value.setLogId == set.id) timer.stop(recordRest = false)
            updateSet(set.id) { it.copy(completed = false, completedAt = null, restTakenSec = null) }
            return
        }
        if (chrono.value?.setId == set.id) chrono.value = null
        val workout = state.value.workout ?: return
        val ordered = workout.sortedExercises
        val exIndex = ordered.indexOfFirst { it.exerciseLog.id == set.exerciseLogId }
        val current = ordered.getOrNull(exIndex) ?: return
        val remainingHere = current.sortedSets.filter { !it.completed && it.id != set.id }
        val nextExercise = ordered.drop(exIndex + 1).firstOrNull { !it.exerciseLog.skipped && it.sets.any { s -> !s.completed } }

        write {
            workoutRepository.getSet(set.id)?.let {
                workoutRepository.updateSet(it.copy(completed = true, completedAt = System.currentTimeMillis()))
            }
        }
        // Repos : entre séries si l'exercice continue, sinon repos après l'exercice (s'il en reste un).
        when {
            remainingHere.isNotEmpty() -> {
                val next = remainingHere.first()
                timer.start(set.restAfterSetSec, set.id, workoutId, nextLabel(current, current.sortedSets.indexOf(next)))
            }
            nextExercise != null -> {
                timer.start(current.exerciseLog.restAfterExerciseSec, set.id, workoutId, nextLabel(nextExercise, -1))
                viewModelScope.launch { events.send(WorkoutEvent.GoToExercise(ordered.indexOf(nextExercise))) }
            }
            else -> timer.stop(recordRest = true)
        }
    }

    // --- Chronomètre (exercices en durée) ----------------------------------------------------------
    fun startChrono(set: SetLogEntity) { chrono.value = Chrono(set.id, SystemClock.elapsedRealtime()) }

    /** Arrête le chrono : la durée mesurée devient la durée réalisée (la série reste à cocher). */
    fun stopChrono() {
        val c = chrono.value ?: return
        chrono.value = null
        val sec = ((SystemClock.elapsedRealtime() - c.startElapsed) / 1000).toInt()
        updateSet(c.setId) { it.copy(actualDurationSec = sec) }
    }

    // --- Minuteur ---------------------------------------------------------------------------------
    fun adjustRest(delta: Int) = timer.adjust(delta)
    fun skipRest() = timer.skip()
    fun clearFinished() = timer.clearFinishedFlag()

    // --- Actions sur l'exercice -------------------------------------------------------------------
    fun addSet(log: ExerciseLogWithSets) = write { workoutRepository.addExtraSet(log.exerciseLog.id) }

    fun setSkipped(log: ExerciseLogWithSets, skipped: Boolean) = write {
        workoutRepository.getExerciseLog(log.exerciseLog.id)?.let { workoutRepository.updateExerciseLog(it.copy(skipped = skipped)) }
        if (skipped) {
            val index = state.value.workout?.sortedExercises?.indexOfFirst { it.exerciseLog.id == log.exerciseLog.id } ?: -1
            if (index >= 0) events.send(WorkoutEvent.GoToExercise(index + 1))
        }
    }

    fun replace(log: ExerciseLogWithSets, newExerciseId: Long) = write {
        dialog.value = null
        if (!replaceExercise(log.exerciseLog.id, newExerciseId)) message(R.string.workout_replace_impossible)
    }

    fun saveExerciseNote(log: ExerciseLogWithSets, note: String) = write {
        dialog.value = null
        workoutRepository.getExerciseLog(log.exerciseLog.id)?.let { workoutRepository.updateExerciseLog(it.copy(notes = note.trim())) }
    }

    fun saveWorkoutNote(note: String) = write {
        dialog.value = null
        state.value.workout?.workout?.let { workoutRepository.updateWorkout(it.copy(notes = note.trim())) }
    }

    /** Mode « affichage seul » : reprend les valeurs proposées pour les séries non validées. */
    fun applySuggestions(log: ExerciseLogWithSets) = write {
        val updated = log.sets.filter { !it.completed }.map {
            it.copy(
                targetWeightKg = it.suggestedWeightKg ?: it.targetWeightKg, actualWeightKg = it.suggestedWeightKg ?: it.actualWeightKg,
                targetReps = it.suggestedReps ?: it.targetReps, actualReps = it.suggestedReps ?: it.actualReps,
                targetDurationSec = it.suggestedDurationSec ?: it.targetDurationSec,
                actualDurationSec = it.suggestedDurationSec ?: it.actualDurationSec,
                restAfterSetSec = it.suggestedRestSec ?: it.restAfterSetSec,
            )
        }
        workoutRepository.updateSets(updated)
    }

    // --- Fin de séance ----------------------------------------------------------------------------
    fun finish() = write {
        dialog.value = null
        chrono.value = null
        timer.stop(recordRest = true)
        // La navigation suit le statut en base (source unique de vérité).
        workoutRepository.finish(workoutId, WorkoutStatus.COMPLETED)
    }

    fun abandon() = write {
        dialog.value = null
        chrono.value = null
        timer.stop(recordRest = false)
        workoutRepository.finish(workoutId, WorkoutStatus.ABANDONED)
    }

    companion object {
        const val DURATION_STEP = 5
    }
}

/** Unité de mesure d'un exercice de séance (snapshot, valable même si l'exercice a changé depuis). */
val ExerciseLogWithSets.isDuration get() = exerciseLog.measureTypeSnapshot == MeasureType.DURATION
