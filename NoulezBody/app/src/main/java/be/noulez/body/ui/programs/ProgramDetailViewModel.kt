package be.noulez.body.ui.programs

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.R
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionSummary
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.navigation.ProgramDetailRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Dialogue ouvert sur l'écran d'un entraînement. */
sealed interface ProgramDetailDialog {
    data object EditProgram : ProgramDetailDialog
    data class EditSession(val session: SessionEntity?) : ProgramDetailDialog
}

data class ProgramDetailState(
    val loading: Boolean = true,
    val program: ProgramEntity? = null,
    val sessions: List<SessionSummary> = emptyList(),
    val dialog: ProgramDetailDialog? = null,
)

@HiltViewModel
class ProgramDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ProgramRepository,
    startWorkout: StartWorkoutUseCase,
) : MessageViewModel() {
    val programId = savedStateHandle.toRoute<ProgramDetailRoute>().programId
    private val dialog = MutableStateFlow<ProgramDetailDialog?>(null)
    val launcher = WorkoutLauncher(startWorkout) { message(it) }

    val state: StateFlow<ProgramDetailState> = combine(
        repository.observeProgram(programId), repository.observeSessionSummaries(programId), dialog,
    ) { p, s, d -> ProgramDetailState(false, p, s, d) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgramDetailState())

    fun openDialog(d: ProgramDetailDialog?) { dialog.value = d }

    fun saveProgram(name: String, description: String) = viewModelScope.launch {
        dialog.value = null
        state.value.program?.let { repository.updateProgram(it.copy(name = name, description = description)) }
    }

    /** Crée ou renomme une séance ; renvoie l'id créé via [onCreated]. */
    fun saveSession(name: String, notes: String, onCreated: (Long) -> Unit) = viewModelScope.launch {
        val d = dialog.value as? ProgramDetailDialog.EditSession ?: return@launch
        dialog.value = null
        if (d.session == null) {
            val id = repository.createSession(programId, name)
            if (notes.isNotBlank()) repository.getSession(id)?.let { repository.updateSession(it.copy(notes = notes)) }
            onCreated(id)
        } else {
            repository.updateSession(d.session.copy(name = name, notes = notes))
        }
    }

    fun duplicateSession(id: Long, suffix: String) = viewModelScope.launch {
        repository.duplicateSession(id, suffix)?.let { message(R.string.session_duplicated) }
    }

    fun deleteSession(s: SessionEntity) = viewModelScope.launch {
        val snapshot = repository.deleteSession(s.id) ?: return@launch
        message(R.string.session_deleted, s.name, undo = { repository.restoreSession(snapshot) })
    }

    fun reorder(ids: List<Long>) = viewModelScope.launch { repository.reorderSessions(programId, ids) }

    fun start(sessionId: Long) = viewModelScope.launch { launcher.start(sessionId) }
}
