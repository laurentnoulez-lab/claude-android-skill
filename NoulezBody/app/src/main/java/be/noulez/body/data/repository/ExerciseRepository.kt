package be.noulez.body.data.repository

import androidx.room.withTransaction
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.ExerciseDao
import be.noulez.body.data.db.dao.ProgramDao
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SaveExerciseResult {
    data class Saved(val id: Long) : SaveExerciseResult
    data object DuplicateName : SaveExerciseResult
    data object BlankName : SaveExerciseResult
}

/** Utilisation d'un exercice : conditionne suppression / archivage. */
data class ExerciseUsage(val historyCount: Int, val planUsageCount: Int)

/** Copie complète d'un exercice supprimé et de ses usages planifiés (pour « Annuler »). */
data class DeletedExercise(
    val exercise: ExerciseEntity,
    val usages: List<Pair<SessionExerciseEntity, List<PlannedSetEntity>>>,
)

@Singleton
class ExerciseRepository @Inject constructor(
    private val db: NoulezDatabase,
    private val exerciseDao: ExerciseDao,
    private val programDao: ProgramDao,
) {
    fun observeExercises(): Flow<List<ExerciseEntity>> = exerciseDao.observeAll()
    fun observeExercise(id: Long): Flow<ExerciseEntity?> = exerciseDao.observeById(id)
    fun observeIdsWithHistory(): Flow<List<Long>> = exerciseDao.observeExerciseIdsWithHistory()
    suspend fun getExercise(id: Long): ExerciseEntity? = exerciseDao.getById(id)
    suspend fun getExercises(ids: List<Long>): List<ExerciseEntity> = exerciseDao.getByIds(ids)

    suspend fun save(exercise: ExerciseEntity): SaveExerciseResult {
        val name = exercise.name.trim()
        if (name.isEmpty()) return SaveExerciseResult.BlankName
        val existing = exerciseDao.findByName(name)
        if (existing != null && existing.id != exercise.id) return SaveExerciseResult.DuplicateName
        val clean = exercise.copy(name = name)
        return if (exercise.id == 0L) {
            SaveExerciseResult.Saved(exerciseDao.insert(clean.copy(createdAt = System.currentTimeMillis())))
        } else {
            exerciseDao.update(clean)
            SaveExerciseResult.Saved(exercise.id)
        }
    }

    /** Associe (ou retire, si null) une fiche d'exercice. */
    suspend fun setGuide(id: Long, guideId: String?) {
        exerciseDao.getById(id)?.let { exerciseDao.update(it.copy(guideId = guideId)) }
    }

    suspend fun usage(id: Long) = ExerciseUsage(exerciseDao.countHistory(id), exerciseDao.countPlanUsage(id))

    suspend fun setArchived(id: Long, archived: Boolean) {
        exerciseDao.getById(id)?.let { exerciseDao.update(it.copy(archived = archived)) }
    }

    /** Supprime un exercice SANS historique (sinon `null` : il faut archiver). */
    suspend fun delete(id: Long): DeletedExercise? = db.withTransaction {
        val exercise = exerciseDao.getById(id) ?: return@withTransaction null
        if (exerciseDao.countHistory(id) > 0) return@withTransaction null
        val usages = programDao.getSessionExercisesForExercise(id).map { it.sessionExercise to it.sets }
        exerciseDao.delete(exercise)
        DeletedExercise(exercise, usages)
    }

    suspend fun restore(deleted: DeletedExercise) = db.withTransaction {
        exerciseDao.insert(deleted.exercise)
        deleted.usages.forEach { (se, sets) ->
            programDao.insertSessionExercise(se)
            programDao.insertPlannedSets(sets)
        }
    }
}
