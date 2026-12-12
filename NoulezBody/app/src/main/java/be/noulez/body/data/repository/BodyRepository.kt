package be.noulez.body.data.repository

import be.noulez.body.data.db.dao.BodyDao
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SaveWeightResult {
    data object Saved : SaveWeightResult
    /** Une mesure existe déjà à cette date : confirmation de remplacement requise. */
    data class Conflict(val existing: BodyWeightEntity) : SaveWeightResult
}

@Singleton
class BodyRepository @Inject constructor(private val bodyDao: BodyDao) {
    fun observeProfile(): Flow<UserProfileEntity?> = bodyDao.observeProfile()
    fun observeWeights(): Flow<List<BodyWeightEntity>> = bodyDao.observeWeights()

    suspend fun saveProfile(profile: UserProfileEntity) = bodyDao.upsertProfile(profile.copy(id = UserProfileEntity.SINGLE_ID))

    /**
     * Enregistre une pesée. Une seule mesure par jour : si une autre mesure existe à la même date,
     * renvoie [SaveWeightResult.Conflict] sauf si [replace] est vrai.
     */
    suspend fun saveWeight(entry: BodyWeightEntity, replace: Boolean = false): SaveWeightResult {
        val existing = bodyDao.getWeightByDate(entry.date)
        if (existing != null && existing.id != entry.id) {
            if (!replace) return SaveWeightResult.Conflict(existing)
            bodyDao.deleteWeight(existing)
        }
        if (entry.id == 0L) bodyDao.insertWeight(entry) else bodyDao.updateWeight(entry)
        return SaveWeightResult.Saved
    }

    suspend fun deleteWeight(entry: BodyWeightEntity) = bodyDao.deleteWeight(entry)

    suspend fun restoreWeight(entry: BodyWeightEntity) {
        if (bodyDao.getWeightByDate(entry.date) == null) bodyDao.insertWeight(entry)
    }

    suspend fun weightOn(date: LocalDate) = bodyDao.getWeightByDate(date)
}
