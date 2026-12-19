package be.noulez.body.ui.programs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import be.noulez.body.R
import be.noulez.body.data.db.entity.PlannedSetEntity
import be.noulez.body.data.db.entity.SessionExerciseEntity
import be.noulez.body.data.db.entity.SessionExerciseWithDetails
import be.noulez.body.data.repository.SetField
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.allowsAddedLoad
import be.noulez.body.ui.components.DropdownSelector
import be.noulez.body.ui.components.NumberField
import be.noulez.body.ui.format.parseDecimal

private fun SessionExerciseWithDetails.loadAllowed() =
    allowsAddedLoad(exercise.isBodyweight, exercise.equipment, exercise.muscleGroup)

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Checkbox) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, modifier = Modifier.weight(1f))
    }
}

/**
 * Modification d'une série planifiée ([count] == null) ou ajout de n séries identiques ([count] != null).
 */
@Composable
fun SetDialog(
    item: SessionExerciseWithDetails,
    initial: PlannedSetEntity,
    addMode: Boolean,
    onDismiss: () -> Unit,
    onSave: (count: Int, set: PlannedSetEntity) -> Unit,
) {
    val isDuration = item.exercise.measureType == MeasureType.DURATION
    var count by rememberSaveable { mutableStateOf("3") }
    var weight by rememberSaveable { mutableStateOf(numberTextPlain(initial.targetWeightKg)) }
    var reps by rememberSaveable { mutableStateOf(initial.targetReps?.toString().orEmpty()) }
    var duration by rememberSaveable { mutableStateOf(initial.targetDurationSec?.toString().orEmpty()) }
    var rest by rememberSaveable { mutableStateOf(initial.restAfterSetSec.toString()) }
    var warmup by rememberSaveable { mutableStateOf(initial.isWarmup) }
    val countValue = count.toIntOrNull()
    val valid = (!addMode || (countValue != null && countValue in 1..20)) &&
        (if (isDuration) duration.toIntOrNull()?.let { it > 0 } == true else reps.toIntOrNull()?.let { it > 0 } == true) &&
        rest.toIntOrNull() != null &&
        (weight.isBlank() || parseDecimal(weight) != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (addMode) R.string.editor_add_identical_sets else R.string.editor_edit_set)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.exercise.name, style = MaterialTheme.typography.titleSmall)
                if (addMode) NumberField(count, { count = it }, stringResource(R.string.editor_set_count), decimal = false)
                if (item.loadAllowed()) {
                    NumberField(
                        weight, { weight = it }, stringResource(R.string.editor_target_weight),
                        supportingText = stringResource(R.string.editor_weight_hint),
                    )
                }
                if (isDuration) {
                    NumberField(duration, { duration = it }, stringResource(R.string.editor_target_duration), decimal = false)
                } else {
                    NumberField(reps, { reps = it }, stringResource(R.string.editor_target_reps), decimal = false)
                }
                NumberField(rest, { rest = it }, stringResource(R.string.editor_rest_after_set), decimal = false)
                CheckRow(stringResource(R.string.editor_warmup), warmup) { warmup = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    countValue ?: 1,
                    initial.copy(
                        targetWeightKg = if (item.loadAllowed()) parseDecimal(weight)?.takeIf { it > 0 } else null,
                        targetReps = if (isDuration) null else reps.toIntOrNull(),
                        targetDurationSec = if (isDuration) duration.toIntOrNull() else null,
                        restAfterSetSec = rest.toInt(),
                        isWarmup = warmup,
                    ),
                )
            }) { Text(stringResource(if (addMode) R.string.action_add else R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Texte initial sans séparateur de milliers ni formatage composable (utilisable dans rememberSaveable). */
private fun numberTextPlain(value: Double?): String = value?.let {
    if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',')
}.orEmpty()

@Composable
fun ApplyAllDialog(
    item: SessionExerciseWithDetails,
    onDismiss: () -> Unit,
    onApply: (SetField, Double?, Boolean) -> Unit,
) {
    val isDuration = item.exercise.measureType == MeasureType.DURATION
    val fields = buildList {
        if (item.loadAllowed()) add(SetField.WEIGHT)
        add(if (isDuration) SetField.DURATION else SetField.REPS)
        add(SetField.REST)
    }
    var field by rememberSaveable { mutableStateOf(fields.first()) }
    var value by rememberSaveable { mutableStateOf("") }
    var includeWarmups by rememberSaveable { mutableStateOf(false) }
    val parsed = parseDecimal(value)
    val valid = when (field) {
        SetField.WEIGHT -> value.isBlank() || parsed != null
        else -> parsed != null && parsed > 0 && parsed % 1.0 == 0.0 || (field == SetField.REST && parsed == 0.0)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_apply_all)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(item.exercise.name, style = MaterialTheme.typography.titleSmall)
                DropdownSelector(
                    label = stringResource(R.string.editor_field), options = fields, selected = field,
                    optionLabel = { stringResource(it.labelRes()) }, onSelect = { field = it },
                )
                NumberField(
                    value, { value = it }, stringResource(R.string.editor_value), decimal = field == SetField.WEIGHT,
                    supportingText = if (field == SetField.WEIGHT) stringResource(R.string.editor_weight_hint) else null,
                )
                CheckRow(stringResource(R.string.editor_include_warmups), includeWarmups) { includeWarmups = it }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onApply(field, if (field == SetField.WEIGHT) parsed?.takeIf { it > 0 } else parsed, includeWarmups)
            }) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

fun SetField.labelRes() = when (this) {
    SetField.WEIGHT -> R.string.editor_field_weight
    SetField.REPS -> R.string.editor_field_reps
    SetField.DURATION -> R.string.editor_field_duration
    SetField.REST -> R.string.editor_field_rest
}

@Composable
fun ExerciseSettingsDialog(
    item: SessionExerciseWithDetails,
    onDismiss: () -> Unit,
    onSave: (SessionExerciseEntity) -> Unit,
) {
    val se = item.sessionExercise
    val isDuration = item.exercise.measureType == MeasureType.DURATION
    var min by rememberSaveable { mutableStateOf((if (isDuration) se.durationRangeMinSec else se.repRangeMin).toString()) }
    var max by rememberSaveable { mutableStateOf((if (isDuration) se.durationRangeMaxSec else se.repRangeMax).toString()) }
    var notes by rememberSaveable { mutableStateOf(se.notes) }
    val minV = min.toIntOrNull()
    val maxV = max.toIntOrNull()
    val rangeInvalid = minV != null && maxV != null && minV > maxV
    val valid = minV != null && minV > 0 && maxV != null && !rangeInvalid
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_exercise_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.exercise.name, style = MaterialTheme.typography.titleSmall)
                NumberField(min, { min = it }, stringResource(if (isDuration) R.string.editor_duration_min else R.string.editor_rep_min), decimal = false)
                NumberField(
                    max, { max = it }, stringResource(if (isDuration) R.string.editor_duration_max else R.string.editor_rep_max), decimal = false,
                    isError = rangeInvalid, supportingText = if (rangeInvalid) stringResource(R.string.editor_range_invalid) else null,
                )
                // Le repos avant l'exercice suivant est celui de la dernière série (réglé série par série).
                Text(
                    stringResource(R.string.editor_rest_between_exercises_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it }, label = { Text(stringResource(R.string.session_notes)) },
                    minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    if (isDuration) se.copy(durationRangeMinSec = minV!!, durationRangeMaxSec = maxV!!, notes = notes.trim())
                    else se.copy(repRangeMin = minV!!, repRangeMax = maxV!!, notes = notes.trim()),
                )
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

