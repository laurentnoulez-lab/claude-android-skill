package be.noulez.body.ui.exercises

import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import be.noulez.body.core.matchesSearch
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.SaveExerciseResult
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.defaultIncrementFor
import be.noulez.body.ui.components.MessageViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ExerciseFilters(
    val query: String = "",
    val muscle: MuscleGroup? = null,
    val equipment: Equipment? = null,
    val showArchived: Boolean = false,
)

sealed interface ExerciseDialog {
    data class Edit(val exercise: ExerciseEntity, val errorRes: Int? = null) : ExerciseDialog
    data class HasHistory(val exercise: ExerciseEntity, val count: Int) : ExerciseDialog
    data class UsedInPlans(val exercise: ExerciseEntity, val count: Int) : ExerciseDialog
}

data class ExerciseListState(
    val loading: Boolean = true,
    val all: List<ExerciseEntity> = emptyList(),
    val visible: List<ExerciseEntity> = emptyList(),
    val filters: ExerciseFilters = ExerciseFilters(),
    val settings: AppSettings = AppSettings(),
    val dialog: ExerciseDialog? = null,
)

/** Création / édition d'exercice : logique partagée par les écrans qui l'autorisent. */
fun AppSettings.incrementFor(equipment: Equipment) =
    defaultIncrementFor(equipment, incrementBarbellKg, incrementDumbbellKg, incrementMachineKg)

fun SaveExerciseResult.errorRes(): Int? = when (this) {
    SaveExerciseResult.DuplicateName -> R.string.exercise_error_duplicate
    SaveExerciseResult.BlankName -> R.string.exercise_error_blank
    is SaveExerciseResult.Saved -> null
}

@HiltViewModel
class ExerciseListViewModel @Inject constructor(
    private val repository: ExerciseRepository,
    settingsRepository: SettingsRepository,
) : MessageViewModel() {

    private val filters = MutableStateFlow(ExerciseFilters())
    private val dialog = MutableStateFlow<ExerciseDialog?>(null)

    val state: StateFlow<ExerciseListState> = combine(
        repository.observeExercises(), filters, settingsRepository.settings, dialog,
    ) { all, f, settings, d ->
        val q = f.query.trim()
        ExerciseListState(
            loading = false,
            all = all,
            visible = all.filter { f.showArchived || !it.archived }
                .filter { f.muscle == null || it.muscleGroup == f.muscle }
                .filter { f.equipment == null || it.equipment == f.equipment }
                .filter { matchesSearch(q, it.name) },
            filters = f, settings = settings, dialog = d,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseListState())

    fun onQuery(q: String) = filters.update { it.copy(query = q) }
    fun onMuscle(m: MuscleGroup?) = filters.update { it.copy(muscle = m) }
    fun onEquipment(e: Equipment?) = filters.update { it.copy(equipment = e) }
    fun onToggleArchived() = filters.update { it.copy(showArchived = !it.showArchived) }

    fun newExercise() {
        val s = state.value.settings
        dialog.value = ExerciseDialog.Edit(
            ExerciseEntity(name = "", muscleGroup = MuscleGroup.CHEST, equipment = Equipment.BARBELL, weightIncrementKg = s.incrementFor(Equipment.BARBELL)),
        )
    }

    fun edit(e: ExerciseEntity) { dialog.value = ExerciseDialog.Edit(e) }
    fun dismissDialog() { dialog.value = null }

    fun save(e: ExerciseEntity) = viewModelScope.launch {
        when (val r = repository.save(e)) {
            is SaveExerciseResult.Saved -> dialog.value = null
            else -> dialog.update { (it as? ExerciseDialog.Edit)?.copy(errorRes = r.errorRes()) ?: it }
        }
    }

    fun requestDelete(e: ExerciseEntity) = viewModelScope.launch {
        val usage = repository.usage(e.id)
        dialog.value = when {
            usage.historyCount > 0 -> ExerciseDialog.HasHistory(e, usage.historyCount)
            usage.planUsageCount > 0 -> ExerciseDialog.UsedInPlans(e, usage.planUsageCount)
            else -> { delete(e); null }
        }
    }

    fun confirmDelete(e: ExerciseEntity) {
        dialog.value = null
        delete(e)
    }

    private fun delete(e: ExerciseEntity) = viewModelScope.launch {
        val deleted = repository.delete(e.id) ?: return@launch
        message(R.string.exercise_deleted, e.name, undo = { repository.restore(deleted) })
    }

    fun archive(e: ExerciseEntity, archived: Boolean) = viewModelScope.launch {
        dialog.value = null
        repository.setArchived(e.id, archived)
        if (archived) message(R.string.exercise_archived, e.name, undo = { repository.setArchived(e.id, false) })
    }
}
