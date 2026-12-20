package be.noulez.body.data.repository

import androidx.room.withTransaction
import be.noulez.body.core.toLocalDate
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.WorkoutDao
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.ExercisePerformanceRow
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.db.entity.WorkoutSummaryRow
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.domain.calc.DoneSet
import be.noulez.body.domain.calc.ExerciseSession
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.progression.Performance
import be.noulez.body.domain.progression.PerformedSet
import be.noulez.body.domain.progression.SetTarget
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkoutRepository @Inject constructor(
    private val db: NoulezDatabase,
    private val workoutDao: WorkoutDao,
) {
    fun observeInProgress(): Flow<WorkoutLogEntity?> = workoutDao.observeInProgress()
    fun observeWorkout(id: Long): Flow<WorkoutWithExercises?> = workoutDao.observeWorkoutFull(id)
    suspend fun getWorkout(id: Long): WorkoutWithExercises? = workoutDao.getWorkoutFull(id)
    fun observeHistory(): Flow<List<WorkoutSummaryRow>> = workoutDao.observeHistory()
    fun observeCompleted(): Flow<List<WorkoutLogEntity>> = workoutDao.observeCompleted()
    fun observeAllPerformances(): Flow<List<ExercisePerformanceRow>> = workoutDao.observeAllPerformances()
    fun observePerformances(exerciseId: Long): Flow<List<ExercisePerformanceRow>> = workoutDao.observePerformances(exerciseId)
    suspend fun getPerformances(exerciseId: Long): List<ExercisePerformanceRow> = workoutDao.getPerformances(exerciseId)
    suspend fun getPreviousCompletedForSession(sessionId: Long, before: Long) =
        workoutDao.getPreviousCompletedForSession(sessionId, before)

    suspend fun getSet(id: Long) = workoutDao.getSetLog(id)
    suspend fun updateSet(set: SetLogEntity) = workoutDao.updateSetLog(set)
    suspend fun updateSets(sets: List<SetLogEntity>) = workoutDao.updateSetLogs(sets)
    suspend fun deleteSet(set: SetLogEntity) = workoutDao.deleteSetLog(set)
    suspend fun insertSet(set: SetLogEntity) = workoutDao.insertSetLog(set)
    suspend fun updateExerciseLog(log: ExerciseLogEntity) = workoutDao.updateExerciseLog(log)
    suspend fun getExerciseLog(id: Long) = workoutDao.getExerciseLog(id)
    suspend fun updateWorkout(workout: WorkoutLogEntity) = workoutDao.updateWorkout(workout)

    suspend fun setRestTaken(setId: Long, seconds: Int) {
        workoutDao.getSetLog(setId)?.let { workoutDao.updateSetLog(it.copy(restTakenSec = seconds)) }
    }

    /** Ajoute une série supplémentaire (copie de la dernière) à un exercice en cours. */
    suspend fun addExtraSet(exerciseLogId: Long) = db.withTransaction {
        val sets = workoutDao.getSetLogs(exerciseLogId)
        val last = sets.lastOrNull() ?: return@withTransaction
        workoutDao.insertSetLog(
            last.copy(
                id = 0, position = last.position + 1, completed = false, completedAt = null, restTakenSec = null,
                isWarmup = false, isProgressed = false, rpe = null,
                actualWeightKg = last.actualWeightKg ?: last.targetWeightKg,
                actualReps = last.actualReps ?: last.targetReps,
                actualDurationSec = last.actualDurationSec ?: last.targetDurationSec,
            ),
        )
    }

    /**
     * Supprime une série non validée, à condition qu'il en reste au moins une (sinon rien).
     * @return vrai si la série a été supprimée.
     */
    suspend fun deletePendingSet(setId: Long): Boolean = db.withTransaction {
        val set = workoutDao.getSetLog(setId)?.takeIf { !it.completed } ?: return@withTransaction false
        if (workoutDao.getSetLogs(set.exerciseLogId).size <= 1) return@withTransaction false
        workoutDao.deleteSetLog(set)
        true
    }

    /**
     * Retire de la séance un exercice **ajouté pendant la séance** (sans exercice d'entraînement
     * d'origine) et dont aucune série n'est validée. Les exercices du plan ne sont jamais retirés.
     * @return vrai si l'exercice a été retiré.
     */
    suspend fun removeAddedExercise(exerciseLogId: Long): Boolean = db.withTransaction {
        val log = workoutDao.getExerciseLog(exerciseLogId)?.takeIf { it.sessionExerciseId == null } ?: return@withTransaction false
        if (workoutDao.getSetLogs(log.id).any { it.completed }) return@withTransaction false
        workoutDao.deleteExerciseLog(log)
        workoutDao.getWorkoutFull(log.workoutLogId)?.sortedExercises?.forEachIndexed { index, e ->
            if (e.exerciseLog.position != index) workoutDao.updateExerciseLog(e.exerciseLog.copy(position = index))
        }
        workoutDao.getWorkout(log.workoutLogId)?.takeIf { it.currentExerciseLogId == log.id }
            ?.let { workoutDao.updateWorkout(it.copy(currentExerciseLogId = null)) }
        true
    }

    // --- Correction d'une séance de l'historique (1.6.0) ------------------------------------------

    /** Ajoute une série réalisée (oubliée lors de la saisie), copie de la dernière série de l'exercice. */
    suspend fun addHistorySet(exerciseLogId: Long): Long? = db.withTransaction {
        val log = workoutDao.getExerciseLog(exerciseLogId) ?: return@withTransaction null
        val last = workoutDao.getSetLogs(exerciseLogId).maxByOrNull { it.position } ?: return@withTransaction null
        val startedAt = workoutDao.getWorkout(log.workoutLogId)?.startedAt
        workoutDao.insertSetLog(
            last.copy(
                id = 0, position = last.position + 1, isWarmup = false, isProgressed = false, rpe = null,
                completed = true, completedAt = last.completedAt ?: startedAt, restTakenSec = null,
                actualWeightKg = last.actualWeightKg ?: last.targetWeightKg,
                actualReps = last.actualReps ?: last.targetReps,
                actualDurationSec = last.actualDurationSec ?: last.targetDurationSec,
            ),
        )
    }

    /** Supprime un exercice d'une séance de l'historique, avec ses séries ; les rangs sont recalculés. */
    suspend fun deleteExerciseFromWorkout(exerciseLogId: Long): Boolean = db.withTransaction {
        val log = workoutDao.getExerciseLog(exerciseLogId) ?: return@withTransaction false
        workoutDao.deleteExerciseLog(log)
        workoutDao.getWorkoutFull(log.workoutLogId)?.sortedExercises?.forEachIndexed { index, e ->
            if (e.exerciseLog.position != index) workoutDao.updateExerciseLog(e.exerciseLog.copy(position = index))
        }
        workoutDao.getWorkout(log.workoutLogId)?.takeIf { it.currentExerciseLogId == log.id }
            ?.let { workoutDao.updateWorkout(it.copy(currentExerciseLogId = null)) }
        true
    }

    /**
     * Corrige le nom, le début et la durée d'une séance terminée. La durée saisie devient la durée
     * effective (pauses remises à zéro) ; l'heure de réalisation des séries est décalée d'autant.
     */
    suspend fun updateWorkoutInfo(workoutId: Long, name: String, startedAt: Long, durationMs: Long): Boolean = db.withTransaction {
        val w = workoutDao.getWorkoutFull(workoutId) ?: return@withTransaction false
        if (w.workout.status == WorkoutStatus.IN_PROGRESS || name.isBlank() || durationMs < 0) return@withTransaction false
        val shift = startedAt - w.workout.startedAt
        workoutDao.updateWorkout(
            w.workout.copy(
                sessionNameSnapshot = name.trim(), startedAt = startedAt, endedAt = startedAt + durationMs,
                pausedAt = null, pausedTotalMs = 0,
            ),
        )
        if (shift != 0L) {
            w.exercises.flatMap { it.sets }.filter { it.completedAt != null }
                .forEach { workoutDao.updateSetLog(it.copy(completedAt = it.completedAt!! + shift)) }
        }
        true
    }

    /** Termine la séance ; une pause en cours est clôturée (elle reste exclue de la durée). */
    suspend fun finish(workoutId: Long, status: WorkoutStatus, endedAt: Long = System.currentTimeMillis()) {
        workoutDao.getWorkout(workoutId)?.let { workoutDao.updateWorkout(it.closePause(endedAt).copy(status = status, endedAt = endedAt)) }
    }

    /** Met la séance en pause (sans effet si elle l'est déjà). */
    suspend fun pause(workoutId: Long, now: Long = System.currentTimeMillis()) = db.withTransaction {
        workoutDao.getWorkout(workoutId)?.takeIf { it.status == WorkoutStatus.IN_PROGRESS && it.pausedAt == null }
            ?.let { workoutDao.updateWorkout(it.copy(pausedAt = now)) }
    }

    /** Reprend la séance : la durée de la pause est ajoutée au cumul des pauses. */
    suspend fun resume(workoutId: Long, now: Long = System.currentTimeMillis()) = db.withTransaction {
        workoutDao.getWorkout(workoutId)?.takeIf { it.pausedAt != null }?.let { workoutDao.updateWorkout(it.closePause(now)) }
    }

    /** Mémorise l'exercice affiché (la séance rouvrira dessus). */
    suspend fun setCurrentExercise(workoutId: Long, exerciseLogId: Long) = db.withTransaction {
        workoutDao.getWorkout(workoutId)?.takeIf { it.currentExerciseLogId != exerciseLogId }
            ?.let { workoutDao.updateWorkout(it.copy(currentExerciseLogId = exerciseLogId)) }
    }

    /** Nouvel ordre des exercices d'une séance en cours (le programme n'est pas modifié). */
    suspend fun reorderExercises(workoutId: Long, orderedLogIds: List<Long>) = db.withTransaction {
        val logs = workoutDao.getWorkoutFull(workoutId)?.exercises?.map { it.exerciseLog } ?: return@withTransaction
        val byId = logs.associateBy { it.id }
        // Les exercices absents de la liste (cas théorique) gardent leur rang relatif, à la fin.
        val order = orderedLogIds.filter { it in byId } + logs.sortedBy { it.position }.map { it.id }.filter { it !in orderedLogIds }
        order.forEachIndexed { index, id ->
            val log = byId.getValue(id)
            if (log.position != index) workoutDao.updateExerciseLog(log.copy(position = index))
        }
    }

    suspend fun deleteWorkout(workoutId: Long) {
        workoutDao.getWorkout(workoutId)?.let { workoutDao.deleteWorkout(it) }
    }
}

private fun WorkoutLogEntity.closePause(now: Long): WorkoutLogEntity {
    val started = pausedAt ?: return this
    return copy(pausedAt = null, pausedTotalMs = pausedTotalMs + (now - started).coerceAtLeast(0))
}

// --- Conversions vers les modèles de calcul du domaine -------------------------------------------

fun SetLogEntity.toDoneSet() = DoneSet(
    weightKg = actualWeightKg, reps = actualReps, durationSec = actualDurationSec,
    completed = completed, isWarmup = isWarmup, restTakenSec = restTakenSec,
)

fun SetLogEntity.toPerformedSet() = PerformedSet(
    target = SetTarget(targetWeightKg, targetReps, targetDurationSec, restAfterSetSec, isWarmup),
    actualWeightKg = actualWeightKg, actualReps = actualReps, actualDurationSec = actualDurationSec,
    completed = completed,
)

fun ExercisePerformanceRow.toPerformance() = Performance(workoutStartedAt, sortedSets.map { it.toPerformedSet() })

fun ExercisePerformanceRow.toExerciseSession() = ExerciseSession(
    workoutId = exerciseLog.workoutLogId,
    date = workoutStartedAt.toLocalDate(),
    exerciseId = exerciseLog.exerciseId,
    exerciseName = exerciseLog.exerciseNameSnapshot,
    sets = sortedSets.map { it.toDoneSet() },
)
