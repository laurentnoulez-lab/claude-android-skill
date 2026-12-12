package be.noulez.body.ui.programs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.db.entity.SessionSummary
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun ProgramDetailScreen(
    onBack: () -> Unit,
    onEditSession: (Long) -> Unit,
    onOpenWorkout: (Long) -> Unit,
    viewModel: ProgramDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    LaunchedEffect(Unit) { viewModel.launcher.openWorkout.collect(onOpenWorkout) }
    val copySuffix = stringResource(R.string.program_copy_suffix)
    val haptic = LocalHapticFeedback.current
    val program = state.program

    LaunchedEffect(state.loading, program) { if (!state.loading && program == null) onBack() }

    var order by remember(state.sessions) { mutableStateOf(state.sessions) }
    val listState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val f = order.indexOfFirst { it.session.id == from.key }
        val t = order.indexOfFirst { it.session.id == to.key }
        if (f >= 0 && t >= 0) {
            order = order.toMutableList().apply { add(t, removeAt(f)) }
            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    Scaffold(
        topBar = {
            NoulezTopBar(program?.name.orEmpty(), onBack = onBack) {
                IconButton(onClick = { viewModel.openDialog(ProgramDetailDialog.EditProgram) }) {
                    Icon(Icons.Filled.Edit, stringResource(R.string.program_edit))
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { viewModel.openDialog(ProgramDetailDialog.EditSession(null)) },
                icon = { Icon(Icons.Filled.Add, null) }, text = { Text(stringResource(R.string.sessions_new)) },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (program != null && program.description.isNotBlank()) {
                item(key = "desc") {
                    Text(program.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!state.loading && order.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.AutoMirrored.Filled.List, title = stringResource(R.string.sessions_empty_title),
                        body = stringResource(R.string.sessions_empty_body),
                        actionLabel = stringResource(R.string.sessions_new),
                        onAction = { viewModel.openDialog(ProgramDetailDialog.EditSession(null)) },
                    )
                }
            }
            items(order, key = { it.session.id }) { s ->
                ReorderableItem(reorder, key = s.session.id) { dragging ->
                    SessionCard(
                        s, dragging,
                        onClick = { onEditSession(s.session.id) },
                        onStart = { viewModel.start(s.session.id) },
                        dragHandle = {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) },
                                    onDragStopped = { viewModel.reorder(order.map { it.session.id }) },
                                ),
                            ) { Icon(Icons.Filled.DragHandle, stringResource(R.string.action_drag)) }
                        },
                        menu = { close ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, onClick = {
                                close(); viewModel.openDialog(ProgramDetailDialog.EditSession(s.session))
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = {
                                close(); viewModel.duplicateSession(s.session.id, copySuffix)
                            })
                            DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, onClick = {
                                close(); viewModel.deleteSession(s.session)
                            })
                        },
                    )
                }
            }
        }
    }

    when (val d = state.dialog) {
        ProgramDetailDialog.EditProgram -> if (program != null) NameDialog(
            title = stringResource(R.string.program_edit), nameLabel = stringResource(R.string.program_name),
            secondLabel = stringResource(R.string.program_description), initialName = program.name,
            initialSecond = program.description, onDismiss = { viewModel.openDialog(null) }, onSave = viewModel::saveProgram,
        )
        is ProgramDetailDialog.EditSession -> NameDialog(
            title = stringResource(if (d.session == null) R.string.sessions_new else R.string.session_edit),
            nameLabel = stringResource(R.string.session_name), secondLabel = stringResource(R.string.session_notes),
            initialName = d.session?.name.orEmpty(), initialSecond = d.session?.notes.orEmpty(),
            onDismiss = { viewModel.openDialog(null) },
            onSave = { n, notes -> viewModel.saveSession(n, notes, onEditSession) },
        )
        null -> Unit
    }
}

@Composable
private fun SessionCard(
    s: SessionSummary,
    dragging: Boolean,
    onClick: () -> Unit,
    onStart: () -> Unit,
    dragHandle: @Composable () -> Unit,
    menu: @Composable (close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dragging) 8.dp else 0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            dragHandle()
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(s.session.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    pluralStringResource(R.plurals.session_exercise_count, s.exerciseCount, s.exerciseCount),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s.session.notes.isNotBlank()) {
                    Text(s.session.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                }
            }
            FilledTonalButton(onClick = onStart, enabled = s.exerciseCount > 0) {
                Icon(Icons.Filled.PlayArrow, null)
                Text(stringResource(R.string.action_start))
            }
            Box {
                IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
            }
        }
    }
}
