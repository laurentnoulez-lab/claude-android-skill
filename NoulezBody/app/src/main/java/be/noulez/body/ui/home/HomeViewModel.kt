package be.noulez.body.ui.home

import androidx.lifecycle.viewModelScope
import be.noulez.body.core.toLocalDate
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.db.entity.WorkoutSummaryRow
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.domain.calc.RecordEvent
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.TrainingStats
import be.noulez.body.domain.calc.WeightDeltaCalculator
import be.noulez.body.domain.calc.WeightDeltas
import be.noulez.body.domain.calc.WeightPoint
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.usecase.StartWorkoutUseCase
import be.noulez.body.timer.RestTimerManager
import be.noulez.body.timer.RestTimerState
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.programs.WorkoutLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

data class NextSession(val program: ProgramEntity, val session: SessionEntity)

data class HomeState(
    val loading: Boolean = true,
    val inProgress: WorkoutLogEntity? = null,
    val next: NextSession? = null,
    val hasPrograms: Boolean = false,
    val lastWorkout: WorkoutSummaryRow? = null,
    val deltas: WeightDeltas? = null,
    val weightTrend: List<Double> = emptyList(),
    val monthCount: Int = 0,
    val streak: Int = 0,
    val records: List<RecordEvent> = emptyList(),
)

/**
 * Prochaine séance : celle qui suit, dans l'ordre du programme, la dernière séance terminée de ce
 * programme (on revient à la première après la dernière) ; la première si aucune n'a été faite.
 */
fun nextSession(sessions: List<SessionEntity>, history: List<WorkoutSummaryRow>, programId: Long): SessionEntity? {
    val ordered = sessions.sortedBy { it.position }
    if (ordered.isEmpty()) return null
    val last = history.filter { it.workout.programId == programId && it.workout.status == WorkoutStatus.COMPLETED }
        .maxByOrNull { it.workout.startedAt } ?: return ordered.first()
    val index = ordered.indexOfFirst { it.id == last.workout.sessionId }
    return if (index < 0) ordered.first() else ordered[(index + 1) % ordered.size]
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val programRepository: ProgramRepository,
    workoutRepository: WorkoutRepository,
    bodyRepository: BodyRepository,
    settingsRepository: SettingsRepository,
    startWorkout: StartWorkoutUseCase,
    timer: RestTimerManager,
) : MessageViewModel() {
    /** Minuteur de repos : il continue de tourner quand on quitte l'écran de séance. */
    val timer: StateFlow<RestTimerState> = timer.state
    val launcher = WorkoutLauncher(startWorkout) { message(it) }

    /** Entraînement actif : celui des réglages, sinon le premier non archivé. */
    private val activeProgram: Flow<ProgramEntity?> = combine(programRepository.observePrograms(), settingsRepository.settings) { list, s ->
        val active = list.map { it.program }.filter { !it.archived }
        active.firstOrNull { it.id == s.activeProgramId } ?: active.firstOrNull()
    }

    private val programPart = combine(
        activeProgram.flatMapLatest { p -> if (p == null) flowOf(null to emptyList()) else programRepository.observeSessions(p.id).map { p to it } },
        programRepository.observePrograms().map { it.isNotEmpty() },
    ) { a, b -> a to b }

    private val records = workoutRepository.observeAllPerformances().map { perf ->
        RecordsCalculator.recordEvents(perf.map { it.toExerciseSession() }).sortedByDescending { it.date }.take(3)
    }

    val state: StateFlow<HomeState> = combine(
        workoutRepository.observeInProgress(), programPart, workoutRepository.observeHistory(),
        combine(bodyRepository.observeWeights(), bodyRepository.observeProfile()) { w, p -> w to p }, records,
    ) { inProgress, (prog, hasPrograms), history, (weights, profile), rec ->
        val (program, sessions) = prog
        val today = LocalDate.now()
        val completed = history.filter { it.workout.status == WorkoutStatus.COMPLETED }
        val dates = completed.map { it.workout.startedAt.toLocalDate() }
        val points = weights.map { WeightPoint(it.date, it.weightKg) }.sortedBy { it.date }
        HomeState(
            loading = false,
            inProgress = inProgress,
            next = program?.let { p -> nextSession(sessions, history, p.id)?.let { NextSession(p, it) } },
            hasPrograms = hasPrograms,
            lastWorkout = completed.firstOrNull(),
            deltas = WeightDeltaCalculator.compute(points, profile?.heightCm),
            weightTrend = points.takeLast(30).map { it.weightKg },
            monthCount = TrainingStats.countInMonth(dates, YearMonth.from(today)),
            streak = TrainingStats.weekStreak(dates, today),
            records = rec,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun start(sessionId: Long) = viewModelScope.launch { launcher.start(sessionId) }

    /** Démarre une séance libre (exercices choisis en cours de séance). */
    fun startFree(name: String) = viewModelScope.launch { launcher.startFree(name) }
}
