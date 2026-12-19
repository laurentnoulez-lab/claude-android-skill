package be.noulez.body.ui.workout

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import be.noulez.body.R
import be.noulez.body.domain.calc.ExerciseTrend
import be.noulez.body.domain.calc.Trend
import be.noulez.body.ui.theme.LocalExtraColors
import be.noulez.body.data.db.entity.WorkoutWithExercises
import be.noulez.body.domain.calc.RecordEvent
import be.noulez.body.domain.calc.RecordType
import be.noulez.body.domain.usecase.WorkoutSummary
import be.noulez.body.domain.usecase.WorkoutSummaryUseCase
import be.noulez.body.ui.components.DeltaText
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.StatTile
import be.noulez.body.ui.components.StatTileRow
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.navigation.WorkoutSummaryRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WorkoutSummaryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val summaryUseCase: WorkoutSummaryUseCase,
) : ViewModel() {
    private val workoutId = savedStateHandle.toRoute<WorkoutSummaryRoute>().workoutId
    private val _summary = MutableStateFlow<WorkoutSummary?>(null)
    val summary: StateFlow<WorkoutSummary?> = _summary

    init { viewModelScope.launch { _summary.value = summaryUseCase(workoutId) } }
}

/** Valeur d'un record, dans l'unité de son type. */
fun RecordEvent.valueText(f: Formatter): String = when (type) {
    RecordType.DURATION -> f.seconds(value.toInt())
    RecordType.SET_VOLUME -> f.volume(value)
    else -> f.kg(value)
}

@Composable
fun WorkoutSummaryScreen(
    onHome: () -> Unit,
    onDetail: (Long) -> Unit,
    viewModel: WorkoutSummaryViewModel = hiltViewModel(),
) {
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val f = rememberFormatter()
    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.summary_title), onBack = onHome) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val s = summary ?: return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_logo), stringResource(R.string.cd_logo), Modifier.size(48.dp))
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(stringResource(R.string.summary_well_done), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        s.workout.workout.sessionNameSnapshot + " · " + f.date(s.workout.workout.startedAt),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StatTileRow {
                StatTile(stringResource(R.string.summary_duration), f.workoutDuration(s.totals.durationMs), Modifier.weight(1f))
                StatTile(stringResource(R.string.summary_volume), f.volume(s.totals.volume), Modifier.weight(1f))
                StatTile(stringResource(R.string.summary_sets), s.totals.setCount.toString(), Modifier.weight(1f))
            }
            Text(stringResource(R.string.summary_volume_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            SectionCard(title = stringResource(R.string.summary_records)) {
                if (s.records.isEmpty()) {
                    Text(stringResource(R.string.summary_no_records), style = MaterialTheme.typography.bodyMedium)
                } else {
                    s.records.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                            Icon(Icons.Filled.EmojiEvents, null, tint = MaterialTheme.colorScheme.tertiary)
                            Spacer(Modifier.size(8.dp))
                            Text(r.exerciseName + " — " + stringResource(r.type.labelRes), Modifier.weight(1f))
                            Text(r.valueText(f), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }

            SectionCard(title = stringResource(R.string.summary_comparison)) {
                val p = s.previousTotals
                if (p == null) {
                    Text(stringResource(R.string.summary_no_previous), style = MaterialTheme.typography.bodyMedium)
                } else {
                    val dMin = (s.totals.durationMs - p.durationMs) / 60_000.0
                    CompareRow(stringResource(R.string.summary_duration), f.workoutDuration(p.durationMs), stringResource(R.string.value_min_signed, f.signed(dMin, 0)), -dMin)
                    CompareRow(stringResource(R.string.summary_volume), f.volume(p.volume), f.signedKg(s.totals.volume - p.volume), s.totals.volume - p.volume)
                    val dSets = (s.totals.setCount - p.setCount).toDouble()
                    CompareRow(stringResource(R.string.summary_sets), p.setCount.toString(), f.signed(dSets, 0), dSets)
                }
            }

            if (s.trends.isNotEmpty()) {
                SectionCard(title = stringResource(R.string.summary_objective_title)) {
                    Text(
                        s.trends.values.count { it.objectiveMet }.let { met ->
                            pluralStringResource(R.plurals.summary_objective_count, met, met, s.trends.size)
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(R.string.summary_objective_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            ExerciseRecap(s.workout, f, s.trends)

            Spacer(Modifier.height(4.dp))
            Button(onClick = onHome, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.summary_back_home)) }
            androidx.compose.material3.OutlinedButton(
                onClick = { onDetail(s.workout.workout.id) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.summary_see_detail)) }
        }
    }
}

@Composable
private fun CompareRow(label: String, previous: String, delta: String, deltaValue: Double) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)) {
        Text(label, Modifier.weight(1f))
        Text(previous, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp))
        DeltaText(delta, deltaValue, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
fun ExerciseRecap(workout: WorkoutWithExercises, f: Formatter, trends: Map<Long, ExerciseTrend> = emptyMap()) {
    workout.sortedExercises.forEach { ex ->
        SectionCard(title = ex.exerciseLog.exerciseNameSnapshot) {
            if (ex.exerciseLog.skipped) {
                Text(stringResource(R.string.workout_skipped), style = MaterialTheme.typography.bodyMedium)
            } else {
                val done = ex.sortedSets.filter { it.completed }
                Text(
                    done.joinToString(" · ") { f.performed(it.actualWeightKg, it.actualReps, it.actualDurationSec) }
                        .ifBlank { stringResource(R.string.dash) },
                    style = MaterialTheme.typography.bodyMedium,
                )
                trends[ex.exerciseLog.id]?.let { t ->
                    Text(
                        when (t.overall) {
                            Trend.UP -> stringResource(R.string.summary_trend_up)
                            Trend.SAME -> stringResource(R.string.summary_trend_same)
                            Trend.DOWN -> stringResource(R.string.summary_trend_down)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (t.objectiveMet) LocalExtraColors.current.success else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
