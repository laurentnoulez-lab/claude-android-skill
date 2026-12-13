package be.noulez.body.ui.exercises

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import be.noulez.body.R
import be.noulez.body.core.matchesSearch
import be.noulez.body.ui.guide.GuidePickerDialog
import be.noulez.body.ui.guide.rememberGuide
import be.noulez.body.data.db.entity.ExerciseEntity
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.ui.components.DropdownSelector
import be.noulez.body.ui.components.NumberField
import be.noulez.body.ui.components.numberText
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.parseDecimal

/** Ligne descriptive « Pectoraux · Barre · Répétitions ». */
@Composable
fun exerciseSubtitle(e: ExerciseEntity): String =
    listOf(stringResource(e.muscleGroup.labelRes), stringResource(e.equipment.labelRes), stringResource(e.measureType.labelRes))
        .joinToString(" · ")

/** Création / modification d'un exercice du registre. */
@Composable
fun ExerciseEditDialog(
    initial: ExerciseEntity,
    defaultIncrement: (Equipment) -> Double,
    errorRes: Int?,
    onDismiss: () -> Unit,
    onSave: (ExerciseEntity) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var muscle by rememberSaveable { mutableStateOf(initial.muscleGroup) }
    var equipment by rememberSaveable { mutableStateOf(initial.equipment) }
    var measure by rememberSaveable { mutableStateOf(initial.measureType) }
    val initialIncrement = numberText(initial.weightIncrementKg)
    var increment by rememberSaveable { mutableStateOf(if (initial.id == 0L) "" else initialIncrement) }
    var incrementTouched by rememberSaveable { mutableStateOf(initial.id != 0L) }
    var bodyweight by rememberSaveable { mutableStateOf(initial.isBodyweight) }
    val initialMax = numberText(initial.maxWeightKg)
    var maxWeight by rememberSaveable { mutableStateOf(initialMax) }
    var notes by rememberSaveable { mutableStateOf(initial.notes) }
    var guideId by rememberSaveable { mutableStateOf(initial.guideId) }
    var pickGuide by rememberSaveable { mutableStateOf(false) }
    val guide = rememberGuide(guideId)
    val incrementValue = parseDecimal(increment)
    val defaultIncrementText = numberText(defaultIncrement(equipment))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.id == 0L) R.string.exercises_new else R.string.exercise_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.exercise_name)) },
                    singleLine = true, isError = errorRes != null,
                    supportingText = errorRes?.let { { Text(stringResource(it)) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                DropdownSelector(
                    label = stringResource(R.string.exercise_muscle), options = MuscleGroup.entries, selected = muscle,
                    optionLabel = { stringResource(it.labelRes) }, onSelect = { muscle = it },
                )
                DropdownSelector(
                    label = stringResource(R.string.exercise_equipment), options = Equipment.entries, selected = equipment,
                    optionLabel = { stringResource(it.labelRes) },
                    onSelect = {
                        equipment = it
                        if (it == Equipment.BODYWEIGHT) bodyweight = true
                        if (!incrementTouched) increment = ""
                    },
                )
                Text(stringResource(R.string.exercise_measure), style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    MeasureType.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = measure == m, onClick = { measure = m },
                            shape = SegmentedButtonDefaults.itemShape(i, MeasureType.entries.size),
                        ) { Text(stringResource(m.labelRes)) }
                    }
                }
                NumberField(
                    value = if (!incrementTouched && increment.isEmpty()) defaultIncrementText else increment,
                    onValueChange = { increment = it; incrementTouched = true },
                    label = stringResource(R.string.exercise_increment),
                    isError = incrementTouched && (incrementValue == null || incrementValue <= 0),
                )
                Row(
                    Modifier.fillMaxWidth().toggleable(bodyweight, role = Role.Switch) { bodyweight = it }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.exercise_bodyweight), modifier = Modifier.weight(1f))
                    Switch(checked = bodyweight, onCheckedChange = null)
                }
                NumberField(value = maxWeight, onValueChange = { maxWeight = it }, label = stringResource(R.string.exercise_max_weight))
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it }, label = { Text(stringResource(R.string.exercise_notes)) },
                    modifier = Modifier.fillMaxWidth(), minLines = 2,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.guide_section), style = MaterialTheme.typography.labelLarge)
                        Text(
                            guide?.name ?: stringResource(R.string.guide_pick_none),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { pickGuide = true }) { Text(stringResource(R.string.guide_choose)) }
                }
            }
        },
        confirmButton = {
            val inc = if (incrementTouched) incrementValue else defaultIncrement(equipment)
            TextButton(
                enabled = name.isNotBlank() && inc != null && inc > 0,
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(), muscleGroup = muscle, equipment = equipment, measureType = measure,
                            weightIncrementKg = inc ?: 2.5, isBodyweight = bodyweight,
                            maxWeightKg = parseDecimal(maxWeight)?.takeIf { it > 0 }, notes = notes.trim(), guideId = guideId,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
    if (pickGuide) GuidePickerDialog(guideId, onPick = { guideId = it; pickGuide = false }, onDismiss = { pickGuide = false })
}

/**
 * Sélection d'exercice(s) dans le registre avec recherche et filtre ; création à la volée via
 * [onCreateRequest] (nom pré-rempli avec la recherche).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerDialog(
    exercises: List<ExerciseEntity>,
    multiSelect: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<Long>) -> Unit,
    onCreateRequest: ((String) -> Unit)?,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var muscle by rememberSaveable { mutableStateOf<MuscleGroup?>(null) }
    val selected = remember { mutableStateListOf<Long>() }
    val visible = remember(exercises, query, muscle) {
        val q = query.trim()
        exercises.filter { !it.archived }
            .filter { muscle == null || it.muscleGroup == muscle }
            .filter { matchesSearch(q, it.name) }
    }
    val exactMatch = exercises.any { it.name.equals(query.trim(), ignoreCase = true) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(if (multiSelect) R.string.exercise_pick_multiple_title else R.string.exercise_pick_title)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.action_close)) }
                    },
                )
            },
            bottomBar = {
                if (multiSelect) {
                    Button(
                        enabled = selected.isNotEmpty(), onClick = { onConfirm(selected.toList()) },
                        modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
                    ) { Text(pluralStringResource(R.plurals.exercise_add_selected, selected.size, selected.size)) }
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.exercises_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { FilterChip(selected = muscle == null, onClick = { muscle = null }, label = { Text(stringResource(R.string.exercises_all_muscles)) }) }
                    items(MuscleGroup.entries) { m ->
                        FilterChip(selected = muscle == m, onClick = { muscle = if (muscle == m) null else m }, label = { Text(stringResource(m.labelRes)) })
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (onCreateRequest != null && query.isNotBlank() && !exactMatch) {
                        item {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.exercise_create_named, query.trim())) },
                                leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                                modifier = Modifier.clickable { onCreateRequest(query.trim()) },
                            )
                            HorizontalDivider()
                        }
                    }
                    items(visible, key = { it.id }) { e ->
                        val checked = e.id in selected
                        ListItem(
                            headlineContent = { Text(e.name) },
                            supportingContent = { Text(exerciseSubtitle(e)) },
                            trailingContent = if (multiSelect) ({ Checkbox(checked = checked, onCheckedChange = null) }) else null,
                            modifier = Modifier.clickable {
                                if (multiSelect) {
                                    if (checked) selected.remove(e.id) else selected.add(e.id)
                                } else {
                                    onConfirm(listOf(e.id))
                                }
                            },
                        )
                    }
                    if (visible.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.exercises_no_result), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}
