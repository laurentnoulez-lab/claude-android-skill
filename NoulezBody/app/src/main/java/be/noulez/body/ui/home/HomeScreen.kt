package be.noulez.body.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.domain.calc.BmiCalculator
import be.noulez.body.ui.body.WeightDialogs
import be.noulez.body.ui.body.WeightEntryViewModel
import be.noulez.body.ui.components.DeltaText
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.Sparkline
import be.noulez.body.ui.components.StatTile
import be.noulez.body.ui.components.StatTileRow
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.workout.rememberElapsedTicker
import be.noulez.body.ui.workout.valueText
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun HomeScreen(
    onOpenWorkout: (Long) -> Unit,
    onOpenPrograms: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenWorkoutDetail: (Long) -> Unit,
    onOpenBody: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
    weightViewModel: WeightEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val weightDialog by weightViewModel.dialog.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    MessageEffect(weightViewModel)
    LaunchedEffect(Unit) { viewModel.launcher.openWorkout.collect(onOpenWorkout) }
    val f = rememberFormatter()

    Scaffold(
        topBar = {
            NoulezTopBar(stringResource(R.string.app_name)) {
                IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.action_settings)) }
                IconButton(onClick = onAbout) { Icon(Icons.Filled.Info, stringResource(R.string.action_about)) }
            }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (state.loading) return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val hour = LocalTime.now().hour
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_logo), null, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        stringResource(
                            when {
                                hour < 12 -> R.string.home_greeting_morning
                                hour < 18 -> R.string.home_greeting_afternoon
                                else -> R.string.home_greeting_evening
                            },
                        ),
                        style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() },
                    )
                    Text(f.dayLong(LocalDate.now()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Séance en cours (reprise) ou prochaine séance.
            val inProgress = state.inProgress
            if (inProgress != null) {
                SectionCard(title = stringResource(R.string.home_in_progress_title), containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text(inProgress.sessionNameSnapshot, style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.home_in_progress_since, f.time(inProgress.startedAt)))
                    val timer by viewModel.timer.collectAsStateWithLifecycle()
                    val tick = rememberElapsedTicker(timer.running && !timer.paused)
                    when {
                        inProgress.isPaused -> Badge(stringResource(R.string.home_in_progress_paused))
                        timer.running && timer.workoutId == inProgress.id -> Text(
                            stringResource(R.string.home_in_progress_rest, f.clock(timer.remainingSec(tick))),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Button(onClick = { onOpenWorkout(inProgress.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_resume))
                    }
                }
            } else {
                val next = state.next
                if (next != null) {
                    SectionCard(title = stringResource(R.string.home_next_session), containerColor = MaterialTheme.colorScheme.primaryContainer) {
                        Text(next.session.name, style = MaterialTheme.typography.titleLarge)
                        Text(next.program.name, style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { viewModel.start(next.session.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.action_start))
                        }
                    }
                } else {
                    SectionCard(title = stringResource(R.string.home_no_program_title)) {
                        Text(stringResource(R.string.home_no_program_body))
                        FilledTonalButton(onClick = onOpenPrograms, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.home_create_program))
                        }
                    }
                }
                // Séance libre (1.6.0) : sans entraînement, exercices choisis en cours de séance.
                val freeName = stringResource(R.string.free_workout_name)
                OutlinedButton(
                    onClick = { viewModel.startFree(freeName) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_free_workout))
                }
            }

            // Dernière séance.
            SectionCard(
                title = stringResource(R.string.home_last_workout),
                trailing = { TextButton(onClick = onOpenHistory) { Text(stringResource(R.string.home_see_history)) } },
            ) {
                val last = state.lastWorkout
                if (last == null) {
                    Text(stringResource(R.string.home_no_workout))
                } else {
                    Column(Modifier.fillMaxWidth().clickable { onOpenWorkoutDetail(last.workout.id) }) {
                        Text(last.workout.sessionNameSnapshot, style = MaterialTheme.typography.titleMedium)
                        val duration = last.workout.endedAt?.let { f.workoutDuration(last.workout.activeDurationMs()) } ?: stringResource(R.string.dash)
                        Text(f.date(last.workout.startedAt) + " · " + stringResource(R.string.history_workout_with_volume, duration, f.volume(last.volume)))
                    }
                }
            }

            // Poids.
            SectionCard(
                title = stringResource(R.string.home_weight_title),
                trailing = { TextButton(onClick = weightViewModel::add) { Text(stringResource(R.string.home_add_weight)) } },
            ) {
                val latest = state.deltas?.latest
                if (latest == null) {
                    Text(stringResource(R.string.home_no_weight))
                } else {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onOpenBody), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.kg(latest.weightKg), style = MaterialTheme.typography.headlineMedium)
                            Text(f.date(latest.date), style = MaterialTheme.typography.bodySmall)
                            state.deltas?.deltaSincePreviousKg?.let {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    DeltaText(f.signedKg(it), it, style = MaterialTheme.typography.bodyMedium)
                                    Text(" " + stringResource(R.string.home_since_previous), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            state.deltas?.bmiLatest?.let { bmi ->
                                Text(
                                    stringResource(R.string.body_bmi) + " " + f.fixed1(bmi) + " · " + stringResource(BmiCalculator.category(bmi).labelRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        Sparkline(state.weightTrend, stringResource(R.string.cd_sparkline), Modifier.width(120.dp).height(48.dp))
                    }
                }
            }

            StatTileRow {
                StatTile(stringResource(R.string.home_month_workouts), state.monthCount.toString(), Modifier.weight(1f))
                StatTile(stringResource(R.string.home_streak), state.streak.toString(), Modifier.weight(1f))
            }

            SectionCard(title = stringResource(R.string.home_recent_records)) {
                if (state.records.isEmpty()) Text(stringResource(R.string.home_no_records))
                state.records.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                        Icon(Icons.Filled.EmojiEvents, null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.exerciseName, style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(r.type.labelRes) + " · " + f.date(r.date), style = MaterialTheme.typography.bodySmall)
                        }
                        Text(r.valueText(f), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
    WeightDialogs(weightDialog, weightViewModel)
}
