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
import be.noulez.body.domain.usecase.AddExerciseToWorkoutUseCase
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
enum class SetValueField { WEIGHT, REPS, DURATION, RPE, REST }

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
    /** Choix d'un exercice à ajouter à la séance (1.5.0). */
    data object AddExercise : WorkoutDialog
    /** Confirmation du retrait d'un exercice ajouté pendant la séance. */
    data class RemoveExercise(val log: ExerciseLogWithSets) : WorkoutDialog
    data object Reorder : WorkoutDialog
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
    data class GoToExercise(val exerciseLogId: Long) : WorkoutEvent
}

/** Libellé d'une série tel qu'affiché sur sa carte (« Série 2 », « Échauff. »), pour « Ensuite : … ». */
fun interface SetLabeler {
    fun label(exercise: ExerciseLogWithSets, set: SetLogEntity?): String
}

/** Exercice suivant à réaliser : après [fromIndex], puis en reprenant au début (ordre libre). */
fun nextExerciseToDo(ordered: List<ExerciseLogWithSets>, fromIndex: Int, justCompletedSetId: Long? = null): ExerciseLogWithSets? {
    fun hasWork(e: ExerciseLogWithSets) = !e.exerciseLog.skipped && e.sets.any { !it.completed && it.id != justCompletedSetId }
    val after = ordered.drop(fromIndex + 1) + ordered.take(fromIndex.coerceAtLeast(0))
    return after.firstOrNull { hasWork(it) }
}

/** Exercice sur lequel rouvrir la séance : le dernier affiché, sinon le premier qui reste à faire. */
fun resumeExerciseId(workout: WorkoutWithExercises): Long? {
    val ordered = workout.sortedExercises
    workout.workout.currentExerciseLogId?.takeIf { id -> ordered.any { it.exerciseLog.id == id } }?.let { return it }
    return (ordered.firstOrNull { !it.exerciseLog.skipped && it.sets.any { s -> !s.completed } } ?: ordered.firstOrNull())?.exerciseLog?.id
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ActiveWorkoutViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val workoutRepository: WorkoutRepository,
    exerciseRepository: ExerciseRepository,
    private val timer: RestTimerManager,
    private val replaceExercise: ReplaceExerciseUseCase,
    private val addExerciseToWorkout: AddExerciseToWorkoutUseCase,
    private val settingsRepository: SettingsRepository,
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
                SetValueField.REST -> s.withRest(s.effectiveRestSec + direction * REST_STEP)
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
                SetValueField.REST -> if (value == null) s.copy(restOverrideSec = null) else s.withRest(value.toInt())
            }
        }
    }

    // --- Validation d'une série --------------------------------------------------------------------
    fun toggleDone(set: SetLogEntity, labeler: SetLabeler) {
        if (set.completed) {
            if (timer.state.value.setLogId == set.id) timer.stop(recordRest = false)
            updateSet(set.id) { it.copy(completed = false, completedAt = null, restTakenSec = null) }
            return
        }
        if (chrono.value?.setId == set.id) chrono.value = null
        val workout = state.value.workout ?: return
        if (workout.workout.isPaused) return
        val ordered = workout.sortedExercises
        val exIndex = ordered.indexOfFirst { it.exerciseLog.id == set.exerciseLogId }
        val current = ordered.getOrNull(exIndex) ?: return
        val remainingHere = current.sortedSets.filter { !it.completed && it.id != set.id }
        val nextExercise = nextExerciseToDo(ordered, exIndex, set.id).takeIf { remainingHere.isEmpty() }

        write {
            workoutRepository.getSet(set.id)?.let {
                workoutRepository.updateSet(it.copy(completed = true, completedAt = System.currentTimeMillis()))
            }
        }
        // Repos : celui de la série validée si l'exercice continue ; au changement d'exercice, celui
        // de la DERNIÈRE série de l'exercice terminé (règle demandée par l'utilisateur).
        when {
            remainingHere.isNotEmpty() -> {
                val fresh = current.sets.first { it.id == set.id }
                timer.start(fresh.effectiveRestSec, set.id, workoutId, labeler.label(current, remainingHere.first()))
            }
            nextExercise != null -> {
                val lastSet = current.sortedSets.last()
                val nextSet = nextExercise.sortedSets.firstOrNull { !it.completed }
                timer.start(lastSet.effectiveRestSec, set.id, workoutId, labeler.label(nextExercise, nextSet))
                viewModelScope.launch { events.send(WorkoutEvent.GoToExercise(nextExercise.exerciseLog.id)) }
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

    /** Coupe / rétablit la sonnerie de fin de repos (réglage conservé ; la vibration reste). */
    fun toggleSound() = viewModelScope.launch { settingsRepository.update { it.copy(timerSound = !it.timerSound) } }

    // --- Pause / reprise de la séance -------------------------------------------------------------
    /** Pause : le chrono de séance et le repos en cours sont figés jusqu'à la reprise. */
    fun pause() = write {
        stopChrono()
        timer.pause()
        workoutRepository.pause(workoutId)
    }

    fun resume() = write {
        workoutRepository.resume(workoutId)
        timer.resume()
    }

    /** Exercice affiché (mémorisé pour rouvrir la séance au même endroit). */
    fun onExerciseShown(exerciseLogId: Long) = write { workoutRepository.setCurrentExercise(workoutId, exerciseLogId) }

    /** Nouvel ordre des exercices restants (le programme n'est pas modifié). */
    fun reorder(orderedLogIds: List<Long>) = write {
        dialog.value = null
        workoutRepository.reorderExercises(workoutId, orderedLogIds)
    }

    // --- Actions sur l'exercice -------------------------------------------------------------------
    fun addSet(log: ExerciseLogWithSets) = write { workoutRepository.addExtraSet(log.exerciseLog.id) }

    /** Supprime une série non validée (il en reste toujours au moins une). */
    fun deleteSet(set: SetLogEntity) = write {
        if (chrono.value?.setId == set.id) chrono.value = null
        workoutRepository.deletePendingSet(set.id)
    }

    /**
     * Ajoute un exercice à la fin de la séance, avec une série à compléter, et l'affiche.
     * L'entraînement (le plan) n'est pas modifié.
     */
    fun addExercise(exerciseId: Long) = write {
        dialog.value = null
        val logId = addExerciseToWorkout(workoutId, exerciseId)
        // Pas de message de confirmation : il masquerait « Ajouter une série » ; l'exercice affiché
        // porte le badge « Ajouté pendant la séance ».
        if (logId == null) message(R.string.workout_add_exercise_impossible)
        else events.send(WorkoutEvent.GoToExercise(logId))
    }

    /** Retire un exercice ajouté pendant la séance (aucune série validée). */
    fun removeExercise(log: ExerciseLogWithSets) = write {
        dialog.value = null
        if (!workoutRepository.removeAddedExercise(log.exerciseLog.id)) message(R.string.workout_remove_exercise_impossible)
    }

    fun setSkipped(log: ExerciseLogWithSets, skipped: Boolean) = write {
        workoutRepository.getExerciseLog(log.exerciseLog.id)?.let { workoutRepository.updateExerciseLog(it.copy(skipped = skipped)) }
        if (skipped) {
            val ordered = state.value.workout?.sortedExercises.orEmpty()
            val index = ordered.indexOfFirst { it.exerciseLog.id == log.exerciseLog.id }
            if (index >= 0) nextExerciseToDo(ordered, index)?.let { events.send(WorkoutEvent.GoToExercise(it.exerciseLog.id)) }
        }
    }

    fun replace(log: ExerciseLogWithSets, newExerciseId: Long) = write {
        dialog.value = null
        val partial = log.sets.any { it.completed }
        if (!replaceExercise(log.exerciseLog.id, newExerciseId)) {
            message(R.string.workout_replace_impossible)
        } else if (partial) {
            // Le remplaçant est inséré juste après : on l'affiche.
            workoutRepository.getWorkout(workoutId)?.sortedExercises
                ?.firstOrNull { it.exerciseLog.position == log.exerciseLog.position + 1 }
                ?.let { events.send(WorkoutEvent.GoToExercise(it.exerciseLog.id)) }
        }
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
        stopChrono()
        if (discardIfEmpty()) return@write
        timer.stop(recordRest = true)
        // La navigation suit le statut en base (source unique de vérité).
        workoutRepository.finish(workoutId, WorkoutStatus.COMPLETED)
    }

    fun abandon() = write {
        dialog.value = null
        chrono.value = null
        if (discardIfEmpty()) return@write
        timer.stop(recordRest = false)
        workoutRepository.finish(workoutId, WorkoutStatus.ABANDONED)
    }

    /**
     * Séance sans aucun exercice (séance libre à laquelle rien n'a été ajouté) : rien à enregistrer,
     * elle est supprimée au lieu d'apparaître dans l'historique. L'écran se ferme (séance introuvable).
     */
    private suspend fun discardIfEmpty(): Boolean {
        val w = workoutRepository.getWorkout(workoutId) ?: return false
        if (w.exercises.isNotEmpty()) return false
        timer.stop(recordRest = false)
        workoutRepository.deleteWorkout(workoutId)
        return true
    }

    companion object {
        const val DURATION_STEP = 5
        const val REST_STEP = 15
        const val MAX_REST_SEC = 900
    }
}

/** Repos adapté en séance ; revenir à la valeur prévue efface l'adaptation. */
private fun SetLogEntity.withRest(seconds: Int): SetLogEntity {
    val v = seconds.coerceIn(0, ActiveWorkoutViewModel.MAX_REST_SEC)
    return copy(restOverrideSec = v.takeIf { it != restAfterSetSec })
}

/** Exercice ajouté pendant la séance (absent de l'entraînement d'origine), 1.5.0. */
val ExerciseLogWithSets.isAddedDuringWorkout get() = exerciseLog.sessionExerciseId == null

/** Unité de mesure d'un exercice de séance (snapshot, valable même si l'exercice a changé depuis). */
val ExerciseLogWithSets.isDuration get() = exerciseLog.measureTypeSnapshot == MeasureType.DURATION
