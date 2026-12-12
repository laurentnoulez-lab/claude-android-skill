package be.noulez.body.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import be.noulez.body.data.db.dao.BackupDao
import be.noulez.body.data.db.dao.BodyDao
import be.noulez.body.data.db.dao.ExerciseDao
import be.noulez.body.data.db.dao.ProgramDao
import be.noulez.body.data.db.dao.WorkoutDao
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

/**
 * Base de données locale. Toute évolution de schéma DOIT incrémenter [version] et fournir une
 * migration dans [Migrations.ALL] (aucune migration destructive n'est autorisée).
 */
@Database(
    entities = [
        ExerciseEntity::class,
        ProgramEntity::class,
        SessionEntity::class,
        SessionExerciseEntity::class,
        PlannedSetEntity::class,
        WorkoutLogEntity::class,
        ExerciseLogEntity::class,
        SetLogEntity::class,
        UserProfileEntity::class,
        BodyWeightEntity::class,
    ],
    version = NoulezDatabase.VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class NoulezDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao
    abstract fun programDao(): ProgramDao
    abstract fun workoutDao(): WorkoutDao
    abstract fun bodyDao(): BodyDao
    abstract fun backupDao(): BackupDao

    companion object {
        const val VERSION = 1
        const val NAME = "noulezbody.db"
    }
}
