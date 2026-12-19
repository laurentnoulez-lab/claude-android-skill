package be.noulez.body.domain.usecase

import androidx.room.withTransaction
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.ExerciseDao
import be.noulez.body.data.db.dao.WorkoutDao
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.WorkoutStatus
import javax.inject.Inject

/**
 * Ajoute ponctuellement un exercice à une séance en cours (1.5.0). L'entraînement n'est pas
 * modifié : l'exercice n'existe que dans cette séance (`sessionExerciseId` vide).
 *
 * L'exercice est placé à la fin de la séance avec **une seule série**, que l'utilisateur complète
 * ensuite lui-même (ajout de séries, charge, répétitions ou durée, repos). Valeurs de départ :
 * dernière série de travail réalisée sur cet exercice, sinon valeurs par défaut ; repos par défaut
 * des réglages. Aucune suggestion de progression n'est calculée (pas de plan de référence).
 *
 * @return identifiant de l'exercice de séance créé, ou null (séance terminée, exercice inconnu).
 */
class AddExerciseToWorkoutUseCase @Inject constructor(
    private val db: NoulezDatabase,
    private val exerciseDao: ExerciseDao,
    private val workoutDao: WorkoutDao,
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(workoutId: Long, exerciseId: Long): Long? {
        val exercise = exerciseDao.getById(exerciseId) ?: return null
        val settings = settingsRepository.current()
        val last = workoutDao.getPerformances(exerciseId)
            .filter { it.exerciseLog.workoutLogId != workoutId }
            .maxByOrNull { it.workoutStartedAt }
            ?.sortedSets?.lastOrNull { it.completed && !it.isWarmup }
        val duration = exercise.measureType == MeasureType.DURATION
        val weight = last?.actualWeightKg
        val reps = if (duration) null else last?.actualReps ?: DEFAULT_REPS
        val seconds = if (duration) last?.actualDurationSec ?: DEFAULT_DURATION_SEC else null
        return db.withTransaction {
            val workout = workoutDao.getWorkoutFull(workoutId)
                ?.takeIf { it.workout.status == WorkoutStatus.IN_PROGRESS } ?: return@withTransaction null
            val position = (workout.exercises.maxOfOrNull { it.exerciseLog.position } ?: -1) + 1
            val logId = workoutDao.insertExerciseLog(
                ExerciseLogEntity(
                    workoutLogId = workoutId, exerciseId = exercise.id, exerciseNameSnapshot = exercise.name,
                    measureTypeSnapshot = exercise.measureType, position = position, sessionExerciseId = null,
                    restAfterExerciseSec = settings.defaultRestBetweenExercisesSec,
                ),
            )
            workoutDao.insertSetLog(
                SetLogEntity(
                    exerciseLogId = logId, position = 0,
                    targetWeightKg = weight, targetReps = reps, targetDurationSec = seconds,
                    actualWeightKg = weight, actualReps = reps, actualDurationSec = seconds,
                    restAfterSetSec = settings.defaultRestBetweenSetsSec,
                    // Suggestion = valeur de départ : rien à « appliquer » pour un exercice ajouté.
                    suggestedWeightKg = weight, suggestedReps = reps, suggestedDurationSec = seconds,
                ),
            )
            logId
        }
    }

    companion object {
        const val DEFAULT_REPS = 10
        const val DEFAULT_DURATION_SEC = 30
    }
}
