package be.noulez.body.domain.usecase

import androidx.room.withTransaction
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.ExerciseDao
import be.noulez.body.data.db.dao.WorkoutDao
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.repository.toPerformance
import be.noulez.body.data.repository.toProgressionConfig
import be.noulez.body.domain.progression.ProgressionEngine
import be.noulez.body.domain.progression.ReasonCodec
import be.noulez.body.domain.progression.SetTarget
import javax.inject.Inject

/**
 * Remplace ponctuellement un exercice d'une séance en cours (le programme n'est pas modifié).
 * Les cibles sont recalculées à partir de l'historique du nouvel exercice ; la structure des
 * séries (nombre, repos, échauffements) est conservée.
 */
class ReplaceExerciseUseCase @Inject constructor(
    private val db: NoulezDatabase,
    private val exerciseDao: ExerciseDao,
    private val workoutDao: WorkoutDao,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(exerciseLogId: Long, newExerciseId: Long): Boolean {
        val log = workoutDao.getExerciseLog(exerciseLogId) ?: return false
        val exercise = exerciseDao.getById(newExerciseId) ?: return false
        val sets = workoutDao.getSetLogs(exerciseLogId)
        if (sets.any { it.completed }) return false
        val settings = settingsRepository.current()
        val planned = sets.map {
            SetTarget(
                weightKg = null,
                reps = if (exercise.measureType == be.noulez.body.domain.model.MeasureType.REPS) it.targetReps ?: log.repRangeMin else null,
                durationSec = if (exercise.measureType == be.noulez.body.domain.model.MeasureType.DURATION) it.targetDurationSec ?: log.durationRangeMinSec else null,
                restSec = it.restAfterSetSec,
                isWarmup = it.isWarmup,
            )
        }
        val result = ProgressionEngine(settings.toProgressionConfig()).suggest(
            planned = planned,
            history = workoutDao.getPerformances(newExerciseId).map { it.toPerformance() },
            params = exercise.progressionParams(log.repRangeMin..log.repRangeMax, log.durationRangeMinSec..log.durationRangeMaxSec),
        )
        val reason = ReasonCodec.encode(result.reason)
        db.withTransaction {
            workoutDao.updateExerciseLog(
                log.copy(
                    exerciseId = exercise.id, exerciseNameSnapshot = exercise.name, measureTypeSnapshot = exercise.measureType,
                    skipped = false, suggestionCode = reason.code, suggestionSetNumber = reason.setNumber, suggestionValue = reason.value,
                ),
            )
            sets.forEach { workoutDao.deleteSetLog(it) }
            workoutDao.insertSetLogs(StartWorkoutUseCase.buildSetLogs(exerciseLogId, planned, result, settings.suggestionMode))
        }
        return true
    }
}
