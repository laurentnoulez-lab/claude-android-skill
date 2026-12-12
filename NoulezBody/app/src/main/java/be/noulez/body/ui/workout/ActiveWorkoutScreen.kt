package be.noulez.body.ui.workout

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogWithSets
import be.noulez.body.domain.model.SuggestionMode
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.model.allowsAddedLoad
import be.noulez.body.domain.progression.ReasonCodec
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.NumberInputDialog
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.exercises.ExercisePickerDialog
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.rememberFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ActiveWorkoutScreen(
    onBack: () -> Unit,
    onFinished: (Long) -> Unit,
    onAbandoned: () -> Unit,
    viewModel: ActiveWorkoutViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val f = rememberFormatter()
    val context = LocalContext.current
    val workout = state.workout
    val exercises = workout?.sortedExercises.orEmpty()
    val pager = rememberPagerState { exercises.size.coerceAtLeast(1) }
    val scope = rememberCoroutineScope()

    // La navigation suit le statut enregistré : terminé → récapitulatif, abandonné → retour.
    LaunchedEffect(state.loading, workout?.workout?.status) {
        when {
            state.loading -> Unit
            workout == null -> onBack()
            workout.workout.status == WorkoutStatus.COMPLETED -> onFinished(workout.workout.id)
            workout.workout.status == WorkoutStatus.ABANDONED -> onAbandoned()
            else -> Unit
        }
    }
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            if (e is WorkoutEvent.GoToExercise && e.index in 0 until pager.pageCount) pager.animateScrollToPage(e.index)
        }
    }

    // Écran maintenu allumé pendant la séance (réglage).
    val view = LocalView.current
    DisposableEffect(state.settings.keepScreenOn) {
        view.keepScreenOn = state.settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    // Notifications (Android 13+) : nécessaires pour l'alerte de fin de repos écran éteint.
    var notificationsDenied by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsDenied = !granted
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Durée écoulée depuis le début de la séance.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1_000) } }
    var menu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            NoulezTopBar(
                title = workout?.let {
                    it.workout.sessionNameSnapshot + " · " + f.workoutDuration(nowMs - it.workout.startedAt)
                } ?: stringResource(R.string.workout_title),
                onBack = onBack,
            ) {
                TextButton(onClick = { viewModel.openDialog(WorkoutDialog.Finish) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.workout_finish))
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.workout_workout_note)) }, onClick = {
                            menu = false; viewModel.openDialog(WorkoutDialog.WorkoutNote)
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.workout_abandon)) }, onClick = {
                            menu = false; viewModel.openDialog(WorkoutDialog.Abandon)
                        })
                    }
                }
            }
        },
        bottomBar = {
            RestTimerPanel(
                state.timer, f, onMinus = { viewModel.adjustRest(-15) }, onPlus = { viewModel.adjustRest(15) },
                onSkip = viewModel::skipRest, onFinishedShown = viewModel::clearFinished,
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (workout == null || exercises.isEmpty()) return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (notificationsDenied) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.NotificationsOff, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.workout_notification_permission), style = MaterialTheme.typography.bodySmall)
                }
            }
            // Navigation entre exercices (grands boutons, utilisables d'une main).
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                    enabled = pager.currentPage > 0,
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.workout_previous_exercise)) }
                Text(
                    stringResource(R.string.workout_exercise_of, pager.currentPage + 1, exercises.size),
                    style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    enabled = pager.currentPage < exercises.lastIndex,
                ) { Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.workout_next_exercise)) }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { exercises.getOrNull(it)?.exerciseLog?.id ?: it }) { page ->
                val log = exercises.getOrNull(page) ?: return@HorizontalPager
                ExercisePage(log, state, f, viewModel)
            }
        }
    }

    WorkoutDialogs(state, viewModel)
}

@Composable
private fun ExercisePage(log: ExerciseLogWithSets, state: ActiveWorkoutState, f: Formatter, viewModel: ActiveWorkoutViewModel) {
    val resources = LocalResources.current
    val exercise: ExerciseEntity? = state.exercises[log.exerciseLog.exerciseId]
    val ctx = state.context[log.exerciseLog.exerciseId]
    val bodyweight = exercise?.isBodyweight ?: false
    val loadAllowed = exercise?.let { allowsAddedLoad(it.isBodyweight, it.equipment, it.muscleGroup) } ?: true
    val sets = log.sortedSets
    val labels = remember(sets, resources) {
        var n = 0
        sets.associate { it.id to if (it.isWarmup) resources.getString(R.string.editor_warmup_short) else resources.getString(R.string.editor_set_label, ++n) }
    }
    // Série dépliée : choisie par l'utilisateur, sinon la première non validée.
    val chosen = remember { mutableStateMapOf<Long, Long>() }
    val expandedId = chosen[log.exerciseLog.id]?.takeIf { id -> sets.any { it.id == id } } ?: sets.firstOrNull { !it.completed }?.id
    val displayOnly = state.settings.suggestionMode == SuggestionMode.DISPLAY_ONLY
    val hasPendingSuggestion = displayOnly && sets.any {
        !it.completed && (it.suggestedWeightKg != it.targetWeightKg || it.suggestedReps != it.targetReps ||
            it.suggestedDurationSec != it.targetDurationSec || (it.suggestedRestSec != null && it.suggestedRestSec != it.restAfterSetSec))
    }
    var menu by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        log.exerciseLog.exerciseNameSnapshot, style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (log.exerciseLog.skipped) R.string.workout_unskip_exercise else R.string.workout_skip_exercise)) },
                                onClick = { menu = false; viewModel.setSkipped(log, !log.exerciseLog.skipped) },
                            )
                            if (sets.none { it.completed }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.workout_replace_exercise)) }, onClick = {
                                    menu = false; viewModel.openDialog(WorkoutDialog.Replace(log))
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.workout_exercise_note)) }, onClick = {
                                menu = false; viewModel.openDialog(WorkoutDialog.ExerciseNote(log))
                            })
                        }
                    }
                }
                if (log.exerciseLog.skipped) Badge(stringResource(R.string.workout_skipped))
                ExerciseContextCard(log, ctx, f, bodyweight, loadAllowed)
                ReasonCodec.decode(log.exerciseLog.suggestionCode, log.exerciseLog.suggestionSetNumber, log.exerciseLog.suggestionValue)?.let { reason ->
                    Text("→ " + f.reason(reason), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (hasPendingSuggestion) {
                    FilledTonalButton(onClick = { viewModel.applySuggestions(log) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.workout_apply_suggestions))
                    }
                }
                if (log.exerciseLog.notes.isNotBlank()) {
                    Text(log.exerciseLog.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(sets, key = { it.id }) { set ->
            SetCard(
                ui = SetUi(set, labels[set.id].orEmpty(), log.isDuration, loadAllowed, bodyweight),
                f = f,
                expanded = set.id == expandedId,
                showSuggestion = displayOnly,
                chronoStart = state.chrono?.takeIf { it.setId == set.id }?.startElapsed,
                onExpand = { chosen[log.exerciseLog.id] = set.id },
                onStep = { field, dir -> viewModel.step(set, field, dir) },
                onEdit = { field -> viewModel.openDialog(WorkoutDialog.Value(set, field, field == SetValueField.WEIGHT)) },
                onToggle = {
                    chosen.remove(log.exerciseLog.id)
                    viewModel.toggleDone(set) { next, index ->
                        val name = next.exerciseLog.exerciseNameSnapshot
                        if (index < 0) name else name + " — " + resources.getString(R.string.workout_next_set, index + 1)
                    }
                },
                onChronoStart = { viewModel.startChrono(set) },
                onChronoStop = viewModel::stopChrono,
            )
        }
        item(key = "footer") {
            OutlinedButton(onClick = { viewModel.addSet(log) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.workout_add_set))
            }
        }
    }
}

@Composable
private fun ExerciseContextCard(
    log: ExerciseLogWithSets,
    ctx: ExerciseContext?,
    f: Formatter,
    bodyweight: Boolean,
    loadAllowed: Boolean,
) {
    SectionCard {
        val last = ctx?.last
        if (last == null) {
            Text(stringResource(R.string.workout_last_time_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringResource(R.string.workout_last_time, f.date(last.workoutStartedAt)), style = MaterialTheme.typography.labelLarge)
            Text(
                last.sortedSets.filter { it.completed && !it.isWarmup }.joinToString(" · ") {
                    f.setText(if (loadAllowed) it.actualWeightKg else null, it.actualReps, it.actualDurationSec, bodyweight)
                }.ifBlank { stringResource(R.string.dash) },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        val r = ctx?.records
        val recordText = when {
            r == null -> null
            log.isDuration -> r.bestDurationSec?.let { f.seconds(it) }
            loadAllowed && r.maxWeightKg != null && r.maxWeightKg > 0 -> f.kg(r.maxWeightKg)
            else -> r.bestSetVolume?.let { f.volume(it) }
        }
        recordText?.let { Text(stringResource(R.string.workout_record, it), style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun WorkoutDialogs(state: ActiveWorkoutState, viewModel: ActiveWorkoutViewModel) {
    val dismiss = { viewModel.openDialog(null) }
    when (val d = state.dialog) {
        null -> Unit
        is WorkoutDialog.Value -> {
            val s = d.set
            val (title, initial) = when (d.field) {
                SetValueField.WEIGHT -> stringResource(R.string.editor_target_weight) to plain(s.actualWeightKg)
                SetValueField.REPS -> stringResource(R.string.workout_reps) to (s.actualReps?.toString() ?: "")
                SetValueField.DURATION -> stringResource(R.string.editor_target_duration) to (s.actualDurationSec?.toString() ?: "")
                SetValueField.RPE -> stringResource(R.string.workout_rpe) to (s.rpe?.toString() ?: "")
            }
            NumberInputDialog(
                title = title, initial = initial, decimal = d.decimal, onDismiss = dismiss,
                allowEmpty = d.field == SetValueField.RPE || d.field == SetValueField.WEIGHT,
                onConfirm = { viewModel.setValue(s, d.field, it) },
            )
        }
        is WorkoutDialog.ExerciseNote -> NoteDialog(
            stringResource(R.string.workout_exercise_note), d.log.exerciseLog.notes, dismiss,
        ) { viewModel.saveExerciseNote(d.log, it) }
        WorkoutDialog.WorkoutNote -> NoteDialog(
            stringResource(R.string.workout_workout_note), state.workout?.workout?.notes.orEmpty(), dismiss, viewModel::saveWorkoutNote,
        )
        is WorkoutDialog.Replace -> ExercisePickerDialog(
            exercises = state.exercises.values.filter { it.id != d.log.exerciseLog.exerciseId }.sortedBy { it.name.lowercase() },
            multiSelect = false, onDismiss = dismiss,
            onConfirm = { ids -> ids.firstOrNull()?.let { viewModel.replace(d.log, it) } ?: dismiss() },
            onCreateRequest = null,
        )
        WorkoutDialog.Finish -> ConfirmDialog(
            title = stringResource(R.string.workout_finish_title), body = stringResource(R.string.workout_finish_body),
            confirmLabel = stringResource(R.string.workout_finish), onConfirm = viewModel::finish, onDismiss = dismiss,
        )
        WorkoutDialog.Abandon -> ConfirmDialog(
            title = stringResource(R.string.workout_abandon_title), body = stringResource(R.string.workout_abandon_body),
            confirmLabel = stringResource(R.string.workout_abandon), onConfirm = viewModel::abandon, onDismiss = dismiss,
        )
    }
}

private fun plain(value: Double?): String = value?.let {
    if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',')
}.orEmpty()

