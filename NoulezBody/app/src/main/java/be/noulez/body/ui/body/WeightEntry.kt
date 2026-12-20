package be.noulez.body.ui.body

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import be.noulez.body.R
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.repository.BodyRepository
import be.noulez.body.data.repository.SaveWeightResult
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.DateField
import be.noulez.body.ui.components.MessageViewModel
import be.noulez.body.ui.components.NumberField
import be.noulez.body.ui.format.parseDecimal
import be.noulez.body.ui.format.rememberFormatter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

/** Plage de poids acceptée (kg) : garde-fou contre les fautes de frappe. */
val WEIGHT_RANGE = 20.0..400.0

sealed interface WeightDialog {
    data class Edit(val entry: BodyWeightEntity?) : WeightDialog
    data class Conflict(val entry: BodyWeightEntity, val existing: BodyWeightEntity) : WeightDialog
}

/** Saisie d'une pesée, partagée par l'accueil (« + Pesée ») et l'écran Corps. */
@HiltViewModel
class WeightEntryViewModel @Inject constructor(private val repository: BodyRepository) : MessageViewModel() {
    private val _dialog = MutableStateFlow<WeightDialog?>(null)
    val dialog: StateFlow<WeightDialog?> = _dialog

    fun add() { _dialog.value = WeightDialog.Edit(null) }
    fun edit(entry: BodyWeightEntity) { _dialog.value = WeightDialog.Edit(entry) }
    fun dismiss() { _dialog.value = null }

    fun save(entry: BodyWeightEntity, replace: Boolean = false) = viewModelScope.launch {
        when (val r = repository.saveWeight(entry, replace)) {
            SaveWeightResult.Saved -> _dialog.value = null
            is SaveWeightResult.Conflict -> _dialog.value = WeightDialog.Conflict(entry, r.existing)
        }
    }

    fun delete(entry: BodyWeightEntity, dateText: String) = viewModelScope.launch {
        repository.deleteWeight(entry)
        message(R.string.body_weight_deleted, dateText, undo = { repository.restoreWeight(entry) })
    }
}

@Composable
fun WeightDialogs(dialog: WeightDialog?, viewModel: WeightEntryViewModel) {
    val f = rememberFormatter()
    when (dialog) {
        null -> Unit
        is WeightDialog.Edit -> WeightEditDialog(dialog.entry, viewModel::dismiss) { viewModel.save(it) }
        is WeightDialog.Conflict -> ConfirmDialog(
            title = stringResource(R.string.body_replace_title),
            body = stringResource(R.string.body_replace_body, f.date(dialog.existing.date), f.kg(dialog.existing.weightKg)),
            confirmLabel = stringResource(R.string.action_replace),
            onConfirm = { viewModel.save(dialog.entry, replace = true) },
            onDismiss = viewModel::dismiss,
        )
    }
}

@Composable
private fun WeightEditDialog(entry: BodyWeightEntity?, onDismiss: () -> Unit, onSave: (BodyWeightEntity) -> Unit) {
    var date by rememberSaveable { mutableStateOf(entry?.date ?: LocalDate.now()) }
    var weight by rememberSaveable {
        mutableStateOf(entry?.weightKg?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString().replace('.', ',') }.orEmpty())
    }
    var note by rememberSaveable { mutableStateOf(entry?.note.orEmpty()) }
    val parsed = parseDecimal(weight)
    val invalid = weight.isNotBlank() && (parsed == null || parsed !in WEIGHT_RANGE)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (entry == null) R.string.body_add_weight else R.string.body_edit_weight)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(stringResource(R.string.body_date), date, { date = it })
                NumberField(
                    weight, { weight = it }, stringResource(R.string.body_weight), isError = invalid,
                    supportingText = if (invalid) stringResource(R.string.body_weight_invalid) else null,
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it }, label = { Text(stringResource(R.string.body_note)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null && parsed in WEIGHT_RANGE, onClick = {
                onSave((entry ?: BodyWeightEntity(date = date, weightKg = 0.0)).copy(date = date, weightKg = parsed!!, note = note.trim()))
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
