package be.noulez.body.ui.stats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.ui.body.bmiChartBands
import be.noulez.body.ui.components.BarChart
import be.noulez.body.ui.components.DropdownSelector
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.StatTile
import be.noulez.body.ui.components.StatTileRow
import be.noulez.body.ui.components.TimeLineChart
import be.noulez.body.ui.exercises.format
import be.noulez.body.ui.exercises.labelRes
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.rememberFormatter
import be.noulez.body.ui.workout.valueText

fun StatsPeriod.labelRes() = when (this) {
    StatsPeriod.M1 -> R.string.period_1m
    StatsPeriod.M3 -> R.string.period_3m
    StatsPeriod.M6 -> R.string.period_6m
    StatsPeriod.Y1 -> R.string.period_1y
    StatsPeriod.ALL -> R.string.period_all
}

@Composable
fun StatsScreen(onOpenExercise: (Long) -> Unit, viewModel: StatsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val f = rememberFormatter()
    val sel = state.selection
    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.stats_title)) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (state.loading) return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Puces passant à la ligne : libellés toujours entiers, même en grande police.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatsPeriod.entries.forEach { p ->
                    FilterChip(
                        selected = sel.period == p, onClick = { viewModel.setPeriod(p) },
                        label = { Text(stringResource(p.labelRes()), maxLines = 1, softWrap = false) },
                    )
                }
            }
            StatTileRow {
                StatTile(stringResource(R.string.stats_kpi_month), state.kpiMonth.toString(), Modifier.weight(1f))
                StatTile(stringResource(R.string.stats_kpi_streak), state.kpiStreak.toString(), Modifier.weight(1f))
            }
            StatTileRow {
                StatTile(stringResource(R.string.stats_kpi_total), state.kpiTotal.toString(), Modifier.weight(1f))
                StatTile(stringResource(R.string.stats_kpi_records), state.kpiRecords.toString(), Modifier.weight(1f))
            }
            Text(stringResource(R.string.stats_tap_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // Titre visible pour chaque graphique (le titre passé au graphique ne sert qu'à TalkBack).
            SectionCard(title = stringResource(R.string.stats_weight)) {
                TimeLineChart(
                    title = stringResource(R.string.stats_weight), points = state.weights, valueText = { f.kg(it) },
                    secondary = state.weightAverage,
                )
                if (state.weightAverage.size >= 2) {
                    Text(stringResource(R.string.stats_moving_average_legend), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.hasHeight) {
                SectionCard(title = stringResource(R.string.stats_bmi)) {
                    TimeLineChart(
                        title = stringResource(R.string.stats_bmi), points = state.bmi, valueText = { f.fixed1(it) }, bands = bmiChartBands(),
                    )
                }
            }

            SectionCard(title = stringResource(R.string.stats_workouts)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !sel.perWeek, onClick = { viewModel.setPerWeek(false) }, label = { Text(stringResource(R.string.stats_per_month)) })
                    FilterChip(selected = sel.perWeek, onClick = { viewModel.setPerWeek(true) }, label = { Text(stringResource(R.string.stats_per_week)) })
                }
                BarChart(
                    title = stringResource(R.string.stats_workouts),
                    labels = state.frequencyLabels.map { if (sel.perWeek) f.shortDate(it) else f.shortMonth(it) },
                    values = state.frequencyValues, valueText = { it.toInt().toString() },
                )
            }

            SectionCard(title = stringResource(R.string.stats_exercise)) {
                if (state.exerciseOptions.isEmpty()) {
                    Text(stringResource(R.string.stats_no_data))
                } else {
                    val chosen = state.exerciseOptions.first { it.id == sel.exerciseId }
                    DropdownSelector(
                        label = stringResource(R.string.stats_choose_exercise), options = state.exerciseOptions, selected = chosen,
                        optionLabel = { it.name }, onSelect = { viewModel.setExercise(it.id) },
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.metrics.forEach { m ->
                            FilterChip(selected = sel.metric == m, onClick = { viewModel.setMetric(m) }, label = { Text(stringResource(m.labelRes())) })
                        }
                    }
                    TimeLineChart(
                        title = chosen.name + " — " + stringResource(sel.metric.labelRes()),
                        points = state.exerciseSeries, valueText = { sel.metric.format(f, it) },
                    )
                    androidx.compose.material3.TextButton(onClick = { onOpenExercise(chosen.id) }) { Text(stringResource(R.string.stats_open_exercise)) }
                }
            }

            SectionCard(title = stringResource(R.string.stats_session_volume)) {
                TimeLineChart(
                    title = stringResource(R.string.stats_session_volume), points = state.sessionVolumes, valueText = { f.volume(it) }, decimals = 0,
                )
            }

            SectionCard(title = stringResource(R.string.stats_recent_records)) {
                if (state.recentRecords.isEmpty()) Text(stringResource(R.string.home_no_records))
                state.recentRecords.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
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
}
