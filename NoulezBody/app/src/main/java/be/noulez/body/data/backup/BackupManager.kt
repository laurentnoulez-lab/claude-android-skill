package be.noulez.body.data.backup

import androidx.room.withTransaction
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.dao.BackupDao
import be.noulez.body.data.repository.SettingsRepository
import kotlinx.serialization.SerializationException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ParseResult {
    data class Valid(val backup: BackupFile) : ParseResult
    data class Invalid(val error: BackupError) : ParseResult
}

enum class BackupError { NOT_JSON, WRONG_FORMAT, NEWER_FORMAT, NEWER_DATABASE, INCONSISTENT_DATA }

/** Version de base à partir de laquelle les exercices portent leur fiche (1.3.0). */
const val GUIDES_DATABASE_VERSION = 3

/** Version de base à partir de laquelle les sept exercices initiaux restants ont leur fiche (1.7.0). */
const val ADDED_GUIDES_DATABASE_VERSION = 4

/** Export / import complet des données en JSON (aller-retour sans perte). */
@Singleton
class BackupManager @Inject constructor(
    private val db: NoulezDatabase,
    private val backupDao: BackupDao,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun createBackup(appVersion: String, now: LocalDateTime = LocalDateTime.now()): BackupFile = db.withTransaction {
        val settings = settingsRepository.current()
        BackupFile(
            databaseVersion = NoulezDatabase.VERSION,
            appVersion = appVersion,
            exportedAt = now.withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
            activeProgramId = settings.activeProgramId,
            settings = BackupSettings.from(settings),
            profiles = backupDao.profiles(),
            exercises = backupDao.exercises(),
            programs = backupDao.programs(),
            sessions = backupDao.sessions(),
            sessionExercises = backupDao.sessionExercises(),
            plannedSets = backupDao.plannedSets(),
            workouts = backupDao.workouts(),
            exerciseLogs = backupDao.exerciseLogs(),
            setLogs = backupDao.setLogs(),
            weights = backupDao.weights(),
        )
    }

    suspend fun exportJson(appVersion: String): String =
        BackupJson.encodeToString(BackupFile.serializer(), createBackup(appVersion))

    /** Valide le format, la version du format et la version de schéma. */
    fun parse(json: String): ParseResult {
        val backup = try {
            BackupJson.decodeFromString(BackupFile.serializer(), json)
        } catch (_: SerializationException) {
            return ParseResult.Invalid(if (json.trimStart().startsWith("{")) BackupError.WRONG_FORMAT else BackupError.NOT_JSON)
        } catch (_: IllegalArgumentException) {
            return ParseResult.Invalid(BackupError.WRONG_FORMAT)
        }
        return when {
            backup.format != BackupFile.FORMAT_ID -> ParseResult.Invalid(BackupError.WRONG_FORMAT)
            backup.formatVersion > BackupFile.FORMAT_VERSION -> ParseResult.Invalid(BackupError.NEWER_FORMAT)
            backup.databaseVersion > NoulezDatabase.VERSION -> ParseResult.Invalid(BackupError.NEWER_DATABASE)
            !isConsistent(backup) -> ParseResult.Invalid(BackupError.INCONSISTENT_DATA)
            else -> ParseResult.Valid(backup)
        }
    }

    /** Vérifie les références internes avant toute écriture (aucune donnée n'est touchée si invalide). */
    private fun isConsistent(b: BackupFile): Boolean {
        val exerciseIds = b.exercises.map { it.id }.toSet()
        val programIds = b.programs.map { it.id }.toSet()
        val sessionIds = b.sessions.map { it.id }.toSet()
        val seIds = b.sessionExercises.map { it.id }.toSet()
        val workoutIds = b.workouts.map { it.id }.toSet()
        val exLogIds = b.exerciseLogs.map { it.id }.toSet()
        return b.sessions.all { it.programId in programIds } &&
            b.sessionExercises.all { it.sessionId in sessionIds && it.exerciseId in exerciseIds } &&
            b.plannedSets.all { it.sessionExerciseId in seIds } &&
            b.workouts.all { (it.programId == null || it.programId in programIds) && (it.sessionId == null || it.sessionId in sessionIds) } &&
            b.exerciseLogs.all { it.workoutLogId in workoutIds && it.exerciseId in exerciseIds } &&
            b.setLogs.all { it.exerciseLogId in exLogIds } &&
            b.weights.map { it.date }.toSet().size == b.weights.size
    }

    /** Remplace TOUTES les données par celles de la sauvegarde, dans une transaction unique. */
    suspend fun restore(backup: BackupFile) {
        db.withTransaction {
            backupDao.clearSetLogs()
            backupDao.clearExerciseLogs()
            backupDao.clearWorkouts()
            backupDao.clearPlannedSets()
            backupDao.clearSessionExercises()
            backupDao.clearSessions()
            backupDao.clearPrograms()
            backupDao.clearExercises()
            backupDao.clearProfiles()
            backupDao.clearWeights()

            backupDao.insertExercises(backup.exercises)
            backupDao.insertPrograms(backup.programs)
            backupDao.insertSessions(backup.sessions)
            backupDao.insertSessionExercises(backup.sessionExercises)
            backupDao.insertPlannedSets(backup.plannedSets)
            backupDao.insertWorkouts(backup.workouts)
            backupDao.insertExerciseLogs(backup.exerciseLogs)
            backupDao.insertSetLogs(backup.setLogs)
            backupDao.insertProfiles(backup.profiles)
            backupDao.insertWeights(backup.weights)
            // Sauvegarde antérieure aux fiches (1.2.0 et avant) : même traitement que la mise à jour.
            if (backup.databaseVersion < GUIDES_DATABASE_VERSION) {
                GuideSeedData.apply(db.openHelper.writableDatabase)
            } else if (backup.databaseVersion < ADDED_GUIDES_DATABASE_VERSION) {
                GuideSeedData.linkAddedInV4(db.openHelper.writableDatabase)
            }
        }
        settingsRepository.update { current ->
            (backup.settings?.applyTo(current) ?: current).copy(activeProgramId = backup.activeProgramId)
        }
    }
}
