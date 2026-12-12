package be.noulez.body.ui.programs

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.ui.components.AddFab
import be.noulez.body.data.db.entity.ProgramSummary
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun ProgramListScreen(
    onOpen: (Long) -> Unit,
    onHistory: () -> Unit,
    viewModel: ProgramListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.program_share_chooser)
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SHARE_MIME)) { viewModel.saveTo(it) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::readImport) }
    LaunchedEffect(viewModel) {
        viewModel.shareEvents.collect { e ->
            when (e) {
                is ProgramShareEvent.Send -> {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = SHARE_MIME
                        putExtra(Intent.EXTRA_STREAM, e.uri)
                        clipData = ClipData.newRawUri("", e.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        context.startActivity(Intent.createChooser(send, chooserTitle))
                    } catch (_: ActivityNotFoundException) {
                        // Aucune application de partage : l'utilisateur peut toujours enregistrer le fichier.
                    }
                }
                is ProgramShareEvent.SaveAs -> saveFile.launch(e.fileName)
                is ProgramShareEvent.Open -> onOpen(e.programId)
            }
        }
    }
    val copySuffix = stringResource(R.string.program_copy_suffix)
    val haptic = LocalHapticFeedback.current

    var order by remember(state.active) { mutableStateOf(state.active) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fromIdx = order.indexOfFirst { it.program.id == from.key }
        val toIdx = order.indexOfFirst { it.program.id == to.key }
        if (fromIdx >= 0 && toIdx >= 0) {
            order = order.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    Scaffold(
        topBar = {
            NoulezTopBar(stringResource(R.string.programs_title)) {
                // Fichiers « application/json » ; certains supports transmettent le type générique.
                IconButton(onClick = { runCatching { openFile.launch(arrayOf(SHARE_MIME, "application/octet-stream", "text/plain")) } }) {
                    Icon(Icons.Filled.FileOpen, stringResource(R.string.programs_import))
                }
                IconButton(onClick = onHistory) { Icon(Icons.Filled.History, stringResource(R.string.action_history)) }
            }
        },
        floatingActionButton = {
            AddFab(stringResource(R.string.programs_new), viewModel::create)
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        if (!state.loading && state.active.isEmpty() && state.archived.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.EventNote, title = stringResource(R.string.programs_empty_title),
                body = stringResource(R.string.programs_empty_body), actionLabel = stringResource(R.string.programs_new),
                onAction = viewModel::create, modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(order, key = { it.program.id }) { p ->
                ReorderableItem(reorder, key = p.program.id) { dragging ->
                    ProgramCard(
                        p, isActive = p.program.id == state.activeProgramId, dragging = dragging,
                        onClick = { onOpen(p.program.id) },
                        dragHandle = {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                    onDragStopped = { viewModel.reorder(order.map { it.program.id }) },
                                ),
                            ) { Icon(Icons.Filled.DragHandle, stringResource(R.string.action_drag)) }
                        },
                        menu = { close ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, onClick = { close(); viewModel.edit(p.program) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = { close(); viewModel.duplicate(p.program.id, copySuffix) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_share)) }, onClick = { close(); viewModel.openShare(p.program) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.programs_set_active)) }, onClick = { close(); viewModel.setActive(p.program) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_archive)) }, onClick = { close(); viewModel.setArchived(p.program, true) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { close(); viewModel.delete(p.program) })
                        },
                    )
                }
            }
            if (state.archived.isNotEmpty()) {
                item(key = "archived-header") {
                    Text(stringResource(R.string.programs_archived), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                }
                items(state.archived, key = { "a-${it.program.id}" }) { p ->
                    ProgramCard(
                        p, isActive = false, dragging = false, onClick = { onOpen(p.program.id) }, dragHandle = null,
                        menu = { close ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_unarchive)) }, onClick = { close(); viewModel.setArchived(p.program, false) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = { close(); viewModel.duplicate(p.program.id, copySuffix) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_share)) }, onClick = { close(); viewModel.openShare(p.program) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = { close(); viewModel.delete(p.program) })
                        },
                    )
                }
            }
        }
    }

    state.editing?.let { p ->
        NameDialog(
            title = stringResource(if (p.id == 0L) R.string.programs_new else R.string.program_edit),
            nameLabel = stringResource(R.string.program_name), secondLabel = stringResource(R.string.program_description),
            initialName = p.name, initialSecond = p.description, onDismiss = viewModel::dismiss, onSave = viewModel::save,
        )
    }
    state.sharing?.let { p ->
        ShareProgramDialog(p, onDismiss = viewModel::dismissShare, onSend = viewModel::send, onSave = viewModel::requestSave)
    }
    state.importPreview?.let { preview ->
        ImportProgramDialog(preview, onDismiss = viewModel::dismissImport, onConfirm = viewModel::confirmImport)
    }
}

private const val SHARE_MIME = "application/json"

@Composable
private fun ProgramCard(
    p: ProgramSummary,
    isActive: Boolean,
    dragging: Boolean,
    onClick: () -> Unit,
    dragHandle: (@Composable () -> Unit)?,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 8.dp else 0.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            dragHandle?.invoke()
            Column(Modifier.weight(1f).padding(start = if (dragHandle == null) 12.dp else 0.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.program.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                    if (isActive) Badge(stringResource(R.string.programs_active))
                }
                if (p.program.description.isNotBlank()) {
                    Text(p.program.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
                Text(
                    pluralStringResource(R.plurals.program_session_count, p.sessionCount, p.sessionCount),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
            }
        }
    }
}
