package be.noulez.body.ui

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.Room
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.di.ApplicationScope
import be.noulez.body.di.DataModule
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.UUID
import javax.inject.Singleton

/** Base en mémoire (avec le jeu d'exercices initial) et réglages isolés pour les tests d'interface. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DataModule::class])
object TestDataModule {
    @Provides
    @Singleton
    fun db(@ApplicationContext context: Context): NoulezDatabase =
        Room.inMemoryDatabaseBuilder(context, NoulezDatabase::class.java)
            .addCallback(DataModule.SeedCallback)
            .build()

    @Provides fun exerciseDao(db: NoulezDatabase) = db.exerciseDao()
    @Provides fun programDao(db: NoulezDatabase) = db.programDao()
    @Provides fun workoutDao(db: NoulezDatabase) = db.workoutDao()
    @Provides fun bodyDao(db: NoulezDatabase) = db.bodyDao()
    @Provides fun backupDao(db: NoulezDatabase) = db.backupDao()

    @Provides
    @Singleton
    fun dataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${UUID.randomUUID()}.preferences_pb") }

    @Provides
    @Singleton
    @ApplicationScope
    fun scope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
