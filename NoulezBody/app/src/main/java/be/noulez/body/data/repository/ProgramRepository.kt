package be.noulez.body.data.repository

import androidx.room.withTransaction
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.ProgramDao
import be.noulez.body.data.db.dao.WorkoutDao
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.ProgramSummary
import be.noulez.body.data.db.entity.SessionEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SessionExerciseWithDetails
import be.noulez.body.data.db.entity.SessionSummary
import be.noulez.body.domain.model.MeasureType
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Copies complètes pour « Annuler » une suppression. */
data class SessionExerciseSnapshot(val sessionExercise: SessionExerciseEntity, val sets: List<PlannedSetEntity>)
data class SessionSnapshot(val session: SessionEntity, val exercises: List<SessionExerciseSnapshot>, val workoutIds: List<Long>)
data class ProgramSnapshot(val program: ProgramEntity, val sessions: List<SessionSnapshot>, val workoutIds: List<Long>)

/** Champ modifiable en masse sur toutes les séries d'un exercice. */
enum class SetField { WEIGHT, REPS, DURATION, REST }

@Singleton
class ProgramRepository @Inject constructor(
    private val db: NoulezDatabase,
    private val programDao: ProgramDao,
    private val workoutDao: WorkoutDao,
) {
    private fun now() = System.currentTimeMillis()

    // ============================== Entraînements ==============================================
    fun observePrograms(): Flow<List<ProgramSummary>> = programDao.observeProgramSummaries()
    fun observeProgram(id: Long): Flow<ProgramEntity?> = programDao.observeProgram(id)
    suspend fun getProgram(id: Long) = programDao.getProgram(id)
    suspend fun getPrograms() = programDao.getPrograms()

    suspend fun createProgram(name: String, description: String): Long =
        programDao.insertProgram(
            ProgramEntity(
                name = name.trim(), description = description.trim(), createdAt = now(),
                position = programDao.maxProgramPosition() + 1,
            ),
        )

    suspend fun updateProgram(program: ProgramEntity) = programDao.updateProgram(program.copy(name = program.name.trim()))

    suspend fun setProgramArchived(id: Long, archived: Boolean) {
        programDao.getProgram(id)?.let { programDao.updateProgram(it.copy(archived = archived)) }
    }

    suspend fun reorderPrograms(orderedIds: List<Long>) = db.withTransaction {
        val byId = programDao.getPrograms().associateBy { it.id }
        programDao.updatePrograms(orderedIds.mapIndexedNotNull { i, id -> byId[id]?.copy(position = i) })
    }

    suspend fun deleteProgram(id: Long): ProgramSnapshot? = db.withTransaction {
        val program = programDao.getProgram(id) ?: return@withTransaction null
        val snapshot = ProgramSnapshot(
            program = program,
            sessions = programDao.getSessions(id).map { snapshotSession(it) },
            workoutIds = workoutDao.workoutIdsForProgram(id),
        )
        programDao.deleteProgram(program)
        snapshot
    }

    suspend fun restoreProgram(snapshot: ProgramSnapshot) = db.withTransaction {
        programDao.insertProgram(snapshot.program)
        snapshot.sessions.forEach { insertSessionSnapshot(it) }
        if (snapshot.workoutIds.isNotEmpty()) workoutDao.relinkProgram(snapshot.workoutIds, snapshot.program.id)
    }

    /** Duplique un entraînement complet (séances, exercices, séries). */
    suspend fun duplicateProgram(id: Long, copySuffix: String): Long? = db.withTransaction {
        val program = programDao.getProgram(id) ?: return@withTransaction null
        val newId = programDao.insertProgram(
            program.copy(
                id = 0, name = "${program.name} $copySuffix", createdAt = now(), archived = false,
                position = programDao.maxProgramPosition() + 1,
            ),
        )
        programDao.getSessions(id).forEach { s -> copySession(s, newId, s.name, s.position) }
        newId
    }

    // ============================== Séances ====================================================
    fun observeSessionSummaries(programId: Long): Flow<List<SessionSummary>> = programDao.observeSessionSummaries(programId)
    fun observeSessions(programId: Long): Flow<List<SessionEntity>> = programDao.observeSessions(programId)
    fun observeSession(id: Long): Flow<SessionEntity?> = programDao.observeSession(id)
    suspend fun getSession(id: Long) = programDao.getSession(id)
    suspend fun getSessions(programId: Long) = programDao.getSessions(programId)

    suspend fun createSession(programId: Long, name: String): Long =
        programDao.insertSession(
            SessionEntity(programId = programId, name = name.trim(), position = programDao.maxSessionPosition(programId) + 1),
        )

    suspend fun updateSession(session: SessionEntity) = programDao.updateSession(session.copy(name = session.name.trim()))

    suspend fun reorderSessions(programId: Long, orderedIds: List<Long>) = db.withTransaction {
        val byId = programDao.getSessions(programId).associateBy { it.id }
        programDao.updateSessions(orderedIds.mapIndexedNotNull { i, id -> byId[id]?.copy(position = i) })
    }

    suspend fun deleteSession(id: Long): SessionSnapshot? = db.withTransaction {
        val session = programDao.getSession(id) ?: return@withTransaction null
        val snapshot = snapshotSession(session)
        programDao.deleteSession(session)
        snapshot
    }

    suspend fun restoreSession(snapshot: SessionSnapshot) = db.withTransaction { insertSessionSnapshot(snapshot) }

    suspend fun duplicateSession(id: Long, copySuffix: String): Long? = db.withTransaction {
        val session = programDao.getSession(id) ?: return@withTransaction null
        val newId = copySession(session, session.programId, "${session.name} $copySuffix", programDao.maxSessionPosition(session.programId) + 1)
        newId
    }

    private suspend fun snapshotSession(session: SessionEntity) = SessionSnapshot(
        session = session,
        exercises = programDao.getSessionExercises(session.id).map { SessionExerciseSnapshot(it.sessionExercise, it.sets) },
        workoutIds = workoutDao.workoutIdsForSession(session.id),
    )

    private suspend fun insertSessionSnapshot(snapshot: SessionSnapshot) {
        programDao.insertSession(snapshot.session)
        snapshot.exercises.forEach {
            programDao.insertSessionExercise(it.sessionExercise)
            programDao.insertPlannedSets(it.sets)
        }
        if (snapshot.workoutIds.isNotEmpty()) workoutDao.relinkSession(snapshot.workoutIds, snapshot.session.id)
    }

    private suspend fun copySession(session: SessionEntity, programId: Long, name: String, position: Int): Long {
        val newSessionId = programDao.insertSession(session.copy(id = 0, programId = programId, name = name, position = position))
        programDao.getSessionExercises(session.id).forEach { se ->
            copySessionExercise(se, newSessionId, se.sessionExercise.position)
        }
        return newSessionId
    }

    private suspend fun copySessionExercise(se: SessionExerciseWithDetails, sessionId: Long, position: Int): Long {
        val newSeId = programDao.insertSessionExercise(
            se.sessionExercise.copy(id = 0, sessionId = sessionId, position = position, planUpdatedAt = now()),
        )
        programDao.insertPlannedSets(se.sets.map { it.copy(id = 0, sessionExerciseId = newSeId) })
        return newSeId
    }

    // ============================== Exercices de séance ========================================
    fun observeSessionExercises(sessionId: Long): Flow<List<SessionExerciseWithDetails>> =
        programDao.observeSessionExercises(sessionId)

    suspend fun getSessionExercises(sessionId: Long) = programDao.getSessionExercises(sessionId)

    /** Ajoute des exercices du registre à une séance, avec 3 séries par défaut chacun. */
    suspend fun addExercisesToSession(
        sessionId: Long,
        exercises: List<Pair<Long, MeasureType>>,
        restBetweenSetsSec: Int,
        restAfterExerciseSec: Int,
    ) = db.withTransaction {
        var position = programDao.maxSessionExercisePosition(sessionId) + 1
        exercises.forEach { (exerciseId, measure) ->
            val seId = programDao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId, exerciseId = exerciseId, position = position++,
                    restAfterExerciseSec = restAfterExerciseSec, planUpdatedAt = now(),
                ),
            )
            programDao.insertPlannedSets(
                (0 until DEFAULT_SET_COUNT).map { i ->
                    PlannedSetEntity(
                        sessionExerciseId = seId, position = i,
                        targetReps = if (measure == MeasureType.REPS) DEFAULT_REPS else null,
                        targetDurationSec = if (measure == MeasureType.DURATION) DEFAULT_DURATION_SEC else null,
                        restAfterSetSec = restBetweenSetsSec,
                    )
                },
            )
        }
    }

    suspend fun updateSessionExercise(se: SessionExerciseEntity) =
        programDao.updateSessionExercise(se.copy(planUpdatedAt = now()))

    suspend fun deleteSessionExercise(id: Long): SessionExerciseSnapshot? = db.withTransaction {
        val se = programDao.getSessionExercise(id) ?: return@withTransaction null
        val snapshot = SessionExerciseSnapshot(se, programDao.getPlannedSets(id))
        programDao.deleteSessionExercise(se)
        snapshot
    }

    suspend fun restoreSessionExercise(snapshot: SessionExerciseSnapshot) = db.withTransaction {
        programDao.insertSessionExercise(snapshot.sessionExercise)
        programDao.insertPlannedSets(snapshot.sets)
    }

    suspend fun duplicateSessionExercise(id: Long): Long? = db.withTransaction {
        val se = programDao.getSessionExercise(id) ?: return@withTransaction null
        val all = programDao.getSessionExercises(se.sessionId)
        val source = all.first { it.sessionExercise.id == id }
        // Insère la copie juste après l'original.
        val shifted = all.filter { it.sessionExercise.position > se.position }
            .map { it.sessionExercise.copy(position = it.sessionExercise.position + 1) }
        programDao.updateSessionExercises(shifted)
        copySessionExercise(source, se.sessionId, se.position + 1)
    }

    suspend fun reorderSessionExercises(sessionId: Long, orderedIds: List<Long>) = db.withTransaction {
        val byId = programDao.getSessionExercises(sessionId).associateBy { it.sessionExercise.id }
        programDao.updateSessionExercises(orderedIds.mapIndexedNotNull { i, id -> byId[id]?.sessionExercise?.copy(position = i) })
    }

    // ============================== Séries planifiées ==========================================
    private suspend fun touch(sessionExerciseId: Long) = programDao.touchSessionExercise(sessionExerciseId, now())

    /** Ajoute une série copiée sur la dernière (ou une série par défaut). */
    suspend fun addSet(sessionExerciseId: Long, measure: MeasureType, defaultRest: Int) = db.withTransaction {
        val sets = programDao.getPlannedSets(sessionExerciseId)
        val last = sets.lastOrNull { !it.isWarmup } ?: sets.lastOrNull()
        val template = last?.copy(id = 0, isWarmup = false) ?: PlannedSetEntity(
            sessionExerciseId = sessionExerciseId,
            targetReps = if (measure == MeasureType.REPS) DEFAULT_REPS else null,
            targetDurationSec = if (measure == MeasureType.DURATION) DEFAULT_DURATION_SEC else null,
            restAfterSetSec = defaultRest,
        )
        programDao.insertPlannedSet(template.copy(position = (sets.maxOfOrNull { it.position } ?: -1) + 1))
        touch(sessionExerciseId)
    }

    /** « Ajouter n séries identiques » en une action. */
    suspend fun addIdenticalSets(sessionExerciseId: Long, count: Int, template: PlannedSetEntity) = db.withTransaction {
        val start = (programDao.getPlannedSets(sessionExerciseId).maxOfOrNull { it.position } ?: -1) + 1
        programDao.insertPlannedSets(
            (0 until count).map { i -> template.copy(id = 0, sessionExerciseId = sessionExerciseId, position = start + i) },
        )
        touch(sessionExerciseId)
    }

    suspend fun updateSet(set: PlannedSetEntity) = db.withTransaction {
        programDao.updatePlannedSet(set)
        touch(set.sessionExerciseId)
    }

    suspend fun duplicateSet(id: Long) = db.withTransaction {
        val set = programDao.getPlannedSet(id) ?: return@withTransaction
        val sets = programDao.getPlannedSets(set.sessionExerciseId)
        programDao.updatePlannedSets(sets.filter { it.position > set.position }.map { it.copy(position = it.position + 1) })
        programDao.insertPlannedSet(set.copy(id = 0, position = set.position + 1))
        touch(set.sessionExerciseId)
    }

    suspend fun deleteSet(id: Long): PlannedSetEntity? = db.withTransaction {
        val set = programDao.getPlannedSet(id) ?: return@withTransaction null
        programDao.deletePlannedSet(set)
        touch(set.sessionExerciseId)
        set
    }

    suspend fun restoreSet(set: PlannedSetEntity) = db.withTransaction {
        programDao.insertPlannedSet(set)
        touch(set.sessionExerciseId)
    }

    suspend fun reorderSets(sessionExerciseId: Long, orderedIds: List<Long>) = db.withTransaction {
        val byId = programDao.getPlannedSets(sessionExerciseId).associateBy { it.id }
        programDao.updatePlannedSets(orderedIds.mapIndexedNotNull { i, id -> byId[id]?.copy(position = i) })
        touch(sessionExerciseId)
    }

    /** Applique une valeur à toutes les séries d'un exercice (échauffements inclus ou non). */
    suspend fun applyToAllSets(sessionExerciseId: Long, field: SetField, value: Double?, includeWarmups: Boolean) =
        db.withTransaction {
            val updated = programDao.getPlannedSets(sessionExerciseId)
                .filter { includeWarmups || !it.isWarmup }
                .map {
                    when (field) {
                        SetField.WEIGHT -> it.copy(targetWeightKg = value)
                        SetField.REPS -> it.copy(targetReps = value?.toInt())
                        SetField.DURATION -> it.copy(targetDurationSec = value?.toInt())
                        SetField.REST -> it.copy(restAfterSetSec = value?.toInt() ?: it.restAfterSetSec)
                    }
                }
            programDao.updatePlannedSets(updated)
            touch(sessionExerciseId)
        }

    companion object {
        const val DEFAULT_SET_COUNT = 3
        const val DEFAULT_REPS = 10
        const val DEFAULT_DURATION_SEC = 30
    }
}
