package be.noulez.body.domain.usecase

import androidx.room.withTransaction
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.ProgramDao
import be.noulez.body.data.db.dao.WorkoutDao
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.toPerformance
import be.noulez.body.data.repository.toProgressionConfig
import be.noulez.body.domain.model.SuggestionMode
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.model.allowsAddedLoad
import be.noulez.body.domain.progression.ExerciseParams
import be.noulez.body.domain.progression.ProgressionEngine
import be.noulez.body.domain.progression.ProgressionResult
import be.noulez.body.domain.progression.ReasonCodec
import be.noulez.body.domain.progression.SetTarget
import javax.inject.Inject

sealed interface StartWorkoutResult {
    data class Started(val workoutId: Long) : StartWorkoutResult
    data class AlreadyInProgress(val workoutId: Long) : StartWorkoutResult
    /** La séance ne contient aucun exercice : rien à démarrer. */
    data object SessionEmpty : StartWorkoutResult
    data object SessionNotFound : StartWorkoutResult
}

/** Paramètres de progression d'un exercice du registre. */
fun ExerciseEntity.progressionParams(repRange: IntRange, durationRange: IntRange) = ExerciseParams(
    measureType = measureType,
    incrementKg = weightIncrementKg,
    allowsAddedLoad = allowsAddedLoad(isBodyweight, equipment, muscleGroup),
    maxWeightKg = maxWeightKg,
    repRange = repRange,
    durationRange = durationRange,
)

/**
 * Démarre une séance : crée l'historique (snapshots des noms et cibles) et pré-remplit chaque
 * série avec les cibles du jour proposées par le [ProgressionEngine].
 */
class StartWorkoutUseCase @Inject constructor(
    private val db: NoulezDatabase,
    private val programDao: ProgramDao,
    private val workoutDao: WorkoutDao,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(sessionId: Long, now: Long = System.currentTimeMillis()): StartWorkoutResult {
        workoutDao.getInProgress()?.let { return StartWorkoutResult.AlreadyInProgress(it.id) }
        val session = programDao.getSession(sessionId) ?: return StartWorkoutResult.SessionNotFound
        val program = programDao.getProgram(session.programId)
        val settings = settingsRepository.current()
        val engine = ProgressionEngine(settings.toProgressionConfig())

        val sessionExercises = programDao.getSessionExercises(sessionId)
        if (sessionExercises.isEmpty()) return StartWorkoutResult.SessionEmpty
        val plans = sessionExercises.map { se ->
            val performances = workoutDao.getPerformances(se.exercise.id)
            val sameSession = performances.filter { it.workoutSessionId == sessionId }
            val history = sameSession.ifEmpty { performances }
            val planned = se.sortedSets.map {
                SetTarget(it.targetWeightKg, it.targetReps, it.targetDurationSec, it.restAfterSetSec, it.isWarmup)
            }
            val params = se.exercise.progressionParams(
                se.sessionExercise.repRangeMin..se.sessionExercise.repRangeMax,
                se.sessionExercise.durationRangeMinSec..se.sessionExercise.durationRangeMaxSec,
            )
            val result = engine.suggest(
                planned = planned,
                history = history.map { it.toPerformance() },
                params = params,
                planUpdatedAt = if (sameSession.isNotEmpty()) se.sessionExercise.planUpdatedAt else null,
            )
            Triple(se, planned, result)
        }

        val workoutId = db.withTransaction {
            val wid = workoutDao.insertWorkout(
                WorkoutLogEntity(
                    programId = program?.id, sessionId = session.id,
                    programNameSnapshot = program?.name.orEmpty(), sessionNameSnapshot = session.name,
                    startedAt = now, status = WorkoutStatus.IN_PROGRESS,
                ),
            )
            plans.forEachIndexed { index, (se, planned, result) ->
                val reason = ReasonCodec.encode(result.reason)
                val logId = workoutDao.insertExerciseLog(
                    ExerciseLogEntity(
                        workoutLogId = wid, exerciseId = se.exercise.id, exerciseNameSnapshot = se.exercise.name,
                        measureTypeSnapshot = se.exercise.measureType, position = index,
                        sessionExerciseId = se.sessionExercise.id,
                        restAfterExerciseSec = se.sessionExercise.restAfterExerciseSec,
                        repRangeMin = se.sessionExercise.repRangeMin, repRangeMax = se.sessionExercise.repRangeMax,
                        durationRangeMinSec = se.sessionExercise.durationRangeMinSec,
                        durationRangeMaxSec = se.sessionExercise.durationRangeMaxSec,
                        suggestionCode = reason.code, suggestionSetNumber = reason.setNumber, suggestionValue = reason.value,
                    ),
                )
                workoutDao.insertSetLogs(buildSetLogs(logId, planned, result, settings.suggestionMode))
            }
            wid
        }
        return StartWorkoutResult.Started(workoutId)
    }

    /**
     * Séance libre (1.6.0) : non liée à un entraînement, sans exercice au départ. L'utilisateur
     * ajoute ses exercices, séries et repos en cours de séance (voir [AddExerciseToWorkoutUseCase]).
     */
    suspend fun startFree(name: String, now: Long = System.currentTimeMillis()): StartWorkoutResult {
        workoutDao.getInProgress()?.let { return StartWorkoutResult.AlreadyInProgress(it.id) }
        val id = workoutDao.insertWorkout(
            WorkoutLogEntity(
                programId = null, sessionId = null, programNameSnapshot = "", sessionNameSnapshot = name,
                startedAt = now, status = WorkoutStatus.IN_PROGRESS,
            ),
        )
        return StartWorkoutResult.Started(id)
    }

    companion object {
        /** Construit les séries du jour : cibles = suggestions (mode auto) ou plan (affichage seul). */
        fun buildSetLogs(
            exerciseLogId: Long,
            planned: List<SetTarget>,
            result: ProgressionResult,
            mode: SuggestionMode,
        ): List<SetLogEntity> = result.targets.mapIndexed { i, suggested ->
            val target = if (mode == SuggestionMode.AUTO_APPLY) suggested else planned.getOrElse(i) { suggested }
            SetLogEntity(
                exerciseLogId = exerciseLogId, position = i,
                targetWeightKg = target.weightKg, targetReps = target.reps, targetDurationSec = target.durationSec,
                actualWeightKg = target.weightKg, actualReps = target.reps, actualDurationSec = target.durationSec,
                restAfterSetSec = target.restSec, isWarmup = target.isWarmup,
                suggestedWeightKg = suggested.weightKg, suggestedReps = suggested.reps,
                suggestedDurationSec = suggested.durationSec, suggestedRestSec = suggested.restSec,
                isProgressed = i in result.changedIndices,
            )
        }
    }
}
