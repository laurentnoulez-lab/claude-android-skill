package be.noulez.body.ui.body

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.domain.calc.AgeCalculator
import be.noulez.body.domain.calc.BmiCalculator
import be.noulez.body.domain.calc.BmiCategory
import be.noulez.body.domain.calc.WeightDeltaCalculator
import be.noulez.body.domain.calc.WeightDeltas
import be.noulez.body.domain.calc.WeightPoint
import be.noulez.body.domain.model.Sex
import be.noulez.body.ui.components.ChartBand
import be.noulez.body.ui.components.DateField
import be.noulez.body.ui.components.DatePoint
import be.noulez.body.ui.components.DeltaText
import be.noulez.body.ui.components.DropdownSelector
import be.noulez.body.ui.components.EmptyState
import be.noulez.body.ui.components.LabeledValue
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.NumberField
import be.noulez.body.ui.components.SectionCard
import be.noulez.body.ui.components.TimeLineChart
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.parseDecimal
import be.noulez.body.ui.format.rememberFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

val HEIGHT_RANGE = 50.0..260.0

/** Couleur d'une catégorie OMS (bandes du graphique et jauge). */
fun BmiCategory.color(): Color = when (this) {
    BmiCategory.UNDERWEIGHT -> Color(0xFF4F8FD8)
    BmiCategory.NORMAL -> Color(0xFF3BA55C)
    BmiCategory.OVERWEIGHT -> Color(0xFFE8A33A)
    BmiCategory.OBESE -> Color(0xFFD9534F)
}

data class BodyState(
    val loading: Boolean = true,
    val profile: UserProfileEntity? = null,
    val weights: List<BodyWeightEntity> = emptyList(),
    val deltas: WeightDeltas? = null,
    val age: Int? = null,
    val editingProfile: Boolean = false,
)

@HiltViewModel
class BodyViewModel @Inject constructor(private val repository: BodyRepository) : MessageViewModel() {
    private val editingProfile = MutableStateFlow(false)

    val state: StateFlow<BodyState> = combine(repository.observeProfile(), repository.observeWeights(), editingProfile) { p, w, e ->
        val sorted = w.sortedByDescending { it.date }
        BodyState(
            loading = false, profile = p, weights = sorted,
            deltas = WeightDeltaCalculator.compute(w.map { WeightPoint(it.date, it.weightKg) }, p?.heightCm),
            age = AgeCalculator.age(p?.birthDate, LocalDate.now()), editingProfile = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BodyState())

    fun editProfile(open: Boolean) { editingProfile.value = open }

    fun saveProfile(p: UserProfileEntity) = viewModelScope.launch {
        editingProfile.value = false
        repository.saveProfile(p)
    }
}

@Composable
fun BodyScreen(
    viewModel: BodyViewModel = hiltViewModel(),
    weightViewModel: WeightEntryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val weightDialog by weightViewModel.dialog.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    MessageEffect(weightViewModel)
    val f = rememberFormatter()

    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.body_title)) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = weightViewModel::add, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(stringResource(R.string.body_add_weight)) },
            )
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        if (state.loading) return@Scaffold
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "profile") { ProfileCard(state, f) { viewModel.editProfile(true) } }
            if (state.weights.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        Icons.Filled.MonitorWeight, stringResource(R.string.body_empty_title), stringResource(R.string.body_empty_body),
                        actionLabel = stringResource(R.string.body_add_weight), onAction = weightViewModel::add,
                    )
                }
            } else {
                item(key = "latest") { LatestCard(state, f) }
                item(key = "chart") {
                    val points = state.weights.reversed().map { DatePoint(it.date, it.weightKg) }
                    TimeLineChart(
                        title = stringResource(R.string.stats_weight), points = points, valueText = { f.kg(it) },
                        secondary = WeightDeltaCalculator.movingAverage(points.map { it.value }).mapIndexed { i, v -> DatePoint(points[i].date, v) },
                    )
                }
                item(key = "history-title") { Text(stringResource(R.string.body_history), style = MaterialTheme.typography.titleMedium) }
                itemsIndexed(state.weights, key = { _, w -> w.id }) { index, w ->
                    val previous = state.weights.getOrNull(index + 1)
                    val dateText = f.date(w.date)
                    ListItem(
                        headlineContent = { Text(f.kg(w.weightKg), style = MaterialTheme.typography.titleMedium) },
                        overlineContent = { Text(dateText) },
                        supportingContent = if (w.note.isNotBlank()) ({ Text(w.note) }) else null,
                        trailingContent = {
                            Row {
                                previous?.let {
                                    val d = w.weightKg - it.weightKg
                                    DeltaText(f.signedKg(d), d, Modifier.padding(top = 12.dp, end = 4.dp), MaterialTheme.typography.bodyMedium)
                                }
                                IconButton(onClick = { weightViewModel.delete(w, dateText) }) {
                                    Icon(Icons.Filled.Delete, stringResource(R.string.action_delete) + " " + dateText)
                                }
                            }
                        },
                        modifier = Modifier.clickable { weightViewModel.edit(w) },
                    )
                }
            }
        }
    }

    WeightDialogs(weightDialog, weightViewModel)
    if (state.editingProfile) ProfileDialog(state.profile, { viewModel.editProfile(false) }, viewModel::saveProfile)
}

@Composable
private fun ProfileCard(state: BodyState, f: Formatter, onEdit: () -> Unit) {
    val p = state.profile
    SectionCard(
        title = stringResource(R.string.body_profile),
        trailing = { IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, stringResource(R.string.body_edit_profile)) } },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LabeledValue(
                stringResource(R.string.body_birth_date),
                p?.birthDate?.let { f.date(it) + (state.age?.let { a -> " (" + pluralStringResource(R.plurals.value_age, a, a) + ")" } ?: "") }
                    ?: stringResource(R.string.body_not_set),
                Modifier.weight(1.4f),
            )
            LabeledValue(stringResource(R.string.body_sex), p?.sex?.let { stringResource(it.labelRes) } ?: stringResource(R.string.body_not_set), Modifier.weight(1f))
            LabeledValue(
                stringResource(R.string.body_height),
                p?.heightCm?.let { stringResource(R.string.value_cm, f.number(it, 1)) } ?: stringResource(R.string.body_not_set),
                Modifier.weight(1f),
            )
        }
        if (p?.heightCm == null) {
            Text(stringResource(R.string.body_profile_incomplete), style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(onClick = onEdit) { Text(stringResource(R.string.body_complete_profile)) }
        }
    }
}

@Composable
private fun LatestCard(state: BodyState, f: Formatter) {
    val d = state.deltas ?: return
    val latest = d.latest ?: return
    SectionCard(title = stringResource(R.string.body_latest)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(f.kg(latest.weightKg), style = MaterialTheme.typography.displaySmall)
            Text(f.date(latest.date), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeltaCell(stringResource(R.string.body_delta_previous), d.deltaSincePreviousKg, f, Modifier.weight(1f))
            DeltaCell(stringResource(R.string.body_delta_first), d.deltaSinceFirstKg, f, Modifier.weight(1f))
            DeltaCell(stringResource(R.string.body_delta_30), d.delta30DaysKg, f, Modifier.weight(1f))
        }
        val bmi = d.bmiLatest
        if (bmi != null) {
            val minor = state.age != null && state.age < 18
            val category = BmiCalculator.category(bmi)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.body_bmi), style = MaterialTheme.typography.labelLarge)
                    Text(f.fixed1(bmi), style = MaterialTheme.typography.headlineMedium)
                    if (!minor) Text(stringResource(category.labelRes), style = MaterialTheme.typography.titleSmall)
                }
                d.deltaBmiSincePrevious?.let {
                    Column {
                        Text(stringResource(R.string.body_delta_bmi), style = MaterialTheme.typography.labelLarge)
                        DeltaText(f.signed(it), it)
                    }
                }
            }
            if (!minor) BmiGauge(bmi, stringResource(category.labelRes))
            Text(
                stringResource(if (minor) R.string.body_bmi_minor else R.string.body_bmi_disclaimer),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DeltaCell(label: String, value: Double?, f: Formatter, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (value == null) Text(stringResource(R.string.dash), style = MaterialTheme.typography.titleMedium)
        else DeltaText(f.signedKg(value), value)
    }
}

/** Jauge horizontale des catégories OMS (16 à 40) avec un repère sur l'IMC courant. */
@Composable
private fun BmiGauge(bmi: Double, label: String) {
    val min = 16.0
    val max = 40.0
    val marker = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(24.dp).semantics { contentDescription = label }) {
        val barTop = size.height * 0.35f
        val barH = size.height * 0.3f
        BmiCalculator.bands.forEach { (cat, range) ->
            val x0 = ((range.start.coerceIn(min, max) - min) / (max - min) * size.width).toFloat()
            val x1 = ((range.endInclusive.coerceIn(min, max) - min) / (max - min) * size.width).toFloat()
            if (x1 > x0) drawRoundRect(cat.color(), Offset(x0, barTop), Size(x1 - x0, barH), CornerRadius(4f, 4f))
        }
        val x = ((bmi.coerceIn(min, max) - min) / (max - min) * size.width).toFloat()
        drawRoundRect(marker, Offset(x - 3f, 0f), Size(6f, size.height), CornerRadius(3f, 3f))
    }
}

/** Bandes OMS pour le graphique d'IMC. */
@Composable
fun bmiChartBands(): List<ChartBand> = BmiCalculator.bands.map { (cat, range) ->
    ChartBand(range, cat.color().copy(alpha = 0.18f), stringResource(cat.labelRes))
}

@Composable
private fun ProfileDialog(profile: UserProfileEntity?, onDismiss: () -> Unit, onSave: (UserProfileEntity) -> Unit) {
    var birth by rememberSaveable { mutableStateOf(profile?.birthDate) }
    var sex by rememberSaveable { mutableStateOf(profile?.sex) }
    var height by rememberSaveable {
        mutableStateOf(profile?.heightCm?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',') }.orEmpty())
    }
    val parsed = parseDecimal(height)
    val invalid = height.isNotBlank() && (parsed == null || parsed !in HEIGHT_RANGE)
    val notSet = stringResource(R.string.body_not_set)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.body_edit_profile)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(stringResource(R.string.body_birth_date), birth, { birth = it })
                DropdownSelector(
                    label = stringResource(R.string.body_sex), options = listOf<Sex?>(null) + Sex.entries, selected = sex,
                    optionLabel = { it?.let { s -> stringResource(s.labelRes) } ?: notSet }, onSelect = { sex = it },
                )
                NumberField(
                    height, { height = it }, stringResource(R.string.body_height), isError = invalid,
                    supportingText = if (invalid) stringResource(R.string.body_height_invalid) else null,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !invalid, onClick = {
                onSave((profile ?: UserProfileEntity()).copy(birthDate = birth, sex = sex, heightCm = parsed))
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
