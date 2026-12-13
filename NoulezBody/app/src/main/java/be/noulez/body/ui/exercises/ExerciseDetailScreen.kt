package be.noulez.body.ui.exercises

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.LabeledValue
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.TimeLineChart
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.guide.ExerciseGuideDialog
import be.noulez.body.ui.guide.GuidePickerDialog
import be.noulez.body.ui.guide.GuideSummaryCard
import be.noulez.body.ui.guide.rememberGuide

fun ExerciseMetric.labelRes(): Int = when (this) {
    ExerciseMetric.MAX_WEIGHT -> R.string.stats_metric_max
    ExerciseMetric.ONE_RM -> R.string.stats_metric_1rm
    ExerciseMetric.VOLUME -> R.string.stats_metric_volume
    ExerciseMetric.BEST_SET -> R.string.stats_metric_best_set
    ExerciseMetric.REST -> R.string.stats_metric_rest
    ExerciseMetric.DURATION -> R.string.stats_metric_duration
}

fun ExerciseMetric.format(f: Formatter, v: Double): String = when (this) {
    ExerciseMetric.REST, ExerciseMetric.DURATION -> f.seconds(v.toInt())
    ExerciseMetric.VOLUME, ExerciseMetric.BEST_SET -> f.volume(v)
    else -> f.kg(v)
}

fun metricsFor(measure: MeasureType?): List<ExerciseMetric> = when (measure) {
    MeasureType.DURATION -> listOf(ExerciseMetric.DURATION, ExerciseMetric.MAX_WEIGHT, ExerciseMetric.REST)
    else -> listOf(ExerciseMetric.MAX_WEIGHT, ExerciseMetric.ONE_RM, ExerciseMetric.VOLUME, ExerciseMetric.BEST_SET, ExerciseMetric.REST)
}

@Composable
fun ExerciseDetailScreen(onBack: () -> Unit, viewModel: ExerciseDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val f = rememberFormatter()
    val e = state.exercise
    val guide = rememberGuide(e?.guideId)
    var showGuide by rememberSaveable { mutableStateOf(false) }
    var pickGuide by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            NoulezTopBar(e?.name.orEmpty(), onBack = onBack) {
                IconButton(onClick = viewModel::startEdit, enabled = e != null) {
                    Icon(Icons.Filled.Edit, stringResource(R.string.action_edit))
                }
            }
        },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { padding ->
        if (e == null) return@Scaffold
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(exerciseSubtitle(e), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (e.archived) Badge(stringResource(R.string.exercise_archived_label))
                }
                if (e.notes.isNotBlank()) Text(e.notes, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            item(key = "guide") {
                GuideSummaryCard(guide, onOpen = { showGuide = true }, onChoose = { pickGuide = true })
            }
            item {
                SectionCard(title = stringResource(R.string.exercise_records)) {
                    val r = state.records
                    if (e.measureType == MeasureType.DURATION) {
                        LabeledValue(stringResource(R.string.exercise_record_duration), r.bestDurationSec?.let { f.seconds(it) } ?: stringResource(R.string.dash))
                    }
                    LabeledValue(stringResource(R.string.exercise_record_max), f.kg(r.maxWeightKg))
                    if (e.measureType == MeasureType.REPS) {
                        LabeledValue(stringResource(R.string.exercise_record_1rm), f.kg(r.best1RmKg))
                        LabeledValue(stringResource(R.string.exercise_record_set_volume), r.bestSetVolume?.let { f.volume(it) } ?: stringResource(R.string.dash))
                        LabeledValue(stringResource(R.string.exercise_record_session_volume), r.bestSessionVolume?.let { f.volume(it) } ?: stringResource(R.string.dash))
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.exercise_estimate_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                SectionCard(title = stringResource(R.string.exercise_evolution)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        metricsFor(e.measureType).forEach { m ->
                            FilterChip(selected = state.metric == m, onClick = { viewModel.selectMetric(m) }, label = { Text(stringResource(m.labelRes())) })
                        }
                    }
                    TimeLineChart(
                        title = stringResource(state.metric.labelRes()),
                        points = state.chart,
                        valueText = { state.metric.format(f, it) },
                    )
                    if (state.metric == ExerciseMetric.ONE_RM) {
                        Text(stringResource(R.string.exercise_estimate_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { Text(stringResource(R.string.exercise_history), style = MaterialTheme.typography.titleMedium) }
            if (state.performances.isEmpty()) {
                item { Text(stringResource(R.string.exercise_no_history), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(state.performances, key = { it.exerciseLog.id }) { p ->
                SectionCard(title = "${f.date(p.workoutStartedAt)} · ${p.workoutSessionName}") {
                    p.sortedSets.filter { it.completed }.forEach { s ->
                        val text = f.setText(s.actualWeightKg, s.actualReps, s.actualDurationSec, e.isBodyweight)
                        Text(
                            if (s.isWarmup) "$text (${stringResource(R.string.editor_warmup_short)})" else text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (s.isWarmup) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
    if (showGuide && guide != null) ExerciseGuideDialog(guide) { showGuide = false }
    if (pickGuide && e != null) {
        GuidePickerDialog(e.guideId, onPick = { viewModel.setGuide(it); pickGuide = false }, onDismiss = { pickGuide = false })
    }
    if (state.editing && e != null) {
        ExerciseEditDialog(
            initial = e, defaultIncrement = { state.settings.incrementFor(it) }, errorRes = state.editError,
            onDismiss = viewModel::cancelEdit, onSave = viewModel::save,
        )
    }
}
