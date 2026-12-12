package be.noulez.body.ui.programs

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SessionExerciseWithDetails
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SaveExerciseResult
import be.noulez.body.data.repository.SetField
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.exercises.errorRes
import be.noulez.body.ui.exercises.incrementFor
import be.noulez.body.ui.navigation.SessionEditorRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface EditorDialog {
    data object Picker : EditorDialog
    data class CreateExercise(val exercise: ExerciseEntity, val errorRes: Int? = null) : EditorDialog
    /** Modification d'une série existante. */
    data class EditSet(val item: SessionExerciseWithDetails, val set: PlannedSetEntity) : EditorDialog
    /** Ajout de n séries identiques. */
    data class AddSets(val item: SessionExerciseWithDetails) : EditorDialog
    data class ApplyAll(val item: SessionExerciseWithDetails) : EditorDialog
    data class Settings(val item: SessionExerciseWithDetails) : EditorDialog
    data class EditSession(val session: SessionEntity) : EditorDialog
}

data class SessionEditorState(
    val loading: Boolean = true,
    val session: SessionEntity? = null,
    val items: List<SessionExerciseWithDetails> = emptyList(),
    val exercises: List<ExerciseEntity> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val dialog: EditorDialog? = null,
    val reorderMode: Boolean = false,
)

@HiltViewModel
class SessionEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ProgramRepository,
    private val exerciseRepository: ExerciseRepository,
    private val settingsRepository: SettingsRepository,
    startWorkout: StartWorkoutUseCase,
) : MessageViewModel() {
    val sessionId = savedStateHandle.toRoute<SessionEditorRoute>().sessionId
    private val ui = MutableStateFlow(Pair<EditorDialog?, Boolean>(null, false))
    val launcher = WorkoutLauncher(startWorkout) { message(it) }

    val state: StateFlow<SessionEditorState> = combine(
        repository.observeSession(sessionId),
        repository.observeSessionExercises(sessionId),
        exerciseRepository.observeExercises(),
        settingsRepository.settings,
        ui,
    ) { session, items, exercises, settings, (dialog, reorder) ->
        SessionEditorState(
            loading = false, session = session,
            items = items.sortedBy { it.sessionExercise.position },
            exercises = exercises, settings = settings, dialog = dialog, reorderMode = reorder,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SessionEditorState())

    fun openDialog(d: EditorDialog?) = ui.update { it.copy(first = d) }
    fun setReorderMode(on: Boolean) = ui.update { it.copy(second = on) }

    // --- Exercices ------------------------------------------------------------------------------
    fun addExercises(ids: List<Long>) = viewModelScope.launch {
        openDialog(null)
        val s = settingsRepository.current()
        val byId = exerciseRepository.getExercises(ids).associateBy { it.id }
        repository.addExercisesToSession(
            sessionId, ids.mapNotNull { id -> byId[id]?.let { id to it.measureType } },
            s.defaultRestBetweenSetsSec, s.defaultRestBetweenExercisesSec,
        )
    }

    fun requestCreate(name: String) {
        val s = state.value.settings
        openDialog(
            EditorDialog.CreateExercise(
                ExerciseEntity(name = name, muscleGroup = MuscleGroup.CHEST, equipment = Equipment.BARBELL, weightIncrementKg = s.incrementFor(Equipment.BARBELL)),
            ),
        )
    }

    /** Crée l'exercice dans le registre puis l'ajoute directement à la séance. */
    fun createExercise(e: ExerciseEntity) = viewModelScope.launch {
        when (val r = exerciseRepository.save(e)) {
            is SaveExerciseResult.Saved -> addExercises(listOf(r.id))
            else -> ui.update { (d, m) -> ((d as? EditorDialog.CreateExercise)?.copy(errorRes = r.errorRes()) ?: d) to m }
        }
    }

    fun removeExercise(item: SessionExerciseWithDetails) = viewModelScope.launch {
        val snapshot = repository.deleteSessionExercise(item.sessionExercise.id) ?: return@launch
        message(R.string.editor_exercise_removed, item.exercise.name, undo = { repository.restoreSessionExercise(snapshot) })
    }

    fun duplicateExercise(item: SessionExerciseWithDetails) = viewModelScope.launch { repository.duplicateSessionExercise(item.sessionExercise.id) }

    fun reorderExercises(ids: List<Long>) = viewModelScope.launch { repository.reorderSessionExercises(sessionId, ids) }

    fun saveExerciseSettings(se: SessionExerciseEntity) = viewModelScope.launch {
        openDialog(null)
        repository.updateSessionExercise(se)
    }

    // --- Séries ---------------------------------------------------------------------------------
    fun addSet(item: SessionExerciseWithDetails) = viewModelScope.launch {
        repository.addSet(item.sessionExercise.id, item.exercise.measureType, state.value.settings.defaultRestBetweenSetsSec)
    }

    fun addIdenticalSets(item: SessionExerciseWithDetails, count: Int, template: PlannedSetEntity) = viewModelScope.launch {
        openDialog(null)
        repository.addIdenticalSets(item.sessionExercise.id, count, template)
    }

    fun saveSet(set: PlannedSetEntity) = viewModelScope.launch {
        openDialog(null)
        repository.updateSet(set)
    }

    fun duplicateSet(set: PlannedSetEntity) = viewModelScope.launch { repository.duplicateSet(set.id) }

    fun deleteSet(set: PlannedSetEntity) = viewModelScope.launch {
        val deleted = repository.deleteSet(set.id) ?: return@launch
        message(R.string.editor_set_deleted, undo = { repository.restoreSet(deleted) })
    }

    fun reorderSets(sessionExerciseId: Long, ids: List<Long>) = viewModelScope.launch { repository.reorderSets(sessionExerciseId, ids) }

    fun applyToAll(item: SessionExerciseWithDetails, field: SetField, value: Double?, includeWarmups: Boolean) = viewModelScope.launch {
        openDialog(null)
        repository.applyToAllSets(item.sessionExercise.id, field, value, includeWarmups)
    }

    // --- Séance ---------------------------------------------------------------------------------
    fun saveSession(name: String, notes: String) = viewModelScope.launch {
        openDialog(null)
        state.value.session?.let { repository.updateSession(it.copy(name = name, notes = notes)) }
    }

    fun start() = viewModelScope.launch { launcher.start(sessionId) }
}
