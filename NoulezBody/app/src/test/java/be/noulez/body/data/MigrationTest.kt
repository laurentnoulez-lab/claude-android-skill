package be.noulez.body.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import be.noulez.body.data.db.Migrations
import be.noulez.body.data.db.NoulezDatabase
import kotlinx.coroutines.test.runTest
import be.noulez.body.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Vérifie que le schéma exporté (app/schemas) est cohérent avec les entités et que les données
 * d'une base existante sont conservées à l'ouverture par la version courante de l'application.
 * Chaque future migration v(n) → v(n+1) doit ajouter ici un test sur le même modèle.
 */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), NoulezDatabase::class.java)

    @Test fun `base v1 creee depuis le schema exporte puis ouverte par l application sans perte`() = runTest {
        assumeTrue("Schémas embarqués uniquement dans la variante debug", BuildConfig.DEBUG)
        helper.createDatabase(dbName, 1).apply {
            execSQL("INSERT INTO exercises (id, name, muscleGroup, equipment, measureType, weightIncrementKg, isBodyweight, notes, archived, createdAt) VALUES (1, 'Squat', 'QUADRICEPS', 'BARBELL', 'REPS', 2.5, 0, '', 0, 0)")
            execSQL("INSERT INTO body_weights (id, date, weightKg, note) VALUES (1, 20434, 80.5, '')")
            close()
        }
        // Valide toutes les migrations déclarées jusqu'à la version courante.
        helper.runMigrationsAndValidate(dbName, NoulezDatabase.VERSION, true, *Migrations.ALL).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), NoulezDatabase::class.java, dbName)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        assertEquals("Squat", db.exerciseDao().getById(1)!!.name)
        assertEquals(80.5, db.backupDao().weights().single().weightKg, 1e-9)
        db.close()
    }
}
