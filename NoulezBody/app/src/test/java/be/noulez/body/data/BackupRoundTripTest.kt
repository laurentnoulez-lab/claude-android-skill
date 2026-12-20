package be.noulez.body.data

import be.noulez.body.data.backup.BackupError
import be.noulez.body.data.backup.BackupFile
import be.noulez.body.data.backup.BackupJson
import be.noulez.body.data.backup.BackupManager
import be.noulez.body.data.backup.CsvExporter
import be.noulez.body.data.backup.ParseResult
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MuscleGroup
import org.junit.Assert.assertNull
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.domain.model.Sex
import kotlinx.coroutines.test.runTest
import org.junit.After
import be.noulez.body.domain.model.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class BackupRoundTripTest {
    private lateinit var source: NoulezDatabase
    private lateinit var target: NoulezDatabase

    @Before fun setUp() { source = TestDb.create(); target = TestDb.create() }
    @After fun tearDown() { source.close(); target.close() }

    private suspend fun populate(db: NoulezDatabase) {
        db.seedFixture()
        db.bodyDao().upsertProfile(UserProfileEntity(birthDate = LocalDate.of(1985, 4, 2), sex = Sex.MALE, heightCm = 181.5))
        db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.of(2026, 12, 1), weightKg = 82.3, note = "matin; \"à jeun\""))
        db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.of(2026, 12, 8), weightKg = 81.7))
    }

    @Test fun `export puis import restituent toutes les donnees a l identique`() = runTest {
        populate(source)
        val settings = TestDb.settings()
        settings.update { it.copy(activeProgramId = 1) }
        val exported = BackupManager(source, source.backupDao(), settings).createBackup("1.0.0", LocalDateTime.of(2026, 12, 12, 10, 0))
        val json = BackupJson.encodeToString(BackupFile.serializer(), exported)

        val targetSettings = TestDb.settings()
        val targetManager = BackupManager(target, target.backupDao(), targetSettings)
        // La cible contient déjà des données : elles doivent être entièrement remplacées.
        target.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.of(2020, 1, 1), weightKg = 90.0))
        val parsed = targetManager.parse(json)
        assertTrue(parsed is ParseResult.Valid)
        targetManager.restore((parsed as ParseResult.Valid).backup)

        val reExported = targetManager.createBackup("1.0.0", LocalDateTime.of(2026, 12, 12, 10, 0))
        assertEquals(exported, reExported)
        assertEquals(json, BackupJson.encodeToString(BackupFile.serializer(), reExported))
        assertEquals(1L, targetSettings.current().activeProgramId)
    }

    @Test fun `la sauvegarde contient les reglages et les restaure sur le nouveau telephone`() = runTest {
        populate(source)
        val settings = TestDb.settings()
        settings.update { it.copy(defaultRestBetweenSetsSec = 105, incrementDumbbellKg = 2.0, timerSound = false, themeMode = ThemeMode.DARK, activeProgramId = 1) }
        val json = BackupManager(source, source.backupDao(), settings).exportJson("1.2.0")
        assertTrue(json.contains("\"settings\""))

        val phone = TestDb.settings()
        val manager = BackupManager(target, target.backupDao(), phone)
        manager.restore((manager.parse(json) as ParseResult.Valid).backup)
        val restored = phone.current()
        assertEquals(105, restored.defaultRestBetweenSetsSec)
        assertEquals(2.0, restored.incrementDumbbellKg, 1e-9)
        assertFalse(restored.timerSound)
        assertEquals(ThemeMode.DARK, restored.themeMode)
        assertEquals(1L, restored.activeProgramId)
    }

    /** Une sauvegarde faite avec la 1.0 / 1.1 (base v1, sans réglages) se restaure en 1.2. */
    @Test fun `sauvegarde d une version precedente restauree sans perte`() = runTest {
        val legacy = """
            {"format":"noulezbody-backup","formatVersion":1,"databaseVersion":1,"appVersion":"1.1.0",
             "exportedAt":"2026-12-12T10:00:00","activeProgramId":1,
             "exercises":[{"id":1,"name":"Squat","muscleGroup":"QUADRICEPS","equipment":"BARBELL"}],
             "programs":[{"id":1,"name":"Force"}],
             "sessions":[{"id":1,"programId":1,"name":"Séance A"}],
             "workouts":[{"id":1,"programId":1,"sessionId":1,"programNameSnapshot":"Force","sessionNameSnapshot":"Séance A",
                          "startedAt":1000,"endedAt":601000,"status":"COMPLETED"}],
             "exerciseLogs":[{"id":1,"workoutLogId":1,"exerciseId":1,"exerciseNameSnapshot":"Squat"}],
             "setLogs":[{"id":1,"exerciseLogId":1,"actualWeightKg":100.0,"actualReps":5,"restAfterSetSec":90,"completed":true}],
             "weights":[{"id":1,"date":"2026-12-01","weightKg":82.3}]}
        """.trimIndent()
        val phone = TestDb.settings()
        phone.update { it.copy(defaultRestBetweenSetsSec = 75) }
        val manager = BackupManager(target, target.backupDao(), phone)
        val parsed = manager.parse(legacy)
        assertTrue(parsed is ParseResult.Valid)
        manager.restore((parsed as ParseResult.Valid).backup)
        val w = target.workoutDao().getWorkoutFull(1)!!
        assertEquals(600_000L, w.workout.activeDurationMs())
        assertEquals(90, w.sortedExercises.single().sortedSets.single().effectiveRestSec)
        assertEquals(82.3, target.backupDao().weights().single().weightKg, 1e-9)
        // Pas de réglages dans l'ancienne sauvegarde : ceux du téléphone sont conservés.
        assertEquals(75, phone.current().defaultRestBetweenSetsSec)
        assertEquals(1L, phone.current().activeProgramId)
        // Sauvegarde antérieure aux fiches : même traitement que la mise à jour (lien + liste complétée).
        val exercises = target.backupDao().exercises()
        assertEquals("14-squat-classique", exercises.single { it.id == 1L }.guideId)
        // Les fiches 1.7.0 ne créent pas d'exercice (elles ne font qu'associer un exercice du même nom).
        val creating = GuideSeedData.guides.map { it.id }.filter { it !in GuideSeedData.ADDED_IN_V4 }
        assertEquals(creating.size, exercises.size)
        assertEquals(creating.toSet(), exercises.mapNotNull { it.guideId }.toSet())
    }

    /**
     * Sauvegarde 1.3.0 à 1.6.x (base v3) : les sept exercices initiaux sans fiche reçoivent la leur
     * s'ils n'en ont pas ; une fiche choisie par l'utilisateur est conservée, rien n'est créé.
     */
    @Test fun `sauvegarde v3 restauree avec les fiches ajoutees en 1_7`() = runTest {
        val v3 = """
            {"format":"noulezbody-backup","formatVersion":1,"databaseVersion":3,"appVersion":"1.6.4",
             "exportedAt":"2026-12-19T10:00:00",
             "exercises":[{"id":1,"name":"Hip thrust","muscleGroup":"GLUTES","equipment":"BARBELL"},
                          {"id":2,"name":"Mollets assis","muscleGroup":"CALVES","equipment":"MACHINE","guideId":"20-extension-des-pieds"},
                          {"id":3,"name":"Squat","muscleGroup":"QUADRICEPS","equipment":"BARBELL"}]}
        """.trimIndent()
        val manager = BackupManager(target, target.backupDao(), TestDb.settings())
        manager.restore((manager.parse(v3) as ParseResult.Valid).backup)
        val restored = target.backupDao().exercises().associateBy { it.id }
        assertEquals(3, restored.size)
        assertEquals("79-hip-thrust", restored.getValue(1).guideId)
        assertEquals("20-extension-des-pieds", restored.getValue(2).guideId)
        // Fiche retirée par l'utilisateur en v3 : pas réassociée (seules les fiches 1.7.0 sont liées).
        assertNull(restored.getValue(3).guideId)
    }

    /** Sauvegarde 1.3.0 : les choix de l'utilisateur (fiche retirée, exercice supprimé) sont respectés. */
    @Test fun `sauvegarde avec fiches restauree telle quelle`() = runTest {
        populate(source)
        val squat = source.exerciseDao().findByName("Squat")!!
        source.exerciseDao().update(squat.copy(guideId = null))
        source.exerciseDao().insert(ExerciseEntity(name = "Pompes", muscleGroup = MuscleGroup.CHEST, equipment = Equipment.BODYWEIGHT, guideId = "42-pompes"))
        val json = BackupManager(source, source.backupDao(), TestDb.settings()).exportJson("1.3.0")
        assertTrue(json.contains("\"guideId\": \"42-pompes\""))
        val manager = BackupManager(target, target.backupDao(), TestDb.settings())
        manager.restore((manager.parse(json) as ParseResult.Valid).backup)
        val restored = target.backupDao().exercises()
        assertEquals(2, restored.size)
        assertNull(restored.single { it.name == "Squat" }.guideId)
        assertEquals("42-pompes", restored.single { it.name == "Pompes" }.guideId)
    }

    @Test fun `import refuse les fichiers invalides sans toucher aux donnees`() = runTest {
        val manager = BackupManager(target, target.backupDao(), TestDb.settings())
        assertEquals(ParseResult.Invalid(BackupError.NOT_JSON), manager.parse("pas du json"))
        assertEquals(ParseResult.Invalid(BackupError.WRONG_FORMAT), manager.parse("""{"foo": 1}"""))
        val base = BackupFile(databaseVersion = 1, appVersion = "1.0.0", exportedAt = "2026-12-12T10:00:00")
        fun json(b: BackupFile) = BackupJson.encodeToString(BackupFile.serializer(), b)
        assertEquals(ParseResult.Invalid(BackupError.WRONG_FORMAT), manager.parse(json(base.copy(format = "autre"))))
        assertEquals(ParseResult.Invalid(BackupError.NEWER_FORMAT), manager.parse(json(base.copy(formatVersion = 99))))
        assertEquals(ParseResult.Invalid(BackupError.NEWER_DATABASE), manager.parse(json(base.copy(databaseVersion = 99))))
        val orphan = base.copy(sessions = listOf(be.noulez.body.data.db.entity.SessionEntity(id = 1, programId = 42, name = "x")))
        assertEquals(ParseResult.Invalid(BackupError.INCONSISTENT_DATA), manager.parse(json(orphan)))
        assertTrue(manager.parse(json(base)) is ParseResult.Valid)
    }

    @Test fun `export CSV au format belge`() = runTest {
        populate(source)
        val csv = CsvExporter(source.backupDao())
        val weights = csv.weightsCsv().lines()
        assertEquals("date;poids_kg;imc;note", weights[0])
        assertEquals("01/12/2026;82,3;25;\"matin; \"\"à jeun\"\"\"", weights[1])
        val sets = csv.setsCsv().lines()
        assertTrue(sets[1].contains(";\"Squat\";1;non;oui;100;5;;90;"))
    }
}
