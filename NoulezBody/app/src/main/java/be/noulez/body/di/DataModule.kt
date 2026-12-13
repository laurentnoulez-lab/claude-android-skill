package be.noulez.body.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.Migrations
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.SeedData
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): NoulezDatabase =
        Room.databaseBuilder(context, NoulezDatabase::class.java, NoulezDatabase.NAME)
            .addMigrations(*Migrations.ALL)
            .addCallback(SeedCallback)
            .build()

    @Provides fun exerciseDao(db: NoulezDatabase) = db.exerciseDao()
    @Provides fun programDao(db: NoulezDatabase) = db.programDao()
    @Provides fun workoutDao(db: NoulezDatabase) = db.workoutDao()
    @Provides fun bodyDao(db: NoulezDatabase) = db.bodyDao()
    @Provides fun backupDao(db: NoulezDatabase) = db.backupDao()

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Jeu initial d'exercices (et fiches) inséré à la création de la base uniquement. */
    object SeedCallback : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            SeedData.insertInto(db)
            GuideSeedData.apply(db)
        }
    }
}
