package be.noulez.body.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.ExercisePerformanceRow
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.data.db.entity.WorkoutSummaryRow
import be.noulez.body.data.db.entity.WorkoutWithExercises
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutDao {
    @Insert
    suspend fun insertWorkout(workout: WorkoutLogEntity): Long

    @Update
    suspend fun updateWorkout(workout: WorkoutLogEntity)

    @Delete
    suspend fun deleteWorkout(workout: WorkoutLogEntity)

    @Insert
    suspend fun insertExerciseLog(log: ExerciseLogEntity): Long

    @Delete
    suspend fun deleteExerciseLog(log: ExerciseLogEntity)

    @Update
    suspend fun updateExerciseLog(log: ExerciseLogEntity)

    @Insert
    suspend fun insertSetLog(set: SetLogEntity): Long

    @Insert
    suspend fun insertSetLogs(sets: List<SetLogEntity>)

    @Update
    suspend fun updateSetLog(set: SetLogEntity)

    @Update
    suspend fun updateSetLogs(sets: List<SetLogEntity>)

    @Delete
    suspend fun deleteSetLog(set: SetLogEntity)

    @Query("SELECT * FROM set_logs WHERE id = :id")
    suspend fun getSetLog(id: Long): SetLogEntity?

    @Query("SELECT * FROM set_logs WHERE exerciseLogId = :exerciseLogId ORDER BY position, id")
    suspend fun getSetLogs(exerciseLogId: Long): List<SetLogEntity>

    @Query("SELECT * FROM exercise_logs WHERE id = :id")
    suspend fun getExerciseLog(id: Long): ExerciseLogEntity?

    @Query("SELECT * FROM workout_logs WHERE id = :id")
    suspend fun getWorkout(id: Long): WorkoutLogEntity?

    @Query("SELECT * FROM workout_logs WHERE status = 'IN_PROGRESS' ORDER BY startedAt DESC LIMIT 1")
    fun observeInProgress(): Flow<WorkoutLogEntity?>

    @Query("SELECT * FROM workout_logs WHERE status = 'IN_PROGRESS' ORDER BY startedAt DESC LIMIT 1")
    suspend fun getInProgress(): WorkoutLogEntity?

    @Transaction
    @Query("SELECT * FROM workout_logs WHERE id = :id")
    fun observeWorkoutFull(id: Long): Flow<WorkoutWithExercises?>

    @Transaction
    @Query("SELECT * FROM workout_logs WHERE id = :id")
    suspend fun getWorkoutFull(id: Long): WorkoutWithExercises?

    /** Historique : séances terminées ou abandonnées, avec volume et nombre de séries réalisées. */
    @Query(
        """
        SELECT w.*,
          (SELECT COALESCE(SUM(COALESCE(s.actualWeightKg, 0) * COALESCE(s.actualReps, 0)), 0)
             FROM set_logs s JOIN exercise_logs e ON s.exerciseLogId = e.id
            WHERE e.workoutLogId = w.id AND s.completed = 1 AND s.isWarmup = 0) AS volume,
          (SELECT COUNT(*) FROM set_logs s JOIN exercise_logs e ON s.exerciseLogId = e.id
            WHERE e.workoutLogId = w.id AND s.completed = 1 AND s.isWarmup = 0) AS setCount
        FROM workout_logs w WHERE w.status != 'IN_PROGRESS' ORDER BY w.startedAt DESC
        """,
    )
    fun observeHistory(): Flow<List<WorkoutSummaryRow>>

    @Query("SELECT * FROM workout_logs WHERE status = 'COMPLETED' ORDER BY startedAt DESC")
    fun observeCompleted(): Flow<List<WorkoutLogEntity>>

    @Query(
        """
        SELECT * FROM workout_logs WHERE status = 'COMPLETED' AND sessionId = :sessionId
        AND startedAt < :before ORDER BY startedAt DESC LIMIT 1
        """,
    )
    suspend fun getPreviousCompletedForSession(sessionId: Long, before: Long): WorkoutLogEntity?

    /** Réalisations d'un exercice lors des séances terminées, la plus récente en premier. */
    @Transaction
    @Query(
        """
        SELECT e.*, w.startedAt AS workoutStartedAt, w.sessionId AS workoutSessionId,
               w.sessionNameSnapshot AS workoutSessionName
        FROM exercise_logs e JOIN workout_logs w ON e.workoutLogId = w.id
        WHERE e.exerciseId = :exerciseId AND w.status = 'COMPLETED' AND e.skipped = 0
        ORDER BY w.startedAt DESC, e.id DESC
        """,
    )
    suspend fun getPerformances(exerciseId: Long): List<ExercisePerformanceRow>

    @Transaction
    @Query(
        """
        SELECT e.*, w.startedAt AS workoutStartedAt, w.sessionId AS workoutSessionId,
               w.sessionNameSnapshot AS workoutSessionName
        FROM exercise_logs e JOIN workout_logs w ON e.workoutLogId = w.id
        WHERE e.exerciseId = :exerciseId AND w.status = 'COMPLETED' AND e.skipped = 0
        ORDER BY w.startedAt DESC, e.id DESC
        """,
    )
    fun observePerformances(exerciseId: Long): Flow<List<ExercisePerformanceRow>>

    /** Toutes les réalisations (séances terminées) : statistiques et records. */
    @Transaction
    @Query(
        """
        SELECT e.*, w.startedAt AS workoutStartedAt, w.sessionId AS workoutSessionId,
               w.sessionNameSnapshot AS workoutSessionName
        FROM exercise_logs e JOIN workout_logs w ON e.workoutLogId = w.id
        WHERE w.status = 'COMPLETED' AND e.skipped = 0
        ORDER BY w.startedAt DESC, e.id DESC
        """,
    )
    fun observeAllPerformances(): Flow<List<ExercisePerformanceRow>>

    // --- Liens vers le plan (restauration après « Annuler ») ------------------------------------
    @Query("SELECT id FROM workout_logs WHERE programId = :programId")
    suspend fun workoutIdsForProgram(programId: Long): List<Long>

    @Query("SELECT id FROM workout_logs WHERE sessionId = :sessionId")
    suspend fun workoutIdsForSession(sessionId: Long): List<Long>

    @Query("UPDATE workout_logs SET programId = :programId WHERE id IN (:ids)")
    suspend fun relinkProgram(ids: List<Long>, programId: Long)

    @Query("UPDATE workout_logs SET sessionId = :sessionId WHERE id IN (:ids)")
    suspend fun relinkSession(ids: List<Long>, sessionId: Long)
}
