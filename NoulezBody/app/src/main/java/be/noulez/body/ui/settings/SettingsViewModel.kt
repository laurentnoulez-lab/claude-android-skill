package be.noulez.body.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import be.noulez.body.BuildConfig
import be.noulez.body.R
import be.noulez.body.data.backup.BackupError
import be.noulez.body.data.backup.BackupFile
import be.noulez.body.data.backup.BackupManager
import be.noulez.body.data.backup.CsvExporter
import be.noulez.body.data.backup.ParseResult
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.ui.components.MessageViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.core.content.FileProvider
import be.noulez.body.timer.RestAlert
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** Types de fichiers exportables. */
enum class ExportKind(val mime: String, val prefix: String, val extension: String) {
    JSON("application/json", "NoulezBody-sauvegarde", "json"),
    CSV_SETS("text/csv", "NoulezBody-series", "csv"),
    CSV_WEIGHTS("text/csv", "NoulezBody-pesees", "csv"),
}

/** Nom horodaté proposé au sélecteur de fichiers, ex. « NoulezBody-sauvegarde-2026-12-12_1530.json ». */
fun ExportKind.fileName(now: LocalDateTime = LocalDateTime.now()): String =
    "$prefix-${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))}.$extension"

fun BackupError.messageRes() = when (this) {
    BackupError.NOT_JSON -> R.string.settings_import_error_not_json
    BackupError.WRONG_FORMAT -> R.string.settings_import_error_format
    BackupError.NEWER_FORMAT -> R.string.settings_import_error_newer_format
    BackupError.NEWER_DATABASE -> R.string.settings_import_error_newer_db
    BackupError.INCONSISTENT_DATA -> R.string.settings_import_error_inconsistent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val backupManager: BackupManager,
    private val csvExporter: CsvExporter,
    private val restAlert: RestAlert,
) : MessageViewModel() {
    /** Sauvegarde prête à être envoyée (feuille de partage Android). */
    private val events = Channel<Uri>(Channel.BUFFERED)
    val sendEvents = events.receiveAsFlow()
    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Sauvegarde valide en attente de confirmation d'import. */
    private val _pendingImport = MutableStateFlow<BackupFile?>(null)
    val pendingImport: StateFlow<BackupFile?> = _pendingImport

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    fun update(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { settingsRepository.update(transform) }

    fun export(kind: ExportKind, uri: Uri) = viewModelScope.launch {
        _busy.value = true
        val ok = try {
            val content = when (kind) {
                ExportKind.JSON -> backupManager.exportJson(BuildConfig.VERSION_NAME)
                // BOM UTF-8 : permet à Excel de reconnaître l'encodage (accents).
                ExportKind.CSV_SETS -> UTF8_BOM + csvExporter.setsCsv()
                ExportKind.CSV_WEIGHTS -> UTF8_BOM + csvExporter.weightsCsv()
            }
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    ?: throw IOException("Flux de sortie indisponible")
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (ok && kind == ExportKind.JSON) markBackedUp()
        _busy.value = false
        message(if (ok) R.string.settings_export_done else R.string.settings_export_failed)
    }

    /** Sauvegarde complète envoyée à soi-même (e-mail, Drive…) : utile pour changer de téléphone. */
    fun sendBackup() = viewModelScope.launch {
        _busy.value = true
        val uri = try {
            val json = backupManager.exportJson(BuildConfig.VERSION_NAME)
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, BACKUP_SHARE_DIR).apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val file = File(dir, ExportKind.JSON.fileName()).apply { writeText(json, Charsets.UTF_8) }
                FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        _busy.value = false
        if (uri == null) {
            message(R.string.settings_export_failed)
        } else {
            markBackedUp()
            events.send(uri)
        }
    }

    private suspend fun markBackedUp() = settingsRepository.update { it.copy(lastBackupAt = System.currentTimeMillis()) }

    /** Fait retentir l'alerte de fin de repos avec les réglages actuels. */
    fun testAlert() = viewModelScope.launch {
        val s = settingsRepository.current()
        if (!s.timerSound && !s.timerVibration) message(R.string.settings_timer_test_nothing)
        restAlert.play(sound = s.timerSound, vibration = s.timerVibration)
    }

    fun readImport(uri: Uri) = viewModelScope.launch {
        _busy.value = true
        val text = try {
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        _busy.value = false
        if (text == null) {
            message(R.string.settings_import_failed)
            return@launch
        }
        when (val r = withContext(Dispatchers.Default) { backupManager.parse(text.removePrefix(UTF8_BOM)) }) {
            is ParseResult.Valid -> _pendingImport.value = r.backup
            is ParseResult.Invalid -> message(r.error.messageRes())
        }
    }

    fun cancelImport() { _pendingImport.value = null }

    fun confirmImport() = viewModelScope.launch {
        val backup = _pendingImport.value ?: return@launch
        _pendingImport.value = null
        _busy.value = true
        val ok = try {
            backupManager.restore(backup)
            true
        } catch (e: Exception) {
            // La restauration est transactionnelle : en cas d'échec, rien n'est modifié.
            android.util.Log.e("Settings", "Import impossible", e)
            false
        }
        _busy.value = false
        message(if (ok) R.string.settings_import_done else R.string.settings_import_failed)
    }
}

/** Sous-dossier du cache partagé via FileProvider (voir res/xml/file_paths.xml). */
private const val BACKUP_SHARE_DIR = "shared/backup"

/** Marque d'ordre des octets UTF-8 (permet à Excel de reconnaître l'encodage). */
private const val UTF8_BOM = "\uFEFF"
