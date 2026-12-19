package be.noulez.body.ui.workout

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.data.db.entity.ExerciseLogWithSets
import be.noulez.body.domain.calc.ProgressComparator
import be.noulez.body.domain.calc.SetPerf
import be.noulez.body.domain.model.SuggestionMode
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.domain.model.allowsAddedLoad
import be.noulez.body.domain.progression.ReasonCodec
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.NumberInputDialog
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.exercises.ExercisePickerDialog
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.guide.ExerciseGuideDialog
import be.noulez.body.ui.guide.rememberGuide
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
    val resources = LocalResources.current
    val workout = state.workout
    val exercises = workout?.sortedExercises.orEmpty()
    val currentExercises by rememberUpdatedState(exercises)
    val pager = rememberPagerState { exercises.size.coerceAtLeast(1) }
    val scope = rememberCoroutineScope()
    val paused = workout?.workout?.isPaused == true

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

    // Exercice affiché : rouvre la séance sur l'exercice en cours (mémorisé en base) et suit
    // l'exercice (et non sa position) quand l'ordre change.
    var shownId by rememberSaveable { mutableStateOf<Long?>(null) }
    val orderKey = exercises.map { it.exerciseLog.id }
    LaunchedEffect(orderKey) {
        if (orderKey.isEmpty()) return@LaunchedEffect
        val target = shownId ?: workout?.let(::resumeExerciseId)
        val index = orderKey.indexOf(target)
        if (index >= 0 && index != pager.currentPage) pager.scrollToPage(index)
        snapshotFlow { pager.settledPage }.collect { page ->
            val id = orderKey.getOrNull(page) ?: return@collect
            if (id != shownId || workout?.workout?.currentExerciseLogId != id) {
                shownId = id
                viewModel.onExerciseShown(id)
            }
        }
    }
    LaunchedEffect(Unit) {
        viewModel.eventFlow.collect { e ->
            if (e is WorkoutEvent.GoToExercise) {
                shownId = e.exerciseLogId
                val index = currentExercises.indexOfFirst { it.exerciseLog.id == e.exerciseLogId }
                if (index >= 0) pager.animateScrollToPage(index)
            }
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

    // Chrono de séance (pauses exclues).
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1_000) } }
    var menu by remember { mutableStateOf(false) }

    // « Ensuite : … » reprend exactement le libellé affiché sur la carte de la série.
    val labeler = remember(resources) {
        SetLabeler { exercise, set ->
            val name = exercise.exerciseLog.exerciseNameSnapshot
            val label = set?.let { setLabels(exercise.sortedSets, resources)[it.id] }
            if (label == null) name else "$name — $label"
        }
    }

    Scaffold(
        topBar = {
            NoulezTopBar(
                title = workout?.workout?.sessionNameSnapshot ?: stringResource(R.string.workout_title),
                onBack = onBack,
            ) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.workout_menu)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.workout_add_exercise)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                            enabled = !paused,
                            onClick = { menu = false; viewModel.openDialog(WorkoutDialog.AddExercise) },
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.workout_reorder)) }, onClick = {
                            menu = false; viewModel.openDialog(WorkoutDialog.Reorder)
                        })
                        DropdownMenuItem(
                            text = { Text(stringResource(if (state.settings.timerSound) R.string.workout_sound_off else R.string.workout_sound_on)) },
                            onClick = { menu = false; viewModel.toggleSound() },
                        )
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
            if (!paused) {
                RestTimerPanel(
                    state.timer, f, soundOn = state.settings.timerSound,
                    onMinus = { viewModel.adjustRest(-15) }, onPlus = { viewModel.adjustRest(15) },
                    onSkip = viewModel::skipRest, onFinishedShown = viewModel::clearFinished, onToggleSound = viewModel::toggleSound,
                )
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (workout == null) return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize()) {
            WorkoutControlBar(
                elapsed = f.elapsed(workout.workout.activeDurationMs(nowMs)),
                paused = paused,
                onPause = viewModel::pause,
                onResume = viewModel::resume,
                onFinish = { viewModel.openDialog(WorkoutDialog.Finish) },
            )
            if (paused) {
                PausedPanel(
                    duration = f.workoutDuration(workout.workout.activeDurationMs(nowMs)),
                    restRemaining = state.timer.takeIf { it.running }?.let { f.clock(it.remainingSec()) },
                    onResume = viewModel::resume,
                    onFinish = { viewModel.openDialog(WorkoutDialog.Finish) },
                    onAbandon = { viewModel.openDialog(WorkoutDialog.Abandon) },
                )
                return@Column
            }
            if (exercises.isEmpty()) {
                // Séance libre qui démarre (1.6.0) : l'utilisateur choisit son premier exercice.
                EmptyState(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    title = stringResource(R.string.free_workout_empty_title),
                    body = stringResource(R.string.free_workout_empty_body),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    actionLabel = stringResource(R.string.workout_add_exercise),
                    onAction = { viewModel.openDialog(WorkoutDialog.AddExercise) },
                )
                return@Column
            }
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
                    textAlign = TextAlign.Center,
                )
                IconButton(
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    enabled = pager.currentPage < exercises.lastIndex,
                ) { Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.workout_next_exercise)) }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { exercises.getOrNull(it)?.exerciseLog?.id ?: it }) { page ->
                val log = exercises.getOrNull(page) ?: return@HorizontalPager
                ExercisePage(log, state, f, viewModel, labeler)
            }
        }
    }

    WorkoutDialogs(state, viewModel)
}

/** Chrono de séance + pause / reprise + fin. */
@Composable
private fun WorkoutControlBar(elapsed: String, paused: Boolean, onPause: () -> Unit, onResume: () -> Unit, onFinish: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        // Sur un écran étroit ou en grande police, les boutons passent à la ligne au lieu d'écraser le chrono.
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val chronoLabel = stringResource(R.string.workout_chrono_label)
            Row(
                Modifier.heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Timer, chronoLabel)
                Spacer(Modifier.width(6.dp))
                Text(elapsed, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.weight(1f))
            val compact = PaddingValues(horizontal = 10.dp)
            if (paused) {
                FilledTonalButton(onClick = onResume, contentPadding = compact, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.workout_resume), maxLines = 1)
                }
            } else {
                FilledTonalButton(onClick = onPause, contentPadding = compact, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Pause, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.workout_pause), maxLines = 1)
                }
            }
            Button(onClick = onFinish, contentPadding = compact, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Stop, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.workout_finish), maxLines = 1)
            }
        }
    }
}

/** Séance en pause : le contenu est masqué pour éviter toute validation involontaire. */
@Composable
private fun PausedPanel(duration: String, restRemaining: String?, onResume: () -> Unit, onFinish: () -> Unit, onAbandon: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Filled.Pause, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.workout_paused_title), style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.workout_paused_duration, duration), textAlign = TextAlign.Center)
        restRemaining?.let { Text(stringResource(R.string.workout_paused_rest, it), textAlign = TextAlign.Center) }
        Button(onClick = onResume, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Filled.PlayArrow, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.workout_resume))
        }
        OutlinedButton(onClick = onFinish, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.workout_finish_title_short))
        }
        TextButton(onClick = onAbandon, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.workout_abandon)) }
    }
}

@Composable
private fun ExercisePage(
    log: ExerciseLogWithSets,
    state: ActiveWorkoutState,
    f: Formatter,
    viewModel: ActiveWorkoutViewModel,
    labeler: SetLabeler,
) {
    val resources = LocalResources.current
    val exercise: ExerciseEntity? = state.exercises[log.exerciseLog.exerciseId]
    val ctx = state.context[log.exerciseLog.exerciseId]
    val bodyweight = exercise?.isBodyweight ?: false
    val loadAllowed = exercise?.let { allowsAddedLoad(it.isBodyweight, it.equipment, it.muscleGroup) } ?: true
    val guide = rememberGuide(exercise?.guideId)
    var showGuide by rememberSaveable(log.exerciseLog.id) { mutableStateOf(false) }
    val sets = log.sortedSets
    val labels = remember(sets, resources) { setLabels(sets, resources) }
    // Séries de travail réalisées lors de la dernière séance, appariées dans l'ordre.
    val previousWorking = ctx?.last?.sortedSets?.filter { it.completed && !it.isWarmup }.orEmpty()
    val workingIndex = remember(sets) { sets.filter { !it.isWarmup }.mapIndexed { i, s -> s.id to i }.toMap() }
    // Série dépliée : choisie par l'utilisateur, sinon la première non validée.
    val chosen = remember { mutableStateMapOf<Long, Long>() }
    val expandedId = chosen[log.exerciseLog.id]?.takeIf { id -> sets.any { it.id == id } } ?: sets.firstOrNull { !it.completed }?.id
    val displayOnly = state.settings.suggestionMode == SuggestionMode.DISPLAY_ONLY
    val hasPendingSuggestion = displayOnly && sets.any {
        !it.completed && (it.suggestedWeightKg != it.targetWeightKg || it.suggestedReps != it.targetReps ||
            it.suggestedDurationSec != it.targetDurationSec || (it.suggestedRestSec != null && it.suggestedRestSec != it.restAfterSetSec))
    }
    val canReplace = sets.any { !it.completed }
    val partlyDone = sets.any { it.completed }
    val added = log.isAddedDuringWorkout
    var menu by remember { mutableStateOf(false) }

    if (showGuide && guide != null) ExerciseGuideDialog(guide) { showGuide = false }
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
                            DropdownMenuItem(text = { Text(stringResource(R.string.workout_exercise_note)) }, onClick = {
                                menu = false; viewModel.openDialog(WorkoutDialog.ExerciseNote(log))
                            })
                            if (added && !partlyDone) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.workout_remove_exercise)) }, onClick = {
                                    menu = false; viewModel.openDialog(WorkoutDialog.RemoveExercise(log))
                                })
                            }
                        }
                    }
                }
                // Adaptation en salle : machine prise → remplacer, ou changer l'ordre des exercices.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (guide != null) {
                        AssistChip(
                            onClick = { showGuide = true },
                            label = { Text(stringResource(R.string.guide_chip)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    if (canReplace) {
                        AssistChip(
                            onClick = { viewModel.openDialog(WorkoutDialog.Replace(log)) },
                            label = { Text(stringResource(if (partlyDone) R.string.workout_replace_remaining else R.string.workout_replace_exercise)) },
                            leadingIcon = { Icon(Icons.Filled.SwapHoriz, null) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                    AssistChip(
                        onClick = { viewModel.openDialog(WorkoutDialog.Reorder) },
                        label = { Text(stringResource(R.string.workout_reorder)) },
                        leadingIcon = { Icon(Icons.Filled.SwapVert, null) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                    // Temps ou motivation en plus : exercice ajouté pour cette séance seulement.
                    AssistChip(
                        onClick = { viewModel.openDialog(WorkoutDialog.AddExercise) },
                        label = { Text(stringResource(R.string.workout_add_exercise)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                if (log.exerciseLog.skipped) Badge(stringResource(R.string.workout_skipped))
                // En séance libre, tous les exercices sont ajoutés : le badge n'apporte rien.
                if (added && state.workout?.workout?.isFree != true) {
                    Badge(stringResource(R.string.workout_added_badge))
                    Text(
                        stringResource(R.string.workout_added_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
            val previous = workingIndex[set.id]?.let { previousWorking.getOrNull(it) }
            SetCard(
                ui = SetUi(
                    set, labels[set.id].orEmpty(), log.isDuration, loadAllowed, bodyweight,
                    previous = previous?.let { f.setText(if (loadAllowed) it.actualWeightKg else null, it.actualReps, it.actualDurationSec, bodyweight) },
                    trend = previous?.takeIf { set.completed }?.let {
                        ProgressComparator.compare(
                            SetPerf(if (loadAllowed) set.actualWeightKg else null, set.actualReps, set.actualDurationSec),
                            SetPerf(if (loadAllowed) it.actualWeightKg else null, it.actualReps, it.actualDurationSec),
                            log.isDuration,
                        )
                    },
                ),
                f = f,
                expanded = set.id == expandedId,
                showSuggestion = displayOnly,
                chronoStart = state.chrono?.takeIf { it.setId == set.id }?.startElapsed,
                onExpand = { chosen[log.exerciseLog.id] = set.id },
                onStep = { field, dir -> viewModel.step(set, field, dir) },
                onEdit = { field -> viewModel.openDialog(WorkoutDialog.Value(set, field, field == SetValueField.WEIGHT)) },
                onToggle = {
                    chosen.remove(log.exerciseLog.id)
                    viewModel.toggleDone(set, labeler)
                },
                onChronoStart = { viewModel.startChrono(set) },
                onChronoStop = viewModel::stopChrono,
                onDelete = if (added && !set.completed && sets.size > 1) ({ viewModel.deleteSet(set) }) else null,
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
            // Objectif de la méthode : progresser, ou au moins maintenir, série par série.
            val previous = last.sortedSets.filter { it.completed && !it.isWarmup }
            val done = log.sortedSets.filter { it.completed && !it.isWarmup }
            val trend = ProgressComparator.exercise(
                done.map { SetPerf(if (loadAllowed) it.actualWeightKg else null, it.actualReps, it.actualDurationSec) },
                previous.map { SetPerf(if (loadAllowed) it.actualWeightKg else null, it.actualReps, it.actualDurationSec) },
                log.isDuration,
            )
            Text(
                when {
                    trend == null || done.isEmpty() -> stringResource(R.string.workout_objective)
                    else -> stringResource(R.string.workout_objective_progress, trend.up, trend.same, trend.down)
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                SetValueField.REST -> stringResource(R.string.workout_rest_field_seconds) to s.effectiveRestSec.toString()
            }
            NumberInputDialog(
                title = title, initial = initial, decimal = d.decimal, onDismiss = dismiss,
                allowEmpty = d.field == SetValueField.RPE || d.field == SetValueField.WEIGHT || d.field == SetValueField.REST,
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
            exercises = state.exercises.values.filter { it.id != d.log.exerciseLog.exerciseId && !it.archived }.sortedBy { it.name.lowercase() },
            multiSelect = false, onDismiss = dismiss,
            onConfirm = { ids -> ids.firstOrNull()?.let { viewModel.replace(d.log, it) } ?: dismiss() },
            onCreateRequest = null,
        )
        WorkoutDialog.AddExercise -> ExercisePickerDialog(
            exercises = state.exercises.values.filter { !it.archived }.sortedBy { it.name.lowercase() },
            multiSelect = false, onDismiss = dismiss,
            onConfirm = { ids -> ids.firstOrNull()?.let { viewModel.addExercise(it) } ?: dismiss() },
            onCreateRequest = null,
        )
        is WorkoutDialog.RemoveExercise -> ConfirmDialog(
            title = stringResource(R.string.workout_remove_exercise_title),
            body = stringResource(R.string.workout_remove_exercise_body, d.log.exerciseLog.exerciseNameSnapshot),
            confirmLabel = stringResource(R.string.workout_remove_exercise), onConfirm = { viewModel.removeExercise(d.log) }, onDismiss = dismiss,
        )
        WorkoutDialog.Reorder -> ReorderDialog(
            exercises = state.workout?.sortedExercises.orEmpty(),
            onDismiss = dismiss,
            onConfirm = viewModel::reorder,
        )
        WorkoutDialog.Finish -> ConfirmDialog(
            title = stringResource(R.string.workout_finish_title),
            body = stringResource(
                if (state.workout?.exercises.isNullOrEmpty()) R.string.free_workout_finish_empty_body else R.string.workout_finish_body,
            ),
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
