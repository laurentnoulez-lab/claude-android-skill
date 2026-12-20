package be.noulez.body.ui.exercises

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExercisePerformanceRow
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.SaveExerciseResult
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.domain.calc.ExerciseSession
import be.noulez.body.domain.calc.PersonalRecords
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.VolumeCalculator
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.ui.components.DatePoint
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.navigation.ExerciseDetailRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Métriques d'évolution d'un exercice. */
enum class ExerciseMetric { MAX_WEIGHT, ONE_RM, VOLUME, BEST_SET, REST, DURATION }

fun ExerciseMetric.value(session: ExerciseSession): Double? = when (this) {
    ExerciseMetric.MAX_WEIGHT -> VolumeCalculator.maxWeight(session.sets)
    ExerciseMetric.ONE_RM -> VolumeCalculator.bestEstimated1Rm(session.sets)
    ExerciseMetric.VOLUME -> VolumeCalculator.volume(session.sets).takeIf { it > 0 }
    ExerciseMetric.BEST_SET -> VolumeCalculator.bestSetVolume(session.sets)
    ExerciseMetric.REST -> VolumeCalculator.averageRest(session.sets)
    ExerciseMetric.DURATION -> VolumeCalculator.bestDuration(session.sets)?.toDouble()
}

/** Série chronologique d'une métrique (une valeur par séance). */
fun metricSeries(sessions: List<ExerciseSession>, metric: ExerciseMetric): List<DatePoint> =
    sessions.sortedBy { it.date }.mapNotNull { s -> metric.value(s)?.let { DatePoint(s.date, it) } }

data class ExerciseDetailState(
    val exercise: ExerciseEntity? = null,
    val performances: List<ExercisePerformanceRow> = emptyList(),
    val records: PersonalRecords = PersonalRecords(),
    val metric: ExerciseMetric = ExerciseMetric.MAX_WEIGHT,
    val chart: List<DatePoint> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val editing: Boolean = false,
    val editError: Int? = null,
)

@HiltViewModel
class ExerciseDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val exerciseRepository: ExerciseRepository,
    workoutRepository: WorkoutRepository,
    settingsRepository: SettingsRepository,
) : MessageViewModel() {
    private val exerciseId = savedStateHandle.toRoute<ExerciseDetailRoute>().exerciseId
    private val metric = MutableStateFlow(ExerciseMetric.MAX_WEIGHT)
    private val editing = MutableStateFlow<Pair<Boolean, Int?>>(false to null)

    val state: StateFlow<ExerciseDetailState> = combine(
        exerciseRepository.observeExercise(exerciseId),
        workoutRepository.observePerformances(exerciseId),
        metric, settingsRepository.settings, editing,
    ) { exercise, perfs, m, settings, edit ->
        val sessions = perfs.map { it.toExerciseSession() }
        val effectiveMetric = if (exercise?.measureType == be.noulez.body.domain.model.MeasureType.DURATION &&
            m in listOf(ExerciseMetric.ONE_RM, ExerciseMetric.BEST_SET)) ExerciseMetric.DURATION else m
        ExerciseDetailState(
            exercise = exercise, performances = perfs, records = RecordsCalculator.records(sessions),
            metric = effectiveMetric, chart = metricSeries(sessions, effectiveMetric), settings = settings,
            editing = edit.first, editError = edit.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseDetailState())

    fun selectMetric(m: ExerciseMetric) { metric.value = m }
    fun startEdit() { editing.value = true to null }
    fun cancelEdit() { editing.value = false to null }

    fun setGuide(guideId: String?) = viewModelScope.launch { exerciseRepository.setGuide(exerciseId, guideId) }

    fun save(e: ExerciseEntity) = viewModelScope.launch {
        when (val r = exerciseRepository.save(e)) {
            is SaveExerciseResult.Saved -> editing.value = false to null
            else -> editing.value = true to r.errorRes()
        }
    }
}
