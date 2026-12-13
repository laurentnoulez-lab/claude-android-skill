package be.noulez.body.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import be.noulez.body.data.db.Migrations
import be.noulez.body.data.db.NoulezDatabase
import kotlinx.coroutines.test.runTest
import be.noulez.body.BuildConfig
import be.noulez.body.domain.model.WorkoutStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    /**
     * Mise à jour 1.1.0 → 1.2.0 : une base v1 complète (programme, historique avec séries, séance en
     * cours, profil, pesée) est migrée en v2 ; toutes les valeurs sont relues à l'identique et les
     * nouvelles colonnes prennent leur valeur neutre.
     */
    @Test fun `migration 1 vers 2 conserve toutes les donnees`() = runTest {
        assumeTrue("Schémas embarqués uniquement dans la variante debug", BuildConfig.DEBUG)
        val name = "migration-1-2.db"
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO exercises (id, name, muscleGroup, equipment, measureType, weightIncrementKg, isBodyweight, maxWeightKg, notes, archived, createdAt) VALUES (1, 'Squat', 'QUADRICEPS', 'BARBELL', 'REPS', 2.5, 0, 140.0, 'dos droit', 0, 5)")
            execSQL("INSERT INTO programs (id, name, description, createdAt, archived, position) VALUES (1, 'Force', 'desc', 1, 0, 0)")
            execSQL("INSERT INTO training_sessions (id, programId, name, position, notes) VALUES (1, 1, 'Séance A', 0, '')")
            execSQL("INSERT INTO session_exercises (id, sessionId, exerciseId, position, restAfterExerciseSec, repRangeMin, repRangeMax, durationRangeMinSec, durationRangeMaxSec, notes, planUpdatedAt) VALUES (1, 1, 1, 0, 120, 6, 10, 30, 60, 'lent', 7)")
            execSQL("INSERT INTO planned_sets (id, sessionExerciseId, position, targetWeightKg, targetReps, targetDurationSec, restAfterSetSec, isWarmup) VALUES (1, 1, 0, 100.0, 8, NULL, 90, 0)")
            execSQL("INSERT INTO workout_logs (id, programId, sessionId, programNameSnapshot, sessionNameSnapshot, startedAt, endedAt, status, notes) VALUES (1, 1, 1, 'Force', 'Séance A', 1000, 3601000, 'COMPLETED', 'bien')")
            execSQL("INSERT INTO workout_logs (id, programId, sessionId, programNameSnapshot, sessionNameSnapshot, startedAt, endedAt, status, notes) VALUES (2, 1, 1, 'Force', 'Séance A', 9000000, NULL, 'IN_PROGRESS', '')")
            execSQL("INSERT INTO exercise_logs (id, workoutLogId, exerciseId, exerciseNameSnapshot, measureTypeSnapshot, position, skipped, notes, sessionExerciseId, restAfterExerciseSec, repRangeMin, repRangeMax, durationRangeMinSec, durationRangeMaxSec, suggestionCode, suggestionSetNumber, suggestionValue) VALUES (1, 1, 1, 'Squat', 'REPS', 0, 0, '', 1, 120, 6, 10, 30, 60, 'ADD_REP', 1, NULL)")
            execSQL("INSERT INTO set_logs (id, exerciseLogId, position, targetWeightKg, targetReps, actualWeightKg, actualReps, restAfterSetSec, restTakenSec, completed, isWarmup, rpe, completedAt, isProgressed) VALUES (1, 1, 0, 100.0, 8, 100.0, 9, 90, 95, 1, 0, 8, 2000, 1)")
            execSQL("INSERT INTO user_profile (id, birthDate, sex, heightCm) VALUES (1, 5570, 'MALE', 181.5)")
            execSQL("INSERT INTO body_weights (id, date, weightKg, note) VALUES (1, 20434, 80.5, 'matin')")
            close()
        }
        helper.runMigrationsAndValidate(name, 2, true, Migrations.MIGRATION_1_2).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), NoulezDatabase::class.java, name)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        val ex = db.exerciseDao().getById(1)!!
        assertEquals(140.0, ex.maxWeightKg!!, 1e-9)
        assertEquals("dos droit", ex.notes)
        val se = db.programDao().getSessionExercises(1).single()
        assertEquals(120, se.sessionExercise.restAfterExerciseSec)
        assertEquals(90, se.sortedSets.single().restAfterSetSec)
        val done = db.workoutDao().getWorkoutFull(1)!!
        assertEquals(WorkoutStatus.COMPLETED, done.workout.status)
        assertEquals("bien", done.workout.notes)
        assertEquals(0L, done.workout.pausedTotalMs)
        assertNull(done.workout.pausedAt)
        assertNull(done.workout.currentExerciseLogId)
        assertEquals(3_600_000L, done.workout.activeDurationMs())
        val set = done.sortedExercises.single().sortedSets.single()
        assertEquals(9, set.actualReps)
        assertEquals(95, set.restTakenSec)
        assertEquals(8, set.rpe)
        assertNull(set.restOverrideSec)
        assertEquals(90, set.effectiveRestSec)
        // La séance en cours au moment de la mise à jour reste reprenable.
        assertEquals(2L, db.workoutDao().getInProgress()!!.id)
        assertEquals(181.5, db.bodyDao().getProfile()!!.heightCm!!, 1e-9)
        assertEquals("matin", db.backupDao().weights().single().note)
        db.close()
    }
}
