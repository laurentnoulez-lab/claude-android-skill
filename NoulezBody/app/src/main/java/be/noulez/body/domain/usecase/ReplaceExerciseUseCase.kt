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
 *
 * Si des séries sont déjà validées (ex. machine prise en cours d'exercice), elles restent
 * attribuées à l'exercice d'origine et seules les séries restantes passent au nouvel exercice,
 * inséré juste après.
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
        val allSets = workoutDao.getSetLogs(exerciseLogId)
        val sets = allSets.filter { !it.completed }
        if (sets.isEmpty()) return false
        val partial = sets.size < allSets.size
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
            val replaced = log.copy(
                exerciseId = exercise.id, exerciseNameSnapshot = exercise.name, measureTypeSnapshot = exercise.measureType,
                skipped = false, suggestionCode = reason.code, suggestionSetNumber = reason.setNumber, suggestionValue = reason.value,
            )
            val targetLogId = if (partial) {
                // Décale les exercices suivants pour insérer le remplaçant juste après l'original.
                workoutDao.getWorkoutFull(log.workoutLogId)?.exercises
                    ?.map { it.exerciseLog }?.filter { it.position > log.position }
                    ?.forEach { workoutDao.updateExerciseLog(it.copy(position = it.position + 1)) }
                workoutDao.insertExerciseLog(replaced.copy(id = 0, position = log.position + 1, notes = ""))
            } else {
                workoutDao.updateExerciseLog(replaced)
                exerciseLogId
            }
            sets.forEach { workoutDao.deleteSetLog(it) }
            // Les repos adaptés pendant la séance sont conservés.
            workoutDao.insertSetLogs(
                StartWorkoutUseCase.buildSetLogs(targetLogId, planned, result, settings.suggestionMode)
                    .mapIndexed { i, set -> set.copy(restOverrideSec = sets.getOrNull(i)?.restOverrideSec) },
            )
        }
        return true
    }
}
