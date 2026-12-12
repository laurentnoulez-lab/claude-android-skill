package be.noulez.body.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.ProgramSummary
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SessionExerciseWithDetails
import be.noulez.body.data.db.entity.SessionSummary
import kotlinx.coroutines.flow.Flow

@Dao
interface ProgramDao {
    // --- Entraînements -------------------------------------------------------------------------
    @Query(
        """
        SELECT p.*, (SELECT COUNT(*) FROM training_sessions s WHERE s.programId = p.id) AS sessionCount
        FROM programs p ORDER BY p.archived, p.position, p.id
        """,
    )
    fun observeProgramSummaries(): Flow<List<ProgramSummary>>

    @Query("SELECT * FROM programs ORDER BY archived, position, id")
    suspend fun getPrograms(): List<ProgramEntity>

    @Query("SELECT * FROM programs WHERE id = :id")
    fun observeProgram(id: Long): Flow<ProgramEntity?>

    @Query("SELECT * FROM programs WHERE id = :id")
    suspend fun getProgram(id: Long): ProgramEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM programs")
    suspend fun maxProgramPosition(): Int

    @Insert
    suspend fun insertProgram(program: ProgramEntity): Long

    @Update
    suspend fun updateProgram(program: ProgramEntity)

    @Update
    suspend fun updatePrograms(programs: List<ProgramEntity>)

    @Delete
    suspend fun deleteProgram(program: ProgramEntity)

    // --- Séances ---------------------------------------------------------------------------------
    @Query(
        """
        SELECT s.*, (SELECT COUNT(*) FROM session_exercises e WHERE e.sessionId = s.id) AS exerciseCount
        FROM training_sessions s WHERE s.programId = :programId ORDER BY s.position, s.id
        """,
    )
    fun observeSessionSummaries(programId: Long): Flow<List<SessionSummary>>

    @Query("SELECT * FROM training_sessions WHERE programId = :programId ORDER BY position, id")
    suspend fun getSessions(programId: Long): List<SessionEntity>

    @Query("SELECT * FROM training_sessions WHERE programId = :programId ORDER BY position, id")
    fun observeSessions(programId: Long): Flow<List<SessionEntity>>

    @Query("SELECT * FROM training_sessions WHERE id = :id")
    fun observeSession(id: Long): Flow<SessionEntity?>

    @Query("SELECT * FROM training_sessions WHERE id = :id")
    suspend fun getSession(id: Long): SessionEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM training_sessions WHERE programId = :programId")
    suspend fun maxSessionPosition(programId: Long): Int

    @Insert
    suspend fun insertSession(session: SessionEntity): Long

    @Update
    suspend fun updateSession(session: SessionEntity)

    @Update
    suspend fun updateSessions(sessions: List<SessionEntity>)

    @Delete
    suspend fun deleteSession(session: SessionEntity)

    // --- Exercices de séance ----------------------------------------------------------------------
    @Transaction
    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId ORDER BY position, id")
    fun observeSessionExercises(sessionId: Long): Flow<List<SessionExerciseWithDetails>>

    @Transaction
    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId ORDER BY position, id")
    suspend fun getSessionExercises(sessionId: Long): List<SessionExerciseWithDetails>

    @Transaction
    @Query("SELECT * FROM session_exercises WHERE exerciseId = :exerciseId")
    suspend fun getSessionExercisesForExercise(exerciseId: Long): List<SessionExerciseWithDetails>

    @Query("SELECT * FROM session_exercises WHERE id = :id")
    suspend fun getSessionExercise(id: Long): SessionExerciseEntity?

    @Query("SELECT COALESCE(MAX(position), -1) FROM session_exercises WHERE sessionId = :sessionId")
    suspend fun maxSessionExercisePosition(sessionId: Long): Int

    @Insert
    suspend fun insertSessionExercise(sessionExercise: SessionExerciseEntity): Long

    @Update
    suspend fun updateSessionExercise(sessionExercise: SessionExerciseEntity)

    @Update
    suspend fun updateSessionExercises(sessionExercises: List<SessionExerciseEntity>)

    @Delete
    suspend fun deleteSessionExercise(sessionExercise: SessionExerciseEntity)

    @Query("UPDATE session_exercises SET planUpdatedAt = :timestamp WHERE id = :id")
    suspend fun touchSessionExercise(id: Long, timestamp: Long)

    // --- Séries planifiées -------------------------------------------------------------------------
    @Query("SELECT * FROM planned_sets WHERE sessionExerciseId = :sessionExerciseId ORDER BY position, id")
    suspend fun getPlannedSets(sessionExerciseId: Long): List<PlannedSetEntity>

    @Query("SELECT * FROM planned_sets WHERE id = :id")
    suspend fun getPlannedSet(id: Long): PlannedSetEntity?

    @Insert
    suspend fun insertPlannedSet(set: PlannedSetEntity): Long

    @Insert
    suspend fun insertPlannedSets(sets: List<PlannedSetEntity>)

    @Update
    suspend fun updatePlannedSet(set: PlannedSetEntity)

    @Update
    suspend fun updatePlannedSets(sets: List<PlannedSetEntity>)

    @Delete
    suspend fun deletePlannedSet(set: PlannedSetEntity)
}
