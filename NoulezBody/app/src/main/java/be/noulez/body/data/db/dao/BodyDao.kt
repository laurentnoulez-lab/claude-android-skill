package be.noulez.body.data.db.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

@Dao
interface BodyDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getProfile(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM body_weights ORDER BY date DESC")
    fun observeWeights(): Flow<List<BodyWeightEntity>>

    @Query("SELECT * FROM body_weights WHERE date = :date LIMIT 1")
    suspend fun getWeightByDate(date: LocalDate): BodyWeightEntity?

    @Insert
    suspend fun insertWeight(entry: BodyWeightEntity): Long

    @Update
    suspend fun updateWeight(entry: BodyWeightEntity)

    @Delete
    suspend fun deleteWeight(entry: BodyWeightEntity)
}
