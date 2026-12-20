package be.noulez.body.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.Migrations
import be.noulez.body.data.db.SeedData
import be.noulez.body.di.DataModule
import org.junit.Assert.assertTrue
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

    /**
     * Mise à jour 1.2.0 → 1.3.0 : fiches d'exercices. Base v2 avec le jeu initial (dont un exercice
     * renommé et un archivé), un exercice personnel portant exactement le nom d'une fiche, un autre
     * sans équivalent, et de l'historique. Rien n'est supprimé ni modifié hormis le lien de fiche ;
     * la liste est complétée sans doublon.
     */
    @Test fun `migration 2 vers 3 associe les fiches et complete la liste sans perte`() = runTest {
        assumeTrue("Schémas embarqués uniquement dans la variante debug", BuildConfig.DEBUG)
        val name = "migration-2-3.db"
        val v2 = helper.createDatabase(name, 2)
        v2.apply {
            SeedData.insertInto(this, now = 5)
            execSQL("UPDATE exercises SET name = 'Squat barre haute', maxWeightKg = 140.0, notes = 'dos droit' WHERE name = 'Squat'")
            execSQL("UPDATE exercises SET archived = 1 WHERE name = 'Leg curl'")
            execSQL("INSERT INTO exercises (name, muscleGroup, equipment, measureType, weightIncrementKg, isBodyweight, notes, archived, createdAt) VALUES ('Planche', 'ABS', 'BODYWEIGHT', 'DURATION', 2.5, 1, 'perso', 0, 6)")
            execSQL("INSERT INTO exercises (name, muscleGroup, equipment, measureType, weightIncrementKg, isBodyweight, notes, archived, createdAt) VALUES ('Mon exercice', 'OTHER', 'OTHER', 'REPS', 1.0, 0, '', 0, 7)")
            execSQL("INSERT INTO workout_logs (id, programId, sessionId, programNameSnapshot, sessionNameSnapshot, startedAt, endedAt, status, notes, pausedTotalMs) VALUES (1, NULL, NULL, 'Libre', 'Libre', 1000, 61000, 'COMPLETED', '', 0)")
            execSQL("INSERT INTO exercise_logs (id, workoutLogId, exerciseId, exerciseNameSnapshot, measureTypeSnapshot, position, skipped, notes, restAfterExerciseSec, repRangeMin, repRangeMax, durationRangeMinSec, durationRangeMaxSec) SELECT 1, 1, id, name, 'REPS', 0, 0, '', 60, 8, 12, 30, 60 FROM exercises WHERE name = 'Leg curl'")
            execSQL("INSERT INTO set_logs (id, exerciseLogId, position, actualWeightKg, actualReps, restAfterSetSec, completed, isWarmup, isProgressed) VALUES (1, 1, 0, 40.0, 10, 60, 1, 0, 0)")
        }
        val before: Map<Long, String> = v2.query("SELECT id, name FROM exercises").use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
        }
        v2.close()
        helper.runMigrationsAndValidate(name, 3, true, Migrations.MIGRATION_2_3).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), NoulezDatabase::class.java, name)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        val all = db.backupDao().exercises()
        val byName = all.associateBy { it.name }
        // Tous les exercices d'origine sont conservés, mêmes identifiants et mêmes noms.
        before.forEach { (id, n) -> assertEquals(n, db.exerciseDao().getById(id)!!.name) }
        // Associations : nom exact de fiche, puis exercice du jeu initial (même mouvement).
        assertEquals("73-planche", byName.getValue("Planche").guideId)
        assertEquals("73-planche", byName.getValue("Gainage (planche)").guideId)
        assertEquals("45-developpe-couche", byName.getValue("Développé couché").guideId)
        assertEquals("47-repulsion-a-la-machine", byName.getValue("Dips").guideId)
        assertEquals("26-flexion-des-jambes-a-la-machine", byName.getValue("Leg curl").guideId)
        assertTrue(byName.getValue("Leg curl").archived)
        // Sans fiche équivalente (ou renommé) : pas d'association.
        listOf("Mon exercice", "Squat barre haute").forEach { assertNull(it, byName.getValue(it).guideId) }
        // Mise à jour directe 1.2 → 1.7 : les fiches 1.7.0 s'associent par le nom.
        assertEquals("79-hip-thrust", byName.getValue("Hip thrust").guideId)
        assertEquals("84-marche-du-fermier", byName.getValue("Marche du fermier").guideId)
        assertEquals(140.0, byName.getValue("Squat barre haute").maxWeightKg!!, 1e-9)
        assertEquals("perso", byName.getValue("Planche").notes)
        // Liste complétée : chaque fiche a au moins un exercice, sans doublon de nom.
        assertEquals(GuideSeedData.guides.map { it.id }.toSet(), all.mapNotNull { it.guideId }.toSet())
        assertEquals(all.size, all.map { it.name.lowercase() }.toSet().size)
        val added = all.filter { it.id !in before.keys }
        assertTrue(added.all { it.guideId != null && !it.archived })
        assertEquals("14-squat-classique", byName.getValue("Squat classique").guideId)
        assertEquals(GuideSeedData.guides.size - all.filter { it.id in before.keys }.mapNotNull { it.guideId }.toSet().size, added.size)
        // L'historique est intact.
        val w = db.workoutDao().getWorkoutFull(1)!!
        assertEquals("Leg curl", w.sortedExercises.single().exerciseLog.exerciseNameSnapshot)
        assertEquals(40.0, w.sortedExercises.single().sortedSets.single().actualWeightKg!!, 1e-9)
        db.close()
    }

    /**
     * Mise à jour 1.6.x → 1.7.0 : base v3 telle que laissée par 1.3.0–1.6.x. Les sept exercices
     * initiaux sans fiche reçoivent la leur ; un exercice renommé, supprimé ou dont l'utilisateur a
     * choisi ou retiré la fiche n'est pas touché ; aucun exercice n'est créé ; l'historique est intact.
     */
    @Test fun `migration 3 vers 4 associe les fiches ajoutees sans rien creer`() = runTest {
        assumeTrue("Schémas embarqués uniquement dans la variante debug", BuildConfig.DEBUG)
        val name = "migration-3-4.db"
        val v3 = helper.createDatabase(name, 3)
        v3.apply {
            SeedData.insertInto(this, now = 5)
            GuideSeedData.seedAliases.forEach { (n, id) -> execSQL("UPDATE exercises SET guideId = ? WHERE name = ?", arrayOf<Any>(id, n)) }
            execSQL("UPDATE exercises SET guideId = NULL WHERE name = 'Leg curl'")
            execSQL("UPDATE exercises SET name = 'Face pull corde' WHERE name = 'Face pull'")
            execSQL("DELETE FROM exercises WHERE name = 'Presse à cuisses'")
            execSQL("UPDATE exercises SET guideId = '20-extension-des-pieds' WHERE name = 'Mollets assis'")
            execSQL("UPDATE exercises SET archived = 1, maxWeightKg = 60.0 WHERE name = 'Développé militaire'")
            execSQL("INSERT INTO workout_logs (id, programId, sessionId, programNameSnapshot, sessionNameSnapshot, startedAt, endedAt, status, notes, pausedTotalMs) VALUES (1, NULL, NULL, 'Libre', 'Libre', 1000, 61000, 'COMPLETED', '', 0)")
            execSQL("INSERT INTO exercise_logs (id, workoutLogId, exerciseId, exerciseNameSnapshot, measureTypeSnapshot, position, skipped, notes, restAfterExerciseSec, repRangeMin, repRangeMax, durationRangeMinSec, durationRangeMaxSec) SELECT 1, 1, id, name, 'REPS', 0, 0, '', 60, 8, 12, 30, 60 FROM exercises WHERE name = 'Hip thrust'")
            execSQL("INSERT INTO set_logs (id, exerciseLogId, position, actualWeightKg, actualReps, restAfterSetSec, completed, isWarmup, isProgressed) VALUES (1, 1, 0, 100.0, 10, 90, 1, 0, 0)")
        }
        val before: Map<Long, String> = v3.query("SELECT id, name FROM exercises").use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
        }
        v3.close()
        helper.runMigrationsAndValidate(name, 4, true, Migrations.MIGRATION_3_4).close()

        val db = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), NoulezDatabase::class.java, name)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        val all = db.backupDao().exercises()
        val byName = all.associateBy { it.name }
        assertEquals(before, all.associate { it.id to it.name })
        assertEquals("79-hip-thrust", byName.getValue("Hip thrust").guideId)
        assertEquals("80-developpe-militaire", byName.getValue("Développé militaire").guideId)
        assertTrue(byName.getValue("Développé militaire").archived)
        assertEquals(60.0, byName.getValue("Développé militaire").maxWeightKg!!, 1e-9)
        assertEquals("82-ecarte-a-la-poulie", byName.getValue("Écarté à la poulie").guideId)
        assertEquals("84-marche-du-fermier", byName.getValue("Marche du fermier").guideId)
        assertEquals("20-extension-des-pieds", byName.getValue("Mollets assis").guideId)
        assertNull(byName.getValue("Face pull corde").guideId)
        assertNull(byName.getValue("Leg curl").guideId)
        assertNull(all.firstOrNull { it.guideId == "78-presse-a-cuisses" })
        val w = db.workoutDao().getWorkoutFull(1)!!
        assertEquals("Hip thrust", w.sortedExercises.single().exerciseLog.exerciseNameSnapshot)
        assertEquals(100.0, w.sortedExercises.single().sortedSets.single().actualWeightKg!!, 1e-9)
        db.close()
    }

    /** Nouvelle installation : jeu initial + exercices des fiches, sans doublon. */
    @Test fun `nouvelle installation contient le jeu initial et toutes les fiches`() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NoulezDatabase::class.java)
            .addCallback(DataModule.SeedCallback).allowMainThreadQueries().build()
        val all = db.backupDao().exercises()
        // Chaque exercice initial a sa fiche (28 par alias, 7 par nom identique) : 35 + 84 − 35.
        assertEquals(GuideSeedData.guides.size, all.size)
        assertEquals(GuideSeedData.guides.map { it.id }.toSet(), all.mapNotNull { it.guideId }.toSet())
        assertEquals(SeedData.exercises.size, all.count { e -> SeedData.exercises.any { it.name == e.name } && e.guideId != null })
        assertEquals(all.size, all.map { it.name.lowercase() }.toSet().size)
        db.close()
    }
}
