package be.noulez.body.widget

import android.content.Context
import be.noulez.body.core.toLocalDate
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.calc.TrainingStats
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.ui.home.nextSession
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** Séance d'entraînement affichée dans le widget. */
data class WidgetSession(val id: Long, val name: String, val exerciseCount: Int, val suggested: Boolean)

/** Contenu du widget « Entraînement ». */
data class TrainingWidgetData(
    /** Entraînement actif (réglages, sinon le premier non archivé) ; null s'il n'y en a aucun. */
    val programName: String? = null,
    val sessions: List<WidgetSession> = emptyList(),
    /** Séance en cours, à reprendre. */
    val inProgressId: Long? = null,
    val inProgressName: String? = null,
)

/** Contenu du widget « Statistiques ». */
data class StatsWidgetData(
    val monthCount: Int = 0,
    val weekStreak: Int = 0,
    val totalCount: Int = 0,
    val lastWorkoutName: String? = null,
    val lastWorkoutDate: LocalDate? = null,
    val lastWeightKg: Double? = null,
)

/**
 * Données des widgets d'écran d'accueil (1.6.0), lues dans la base comme sur l'accueil de
 * l'application (mêmes règles : entraînement actif, séance suggérée, séances du mois, semaines
 * d'affilée).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WidgetDataLoader @Inject constructor(
    private val programRepository: ProgramRepository,
    private val workoutRepository: WorkoutRepository,
    private val bodyRepository: BodyRepository,
    private val settingsRepository: SettingsRepository,
) {
    fun trainingFlow(): Flow<TrainingWidgetData> {
        val active = combine(programRepository.observePrograms(), settingsRepository.settings) { list, s ->
            val programs = list.map { it.program }.filter { !it.archived }
            programs.firstOrNull { it.id == s.activeProgramId } ?: programs.firstOrNull()
        }.distinctUntilChanged()
        val withSessions = active.flatMapLatest { p ->
            if (p == null) flowOf(null to emptyList()) else programRepository.observeSessionSummaries(p.id).map { p to it }
        }
        return combine(withSessions, workoutRepository.observeHistory(), workoutRepository.observeInProgress()) { (program, summaries), history, inProgress ->
            val ordered = summaries.sortedBy { it.session.position }
            val next = program?.let { nextSession(ordered.map { it.session }, history, it.id) }
            TrainingWidgetData(
                programName = program?.name,
                sessions = ordered.map { WidgetSession(it.session.id, it.session.name, it.exerciseCount, it.session.id == next?.id) },
                inProgressId = inProgress?.id,
                inProgressName = inProgress?.sessionNameSnapshot,
            )
        }.distinctUntilChanged()
    }

    fun statsFlow(today: () -> LocalDate = { LocalDate.now() }): Flow<StatsWidgetData> =
        combine(workoutRepository.observeHistory(), bodyRepository.observeWeights()) { history, weights ->
            val day = today()
            val completed = history.filter { it.workout.status == WorkoutStatus.COMPLETED }
            val dates = completed.map { it.workout.startedAt.toLocalDate() }
            val last = completed.maxByOrNull { it.workout.startedAt }
            StatsWidgetData(
                monthCount = TrainingStats.countInMonth(dates, YearMonth.from(day)),
                weekStreak = TrainingStats.weekStreak(dates, day),
                totalCount = completed.size,
                lastWorkoutName = last?.workout?.sessionNameSnapshot,
                lastWorkoutDate = last?.workout?.startedAt?.toLocalDate(),
                lastWeightKg = weights.maxByOrNull { it.date }?.weightKg,
            )
        }.distinctUntilChanged()

    suspend fun training(): TrainingWidgetData = trainingFlow().first()
    suspend fun stats(): StatsWidgetData = statsFlow().first()
}

/** Délai maximal de la première lecture d'un widget avant de l'afficher avec des valeurs par défaut. */
internal const val WIDGET_INITIAL_LOAD_TIMEOUT_MS = 3_000L

/**
 * Première lecture des données d'un widget, bornée dans le temps et sans exception (1.6.1).
 * Glance affiche « Chargement… » tant que provideContent n'a pas été appelé : une lecture lente
 * ou en échec ne doit jamais bloquer le widget sur cet écran. Les données réelles arrivent
 * ensuite par le flux observé dans le contenu.
 */
internal suspend fun <T> loadInitial(default: T, timeoutMs: Long = WIDGET_INITIAL_LOAD_TIMEOUT_MS, load: suspend () -> T): T =
    try {
        withTimeoutOrNull(timeoutMs) { load() } ?: default
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        default
    }

/** Flux d'un widget qui ne fait jamais échouer l'affichage : une erreur garde la dernière valeur. */
internal fun <T> Flow<T>.safeForWidget(): Flow<T> = catch { }

/** Accès aux dépendances depuis les widgets (hors activité, donc hors injection Hilt directe). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun widgetDataLoader(): WidgetDataLoader
}

fun Context.widgetDataLoader(): WidgetDataLoader =
    EntryPointAccessors.fromApplication(applicationContext, WidgetEntryPoint::class.java).widgetDataLoader()
