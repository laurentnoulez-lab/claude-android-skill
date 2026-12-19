package be.noulez.body.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.data.db.entity.WorkoutLogEntity

/** Accès « brut » à toutes les tables pour l'export / import complet. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM exercises ORDER BY id") suspend fun exercises(): List<ExerciseEntity>
    @Query("SELECT * FROM programs ORDER BY id") suspend fun programs(): List<ProgramEntity>
    @Query("SELECT * FROM training_sessions ORDER BY id") suspend fun sessions(): List<SessionEntity>
    @Query("SELECT * FROM session_exercises ORDER BY id") suspend fun sessionExercises(): List<SessionExerciseEntity>
    @Query("SELECT * FROM planned_sets ORDER BY id") suspend fun plannedSets(): List<PlannedSetEntity>
    @Query("SELECT * FROM workout_logs ORDER BY id") suspend fun workouts(): List<WorkoutLogEntity>
    @Query("SELECT * FROM exercise_logs ORDER BY id") suspend fun exerciseLogs(): List<ExerciseLogEntity>
    @Query("SELECT * FROM set_logs ORDER BY id") suspend fun setLogs(): List<SetLogEntity>
    @Query("SELECT * FROM user_profile") suspend fun profiles(): List<UserProfileEntity>
    @Query("SELECT * FROM body_weights ORDER BY id") suspend fun weights(): List<BodyWeightEntity>

    @Insert suspend fun insertExercises(items: List<ExerciseEntity>)
    @Insert suspend fun insertPrograms(items: List<ProgramEntity>)
    @Insert suspend fun insertSessions(items: List<SessionEntity>)
    @Insert suspend fun insertSessionExercises(items: List<SessionExerciseEntity>)
    @Insert suspend fun insertPlannedSets(items: List<PlannedSetEntity>)
    @Insert suspend fun insertWorkouts(items: List<WorkoutLogEntity>)
    @Insert suspend fun insertExerciseLogs(items: List<ExerciseLogEntity>)
    @Insert suspend fun insertSetLogs(items: List<SetLogEntity>)
    @Insert suspend fun insertProfiles(items: List<UserProfileEntity>)
    @Insert suspend fun insertWeights(items: List<BodyWeightEntity>)

    // Suppression dans l'ordre inverse des dépendances (enfants d'abord).
    @Query("DELETE FROM set_logs") suspend fun clearSetLogs()
    @Query("DELETE FROM exercise_logs") suspend fun clearExerciseLogs()
    @Query("DELETE FROM workout_logs") suspend fun clearWorkouts()
    @Query("DELETE FROM planned_sets") suspend fun clearPlannedSets()
    @Query("DELETE FROM session_exercises") suspend fun clearSessionExercises()
    @Query("DELETE FROM training_sessions") suspend fun clearSessions()
    @Query("DELETE FROM programs") suspend fun clearPrograms()
    @Query("DELETE FROM exercises") suspend fun clearExercises()
    @Query("DELETE FROM user_profile") suspend fun clearProfiles()
    @Query("DELETE FROM body_weights") suspend fun clearWeights()
}
