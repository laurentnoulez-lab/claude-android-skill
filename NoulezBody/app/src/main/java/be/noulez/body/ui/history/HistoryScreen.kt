package be.noulez.body.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import be.noulez.body.core.toLocalDate
import be.noulez.body.data.db.entity.WorkoutSummaryRow
import be.noulez.body.data.repository.WorkoutRepository
import be.noulez.body.domain.model.WorkoutStatus
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.format.AppLocale
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.rememberFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(repository: WorkoutRepository) : ViewModel() {
    val history: StateFlow<List<WorkoutSummaryRow>?> = repository.observeHistory()
        .map<List<WorkoutSummaryRow>, List<WorkoutSummaryRow>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HistoryScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, viewModel: HistoryViewModel = hiltViewModel()) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    val f = rememberFormatter()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.history_title), onBack = onBack) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val list = history ?: return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.history_tab_list)) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.history_tab_calendar)) })
            }
            if (list.isEmpty()) {
                EmptyState(Icons.Filled.History, stringResource(R.string.history_empty_title), stringResource(R.string.history_empty_body))
            } else if (tab == 0) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(list, key = { it.workout.id }) { WorkoutRow(it, f, onOpen) }
                }
            } else {
                CalendarView(list, f, onOpen)
            }
        }
    }
}

@Composable
fun WorkoutRow(row: WorkoutSummaryRow, f: Formatter, onOpen: (Long) -> Unit) {
    val w = row.workout
    val duration = w.endedAt?.let { f.workoutDuration(w.activeDurationMs()) } ?: stringResource(R.string.dash)
    ListItem(
        headlineContent = { Text(w.sessionNameSnapshot.ifBlank { w.programNameSnapshot }) },
        overlineContent = { Text(f.dayLong(w.startedAt.toLocalDate()) + " · " + f.time(w.startedAt)) },
        supportingContent = {
            Text(stringResource(R.string.history_workout_with_volume, duration, f.volume(row.volume)) + " · " +
                    pluralStringResource(R.plurals.set_count, row.setCount, row.setCount))
        },
        trailingContent = { if (w.status == WorkoutStatus.ABANDONED) Badge(stringResource(R.string.status_abandoned)) },
        modifier = Modifier.clickable { onOpen(w.id) },
    )
}

@Composable
private fun CalendarView(list: List<WorkoutSummaryRow>, f: Formatter, onOpen: (Long) -> Unit) {
    var month by rememberSaveable { mutableStateOf(YearMonth.now()) }
    var selected by rememberSaveable { mutableStateOf<LocalDate?>(LocalDate.now()) }
    val byDay = list.groupBy { it.workout.startedAt.toLocalDate() }
    val dayHasWorkout = stringResource(R.string.cd_day_with_workout)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                IconButton(onClick = { month = month.minusMonths(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.history_previous_month))
                }
                Text(f.month(month.atDay(1)), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                IconButton(onClick = { month = month.plusMonths(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.history_next_month))
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row {
                    DayOfWeek.entries.forEach { d ->
                        Text(
                            d.getDisplayName(TextStyle.SHORT, AppLocale), style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                        )
                    }
                }
                val first = month.atDay(1)
                val offset = first.dayOfWeek.value - 1 // lundi = 0
                val cells = offset + month.lengthOfMonth()
                val rows = (cells + 6) / 7
                for (r in 0 until rows) {
                    Row {
                        for (c in 0 until 7) {
                            val dayNum = r * 7 + c - offset + 1
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                                if (dayNum in 1..month.lengthOfMonth()) {
                                    val date = month.atDay(dayNum)
                                    val has = byDay.containsKey(date)
                                    val isSel = date == selected
                                    val isToday = date == LocalDate.now()
                                    Box(
                                        Modifier.fillMaxSize().heightIn(min = 40.dp)
                                            .background(
                                                when {
                                                    isSel -> MaterialTheme.colorScheme.primary
                                                    has -> MaterialTheme.colorScheme.primaryContainer
                                                    else -> MaterialTheme.colorScheme.surface
                                                },
                                                CircleShape,
                                            )
                                            .then(if (isToday && !isSel) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                                            .clickable { selected = date }
                                            .semantics {
                                                this.selected = isSel
                                                contentDescription = f.date(date) + if (has) ", $dayHasWorkout" else ""
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            dayNum.toString(),
                                            color = when {
                                                isSel -> MaterialTheme.colorScheme.onPrimary
                                                has -> MaterialTheme.colorScheme.onPrimaryContainer
                                                else -> MaterialTheme.colorScheme.onSurface
                                            },
                                        )
                                        if (has && !isSel) {
                                            Box(
                                                Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(5.dp)
                                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val day = selected
        if (day != null) {
            item {
                Text(f.dayLong(day), style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
            val rows = byDay[day].orEmpty()
            if (rows.isEmpty()) {
                item { Text(stringResource(R.string.history_no_workout_day), modifier = Modifier.padding(horizontal = 16.dp)) }
            } else {
                items(rows, key = { "d${it.workout.id}" }) { WorkoutRow(it, f, onOpen) }
            }
        }
    }
}

