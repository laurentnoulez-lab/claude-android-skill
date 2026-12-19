package be.noulez.body.ui.programs

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import be.noulez.body.BuildConfig
import be.noulez.body.R
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.db.entity.ProgramSummary
import be.noulez.body.data.repository.ProgramRepository
import be.noulez.body.data.repository.SettingsRepository
import be.noulez.body.data.share.IncomingShare
import be.noulez.body.data.share.ProgramImportPreview
import be.noulez.body.data.share.ProgramParseResult
import be.noulez.body.data.share.ProgramShareError
import be.noulez.body.data.share.ProgramShareManager
import be.noulez.body.ui.components.MessageViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProgramListState(
    val loading: Boolean = true,
    val active: List<ProgramSummary> = emptyList(),
    val archived: List<ProgramSummary> = emptyList(),
    val activeProgramId: Long? = null,
    /** Programme en cours d'édition (id 0 = création). */
    val editing: ProgramEntity? = null,
    /** Entraînement dont le dialogue de partage est ouvert. */
    val sharing: ProgramEntity? = null,
    /** Import en attente de confirmation. */
    val importPreview: ProgramImportPreview? = null,
)

/** Actions système déclenchées par le ViewModel et exécutées par l'écran. */
sealed interface ProgramShareEvent {
    /** Ouvre la feuille de partage Android avec ce fichier. */
    data class Send(val uri: Uri) : ProgramShareEvent
    /** Ouvre le sélecteur « Enregistrer sous » avec ce nom proposé. */
    data class SaveAs(val fileName: String) : ProgramShareEvent
    /** Ouvre l'entraînement importé. */
    data class Open(val programId: Long) : ProgramShareEvent
}

private data class PendingSave(val programId: Long, val includeWeights: Boolean)

@HiltViewModel
class ProgramListViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: ProgramRepository,
    private val settingsRepository: SettingsRepository,
    private val shareManager: ProgramShareManager,
    private val incomingShare: IncomingShare,
) : MessageViewModel() {
    private val editing = MutableStateFlow<ProgramEntity?>(null)
    private val sharing = MutableStateFlow<ProgramEntity?>(null)
    private val importPreview = MutableStateFlow<ProgramImportPreview?>(null)
    private var pendingSave: PendingSave? = null

    private val events = Channel<ProgramShareEvent>(Channel.BUFFERED)
    val shareEvents: Flow<ProgramShareEvent> = events.receiveAsFlow()

    val state: StateFlow<ProgramListState> = combine(
        repository.observePrograms(), settingsRepository.settings, editing, sharing, importPreview,
    ) { list, s, e, sh, ip ->
        ProgramListState(
            loading = false,
            active = list.filter { !it.program.archived },
            archived = list.filter { it.program.archived },
            activeProgramId = s.activeProgramId,
            editing = e,
            sharing = sh,
            importPreview = ip,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProgramListState())

    init {
        // Fichier reçu d'une autre application : lu dès que cet écran est affiché.
        viewModelScope.launch {
            incomingShare.uri.filterNotNull().collect { incomingShare.consume()?.let { readImport(it) } }
        }
    }

    fun create() { editing.value = ProgramEntity(name = "") }
    fun edit(p: ProgramEntity) { editing.value = p }
    fun dismiss() { editing.value = null }

    fun save(name: String, description: String) = viewModelScope.launch {
        val current = editing.value ?: return@launch
        editing.value = null
        if (current.id == 0L) {
            val id = repository.createProgram(name, description)
            // Le premier entraînement créé devient l'entraînement actif.
            if (settingsRepository.current().activeProgramId == null) settingsRepository.update { it.copy(activeProgramId = id) }
        } else {
            repository.updateProgram(current.copy(name = name, description = description))
        }
    }

    fun duplicate(id: Long, suffix: String) = viewModelScope.launch {
        repository.duplicateProgram(id, suffix)?.let { message(R.string.program_duplicated) }
    }

    fun setArchived(p: ProgramEntity, archived: Boolean) = viewModelScope.launch { repository.setProgramArchived(p.id, archived) }

    fun setActive(p: ProgramEntity) = viewModelScope.launch {
        settingsRepository.update { it.copy(activeProgramId = p.id) }
        message(R.string.program_now_active, p.name)
    }

    fun delete(p: ProgramEntity) = viewModelScope.launch {
        val snapshot = repository.deleteProgram(p.id) ?: return@launch
        message(R.string.program_deleted, p.name, undo = { repository.restoreProgram(snapshot) })
    }

    // ============================== Partage ===================================================

    fun openShare(p: ProgramEntity) { sharing.value = p }
    fun dismissShare() { sharing.value = null }

    private suspend fun encode(programId: Long, includeWeights: Boolean): Pair<String, String>? {
        val file = shareManager.export(programId, BuildConfig.VERSION_NAME, includeWeights) ?: return null
        return ProgramShareManager.fileName(file.program.name) to shareManager.encode(file)
    }

    /** Écrit le fichier dans le cache privé et le transmet à la feuille de partage Android. */
    fun send(includeWeights: Boolean) = viewModelScope.launch {
        val program = sharing.value ?: return@launch
        sharing.value = null
        val uri = try {
            val (name, json) = encode(program.id, includeWeights) ?: return@launch
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
                // Seul le dernier fichier partagé est conservé.
                dir.listFiles()?.forEach { it.delete() }
                val file = File(dir, name).apply { writeText(json, Charsets.UTF_8) }
                FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (uri == null) message(R.string.program_share_failed) else events.send(ProgramShareEvent.Send(uri))
    }

    /** Demande à l'écran d'ouvrir « Enregistrer sous » ; l'écriture se fait dans [saveTo]. */
    fun requestSave(includeWeights: Boolean) = viewModelScope.launch {
        val program = sharing.value ?: return@launch
        sharing.value = null
        pendingSave = PendingSave(program.id, includeWeights)
        events.send(ProgramShareEvent.SaveAs(ProgramShareManager.fileName(program.name)))
    }

    fun saveTo(uri: Uri?) = viewModelScope.launch {
        val pending = pendingSave ?: return@launch
        pendingSave = null
        if (uri == null) return@launch
        val ok = try {
            val (_, json) = encode(pending.programId, pending.includeWeights) ?: return@launch
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    ?: throw IOException("Flux de sortie indisponible")
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
        message(if (ok) R.string.program_share_saved else R.string.program_share_failed)
    }

    // ============================== Import ====================================================

    fun readImport(uri: Uri) = viewModelScope.launch {
        val outcome = try {
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    // Lecture bornée : un fichier anormalement gros n'est pas chargé en mémoire.
                    input.readBounded(MAX_FILE_BYTES)?.let { ReadOutcome.Text(it.toString(Charsets.UTF_8)) } ?: ReadOutcome.TooLarge
                } ?: ReadOutcome.Failed
            }
        } catch (_: IOException) {
            ReadOutcome.Failed
        } catch (_: SecurityException) {
            ReadOutcome.Failed
        }
        val text = when (outcome) {
            ReadOutcome.Failed -> return@launch message(R.string.program_import_error_read)
            ReadOutcome.TooLarge -> return@launch message(R.string.program_import_error_too_large)
            is ReadOutcome.Text -> outcome.value
        }
        when (val r = withContext(Dispatchers.Default) { shareManager.parse(text) }) {
            is ProgramParseResult.Invalid -> message(r.error.messageRes())
            is ProgramParseResult.Valid ->
                importPreview.value = shareManager.preview(r.file, context.getString(R.string.program_imported_suffix))
        }
    }

    fun dismissImport() { importPreview.value = null }

    fun confirmImport() = viewModelScope.launch {
        val preview = importPreview.value ?: return@launch
        importPreview.value = null
        val id = shareManager.import(preview.file, context.getString(R.string.program_imported_suffix))
        if (settingsRepository.current().activeProgramId == null) settingsRepository.update { it.copy(activeProgramId = id) }
        message(R.string.program_imported, preview.programName)
        events.send(ProgramShareEvent.Open(id))
    }

    fun reorder(ids: List<Long>) = viewModelScope.launch { repository.reorderPrograms(ids + state.value.archived.map { it.program.id }) }
}

private const val SHARE_DIR = "shared"
private const val MAX_FILE_BYTES = ProgramShareManager.MAX_FILE_CHARS * 4

private sealed interface ReadOutcome {
    data class Text(val value: String) : ReadOutcome
    data object TooLarge : ReadOutcome
    data object Failed : ReadOutcome
}

/** Lit au plus [limit] octets ; `null` si le flux est plus long. */
private fun InputStream.readBounded(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        total += n
        if (total > limit) return null
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

fun ProgramShareError.messageRes(): Int = when (this) {
    ProgramShareError.NOT_JSON -> R.string.program_import_error_not_json
    ProgramShareError.WRONG_FORMAT -> R.string.program_import_error_format
    ProgramShareError.NEWER_FORMAT -> R.string.program_import_error_newer
    ProgramShareError.INVALID_CONTENT -> R.string.program_import_error_invalid
    ProgramShareError.TOO_LARGE -> R.string.program_import_error_too_large
    ProgramShareError.READ_FAILED -> R.string.program_import_error_read
}
