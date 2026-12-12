package be.noulez.body.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import be.noulez.body.core.toLocalDate
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.ExerciseRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.data.repository.toExerciseSession
import be.noulez.body.domain.calc.BmiCalculator
import be.noulez.body.domain.calc.RecordEvent
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.TrainingStats
import be.noulez.body.domain.calc.WeightDeltaCalculator
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.ui.components.DatePoint
import be.noulez.body.ui.exercises.ExerciseMetric
import be.noulez.body.ui.exercises.metricSeries
import be.noulez.body.ui.exercises.metricsFor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

enum class StatsPeriod(val months: Long?) { M1(1), M3(3), M6(6), Y1(12), ALL(null) }

/** Début de la période (inclus) ; `null` = tout l'historique. */
fun StatsPeriod.start(today: LocalDate): LocalDate? = months?.let { today.minusMonths(it) }

data class ExerciseOption(val id: Long, val name: String, val measure: MeasureType)

data class StatsSelection(
    val period: StatsPeriod = StatsPeriod.M3,
    val perWeek: Boolean = false,
    val exerciseId: Long? = null,
    val metric: ExerciseMetric = ExerciseMetric.MAX_WEIGHT,
)

data class StatsState(
    val loading: Boolean = true,
    val selection: StatsSelection = StatsSelection(),
    val weights: List<DatePoint> = emptyList(),
    val weightAverage: List<DatePoint> = emptyList(),
    val bmi: List<DatePoint> = emptyList(),
    val hasHeight: Boolean = false,
    /** Libellés et valeurs du graphique de fréquence. */
    val frequencyLabels: List<LocalDate> = emptyList(),
    val frequencyValues: List<Double> = emptyList(),
    val exerciseOptions: List<ExerciseOption> = emptyList(),
    val exerciseSeries: List<DatePoint> = emptyList(),
    val metrics: List<ExerciseMetric> = emptyList(),
    val sessionVolumes: List<DatePoint> = emptyList(),
    val kpiMonth: Int = 0,
    val kpiStreak: Int = 0,
    val kpiTotal: Int = 0,
    val kpiRecords: Int = 0,
    val recentRecords: List<RecordEvent> = emptyList(),
)

@HiltViewModel
class StatsViewModel @Inject constructor(
    bodyRepository: BodyRepository,
    workoutRepository: WorkoutRepository,
    exerciseRepository: ExerciseRepository,
) : ViewModel() {
    private val selection = MutableStateFlow(StatsSelection())

    private val sessionsFlow = combine(workoutRepository.observeAllPerformances(), exerciseRepository.observeExercises()) { perf, ex ->
        perf.map { it.toExerciseSession() } to ex
    }

    val state: StateFlow<StatsState> = combine(
        selection, bodyRepository.observeWeights(), bodyRepository.observeProfile(), workoutRepository.observeHistory(), sessionsFlow,
    ) { sel, weightsRaw, profile, history, (sessions, exercises) ->
        val today = LocalDate.now()
        val start = sel.period.start(today)
        fun inPeriod(d: LocalDate) = start == null || !d.isBefore(start)

        // Poids : la moyenne mobile est calculée sur toute la série puis filtrée (pas d'effet de bord).
        val allWeights = weightsRaw.sortedBy { it.date }
        val avg = WeightDeltaCalculator.movingAverage(allWeights.map { it.weightKg })
        val weights = allWeights.filter { inPeriod(it.date) }.map { DatePoint(it.date, it.weightKg) }
        val weightAverage = allWeights.indices.filter { inPeriod(allWeights[it].date) }.map { DatePoint(allWeights[it].date, avg[it]) }
        val height = profile?.heightCm
        val bmi = weights.mapNotNull { p -> BmiCalculator.bmi(p.value, height)?.let { DatePoint(p.date, it) } }

        // Fréquence des séances terminées.
        val completed = history.filter { it.workout.status == WorkoutStatus.COMPLETED }
        val dates = completed.map { it.workout.startedAt.toLocalDate() }
        val datesInPeriod = dates.filter { inPeriod(it) }
        val firstDay = start ?: datesInPeriod.minOrNull() ?: today
        val (labels, values) = if (sel.perWeek) {
            val counts = TrainingStats.countPerWeek(datesInPeriod)
            val weeks = generateSequence(TrainingStats.weekStart(firstDay)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(today) }.toList()
            weeks to weeks.map { (counts[it] ?: 0).toDouble() }
        } else {
            val counts = TrainingStats.countPerMonth(datesInPeriod)
            val months = generateSequence(YearMonth.from(firstDay)) { it.plusMonths(1) }.takeWhile { !it.isAfter(YearMonth.from(today)) }.toList()
            months.map { it.atDay(1) } to months.map { (counts[it] ?: 0).toDouble() }
        }

        // Performances par exercice.
        val byExercise = sessions.groupBy { it.exerciseId }
        val options = exercises.filter { byExercise.containsKey(it.id) }.sortedBy { it.name.lowercase() }
            .map { ExerciseOption(it.id, it.name, it.measureType) }
        val chosen = options.firstOrNull { it.id == sel.exerciseId } ?: options.firstOrNull()
        val metrics = metricsFor(chosen?.measure)
        val metric = sel.metric.takeIf { it in metrics } ?: metrics.first()
        val series = chosen?.let { c ->
            metricSeries(byExercise[c.id].orEmpty().filter { inPeriod(it.date) }.sortedBy { it.date }, metric)
        }.orEmpty()

        // Volume par séance.
        val volumes = completed.filter { inPeriod(it.workout.startedAt.toLocalDate()) && it.volume > 0 }
            .sortedBy { it.workout.startedAt }
            .map { DatePoint(it.workout.startedAt.toLocalDate(), it.volume) }

        val records = RecordsCalculator.recordEvents(sessions).filter { inPeriod(it.date) }.sortedByDescending { it.date }

        StatsState(
            loading = false,
            selection = sel.copy(exerciseId = chosen?.id, metric = metric),
            weights = weights, weightAverage = weightAverage, bmi = bmi, hasHeight = height != null,
            frequencyLabels = labels, frequencyValues = values,
            exerciseOptions = options, exerciseSeries = series, metrics = metrics,
            sessionVolumes = volumes,
            kpiMonth = TrainingStats.countInMonth(dates, YearMonth.from(today)),
            kpiStreak = TrainingStats.weekStreak(dates, today),
            kpiTotal = datesInPeriod.size,
            kpiRecords = records.size,
            recentRecords = records.take(5),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsState())

    fun setPeriod(p: StatsPeriod) = selection.update { it.copy(period = p) }
    fun setPerWeek(v: Boolean) = selection.update { it.copy(perWeek = v) }
    fun setExercise(id: Long) = selection.update { it.copy(exerciseId = id) }
    fun setMetric(m: ExerciseMetric) = selection.update { it.copy(metric = m) }
}

