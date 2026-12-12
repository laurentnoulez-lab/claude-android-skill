package be.noulez.body.data

import be.noulez.body.data.backup.BackupError
import be.noulez.body.data.backup.BackupFile
import be.noulez.body.data.backup.BackupJson
import be.noulez.body.data.backup.BackupManager
import be.noulez.body.data.backup.CsvExporter
import be.noulez.body.data.backup.ParseResult
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.domain.model.Sex
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
