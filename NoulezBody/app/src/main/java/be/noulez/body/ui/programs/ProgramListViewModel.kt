package be.noulez.body.ui.programs

import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.ProgramSummary
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.ui.components.MessageViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProgramListState(
    val loading: Boolean = true,
    val active: List<ProgramSummary> = emptyList(),
    val archived: List<ProgramSummary> = emptyList(),
    val activeProgramId: Long? = null,
    /** Programme en cours d'édition (id 0 = création). */
    val editing: ProgramEntity? = null,
)

@HiltViewModel
class ProgramListViewModel @Inject constructor(
    private val repository: ProgramRepository,
    private val settingsRepository: SettingsRepository,
) : MessageViewModel() {
    private val editing = MutableStateFlow<ProgramEntity?>(null)

    val state: StateFlow<ProgramListState> = combine(repository.observePrograms(), settingsRepository.settings, editing) { list, s, e ->
        ProgramListState(
            loading = false,
            active = list.filter { !it.program.archived },
            archived = list.filter { it.program.archived },
            activeProgramId = s.activeProgramId,
            editing = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgramListState())

    fun create() { editing.value = ProgramEntity(name = "") }
    fun edit(p: ProgramEntity) { editing.value = p }
    fun dismiss() { editing.value = null }

    fun save(name: String, description: String) = viewModelScope.launch {
        val current = editing.value ?: return@launch
        editing.value = null
        if (current.id == 0L) {
            val id = repository.createProgram(name, description)
            // Le premier entraînement créé devient l'entraînement actif.
            if (settingsRepository.current().activeProgramId == null) settingsRepository.update { it.copy(activeProgramId = id) }
        } else {
            repository.updateProgram(current.copy(name = name, description = description))
        }
    }

    fun duplicate(id: Long, suffix: String) = viewModelScope.launch {
        repository.duplicateProgram(id, suffix)?.let { message(R.string.program_duplicated) }
    }

    fun setArchived(p: ProgramEntity, archived: Boolean) = viewModelScope.launch { repository.setProgramArchived(p.id, archived) }

    fun setActive(p: ProgramEntity) = viewModelScope.launch {
        settingsRepository.update { it.copy(activeProgramId = p.id) }
        message(R.string.program_now_active, p.name)
    }

    fun delete(p: ProgramEntity) = viewModelScope.launch {
        val snapshot = repository.deleteProgram(p.id) ?: return@launch
        message(R.string.program_deleted, p.name, undo = { repository.restoreProgram(snapshot) })
    }

    fun reorder(ids: List<Long>) = viewModelScope.launch { repository.reorderPrograms(ids + state.value.archived.map { it.program.id }) }
}
