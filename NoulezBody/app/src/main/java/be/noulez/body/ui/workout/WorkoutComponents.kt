package be.noulez.body.ui.workout

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.content.res.Resources
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.ui.text.style.TextAlign
import be.noulez.body.R
import be.noulez.body.data.db.entity.ExerciseLogWithSets
import be.noulez.body.data.db.entity.SetLogEntity
import be.noulez.body.domain.calc.Trend
import be.noulez.body.timer.RestTimerState
import be.noulez.body.ui.components.Badge
import be.noulez.body.ui.components.Stepper
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.theme.LocalExtraColors
import be.noulez.body.ui.theme.TimerStyle
import kotlinx.coroutines.delay

/** Horloge `elapsedRealtime` rafraîchie plusieurs fois par seconde (pour les décomptes). */
@Composable
fun rememberElapsedTicker(active: Boolean): Long {
    val value by produceState(android.os.SystemClock.elapsedRealtime(), active) {
        while (active) {
            value = android.os.SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    return value
}

/** Données d'affichage d'une série. */
class SetUi(
    val set: SetLogEntity,
    val label: String,
    val isDuration: Boolean,
    val loadAllowed: Boolean,
    val bodyweight: Boolean,
    /** Série correspondante de la dernière séance (« 40 kg × 10 »), si elle existe. */
    val previous: String? = null,
    /** Évolution par rapport à cette série (série validée uniquement). */
    val trend: Trend? = null,
)

/** Libellés des séries tels qu'affichés sur les cartes : « Échauff. », « Série 1 », « Série 2 »… */
fun setLabels(sets: List<SetLogEntity>, resources: Resources): Map<Long, String> {
    var n = 0
    return sets.associate {
        it.id to if (it.isWarmup) resources.getString(R.string.editor_warmup_short) else resources.getString(R.string.editor_set_label, ++n)
    }
}

@Composable
private fun TrendBadge(trend: Trend) {
    val extra = LocalExtraColors.current
    when (trend) {
        Trend.UP -> Badge(stringResource(R.string.trend_up), container = extra.successContainer, content = extra.onSuccessContainer)
        Trend.SAME -> Badge(stringResource(R.string.trend_same), container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
        Trend.DOWN -> Badge(stringResource(R.string.trend_down), container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer)
    }
}

@Composable
fun SetCard(
    ui: SetUi,
    f: Formatter,
    expanded: Boolean,
    showSuggestion: Boolean,
    chronoStart: Long?,
    onExpand: () -> Unit,
    onStep: (SetValueField, Int) -> Unit,
    onEdit: (SetValueField) -> Unit,
    onToggle: () -> Unit,
    onChronoStart: () -> Unit,
    onChronoStop: () -> Unit,
    /** Suppression d'une série non validée (null : non proposée). */
    onDelete: (() -> Unit)? = null,
) {
    val s = ui.set
    val extra = LocalExtraColors.current
    val haptic = LocalHapticFeedback.current
    val actual = f.setText(if (ui.loadAllowed) s.actualWeightKg else null, s.actualReps, s.actualDurationSec, ui.bodyweight)
    val target = f.setText(if (ui.loadAllowed) s.targetWeightKg else null, s.targetReps, s.targetDurationSec, ui.bodyweight)
    val suggested = f.setText(if (ui.loadAllowed) s.suggestedWeightKg else null, s.suggestedReps, s.suggestedDurationSec, ui.bodyweight)
    val doneLabel = stringResource(R.string.cd_completed)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                s.completed -> extra.successContainer
                expanded -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                .semantics { if (s.completed) stateDescription = doneLabel },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (s.isWarmup) Badge(ui.label) else Text(ui.label, style = MaterialTheme.typography.titleSmall)
                    if (s.isProgressed) Badge(stringResource(R.string.workout_suggested_badge), container = extra.successContainer, content = extra.onSuccessContainer)
                    ui.trend?.let { TrendBadge(it) }
                    s.rpe?.let { Text(stringResource(R.string.workout_rpe_value, it), style = MaterialTheme.typography.labelMedium) }
                }
                Text(
                    if (expanded) stringResource(R.string.workout_target_line, target) else actual,
                    style = if (expanded) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                    fontWeight = if (expanded) FontWeight.Normal else FontWeight.SemiBold,
                )
                if (showSuggestion && suggested != target && !s.completed) {
                    Text(
                        stringResource(R.string.workout_suggested_value, suggested),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    )
                }
                ui.previous?.let {
                    Text(
                        stringResource(R.string.workout_previous_set, it), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                s.restTakenSec?.let {
                    Text(stringResource(R.string.editor_rest_after, f.rest(it)), style = MaterialTheme.typography.bodySmall)
                }
            }
            FilledIconToggleButton(
                checked = s.completed,
                onCheckedChange = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onToggle() },
                modifier = Modifier.size(56.dp),
                colors = IconButtonDefaults.filledIconToggleButtonColors(checkedContainerColor = extra.success),
            ) {
                Icon(Icons.Filled.Check, stringResource(if (s.completed) R.string.workout_set_undo else R.string.workout_set_done) + " – " + ui.label)
            }
        }
        AnimatedVisibility(expanded, enter = expandVertically(), exit = shrinkVertically()) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ui.loadAllowed) {
                    Stepper(
                        label = stringResource(R.string.workout_weight),
                        valueText = f.load(s.actualWeightKg, ui.bodyweight),
                        onMinus = { onStep(SetValueField.WEIGHT, -1) }, onPlus = { onStep(SetValueField.WEIGHT, 1) },
                        onValueClick = { onEdit(SetValueField.WEIGHT) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (ui.isDuration) {
                    Stepper(
                        label = stringResource(R.string.workout_duration),
                        valueText = f.seconds(s.actualDurationSec ?: 0),
                        onMinus = { onStep(SetValueField.DURATION, -1) }, onPlus = { onStep(SetValueField.DURATION, 1) },
                        onValueClick = { onEdit(SetValueField.DURATION) }, modifier = Modifier.fillMaxWidth(),
                    )
                    ChronoButton(chronoStart, f, onChronoStart, onChronoStop)
                } else {
                    Stepper(
                        label = stringResource(R.string.workout_reps),
                        valueText = (s.actualReps ?: 0).toString(),
                        onMinus = { onStep(SetValueField.REPS, -1) }, onPlus = { onStep(SetValueField.REPS, 1) },
                        onValueClick = { onEdit(SetValueField.REPS) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
                // Repos après cette série, adaptable pour cette séance seulement (le programme ne change pas).
                Stepper(
                    label = stringResource(R.string.workout_rest_after_set),
                    valueText = f.clock(s.effectiveRestSec),
                    onMinus = { onStep(SetValueField.REST, -1) }, onPlus = { onStep(SetValueField.REST, 1) },
                    onValueClick = { onEdit(SetValueField.REST) }, modifier = Modifier.fillMaxWidth(),
                )
                if (s.restOverrideSec != null) {
                    Text(
                        stringResource(R.string.workout_rest_planned, f.clock(s.restAfterSetSec)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    )
                }
                // Sur écran étroit, le bouton de validation passe à la ligne plutôt que d'être écrasé.
                FlowRow(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onEdit(SetValueField.RPE) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.workout_rpe_short), maxLines = 1)
                    }
                    if (onDelete != null) {
                        TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.workout_delete_set), maxLines = 1)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.Confirm); onToggle() },
                        modifier = Modifier.heightIn(min = 56.dp),
                        colors = if (s.completed) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
                    ) {
                        Icon(Icons.Filled.Check, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (s.completed) R.string.workout_set_undo else R.string.workout_set_done), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChronoButton(start: Long?, f: Formatter, onStart: () -> Unit, onStop: () -> Unit) {
    val now = rememberElapsedTicker(start != null)
    if (start == null) {
        FilledTonalButton(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
            Icon(Icons.Filled.Timer, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.workout_chrono_start))
        }
    } else {
        val sec = ((now - start) / 1000).toInt().coerceAtLeast(0)
        Button(
            onClick = onStop, modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Filled.Stop, null)
            Spacer(Modifier.width(8.dp))
            Text(f.clock(sec) + " — " + stringResource(R.string.workout_chrono_stop), style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** Panneau du minuteur de repos, ancré en bas de l'écran de séance. */
@Composable
fun RestTimerPanel(
    timer: RestTimerState,
    f: Formatter,
    soundOn: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onSkip: () -> Unit,
    onFinishedShown: () -> Unit,
    onToggleSound: () -> Unit,
) {
    val now = rememberElapsedTicker(timer.running)
    if (timer.justFinished) {
        LaunchedEffect(timer) { delay(4_000); onFinishedShown() }
    }
    if (!timer.running && !timer.justFinished) return
    Surface(color = MaterialTheme.colorScheme.primaryContainer, tonalElevation = 6.dp, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (timer.justFinished) {
                Text(
                    stringResource(R.string.workout_rest_over), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onFinishedShown).padding(vertical = 12.dp)
                        .semantics { liveRegion = LiveRegionMode.Assertive },
                )
                return@Column
            }
            val remaining = timer.remainingSec(now)
            val progress = if (timer.totalSec > 0) remaining / timer.totalSec.toFloat() else 0f
            val timerText = f.clock(remaining)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.workout_rest), style = MaterialTheme.typography.labelLarge)
                    Text(timerText, style = TimerStyle, maxLines = 1, softWrap = false, modifier = Modifier.semantics { contentDescription = timerText })
                }
                if (timer.nextLabel.isNotBlank()) {
                    Text(
                        stringResource(R.string.workout_rest_next, timer.nextLabel), style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            val compact = PaddingValues(horizontal = 8.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onMinus, contentPadding = compact, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.workout_rest_minus), maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = onPlus, contentPadding = compact, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.workout_rest_plus), maxLines = 1, softWrap = false)
                }
                Button(onClick = onSkip, contentPadding = compact, modifier = Modifier.weight(1.2f).heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.workout_rest_skip), maxLines = 1, softWrap = false)
                }
                // Muet : coupe la sonnerie de fin de repos (la vibration reste active).
                IconToggleButton(checked = !soundOn, onCheckedChange = { onToggleSound() }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        stringResource(if (soundOn) R.string.workout_sound_off else R.string.workout_sound_on),
                    )
                }
            }
        }
    }
}

/** Ordre des exercices de la séance en cours (le programme n'est pas modifié). */
@Composable
fun ReorderDialog(exercises: List<ExerciseLogWithSets>, onDismiss: () -> Unit, onConfirm: (List<Long>) -> Unit) {
    var order by rememberSaveable { mutableStateOf(exercises.map { it.exerciseLog.id }) }
    val byId = exercises.associateBy { it.exerciseLog.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workout_reorder_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.workout_reorder_body), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                order.forEachIndexed { index, id ->
                    val e = byId[id] ?: return@forEachIndexed
                    val done = e.sets.isNotEmpty() && e.sets.all { it.completed }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("${index + 1}.", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.exerciseLog.exerciseNameSnapshot, style = MaterialTheme.typography.bodyLarge)
                            when {
                                e.exerciseLog.skipped -> Text(stringResource(R.string.workout_skipped), style = MaterialTheme.typography.bodySmall)
                                done -> Text(stringResource(R.string.workout_reorder_done), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        IconButton(
                            onClick = { order = order.toMutableList().apply { add(index - 1, removeAt(index)) } },
                            enabled = index > 0,
                        ) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.action_move_up) + " " + e.exerciseLog.exerciseNameSnapshot) }
                        IconButton(
                            onClick = { order = order.toMutableList().apply { add(index + 1, removeAt(index)) } },
                            enabled = index < order.lastIndex,
                        ) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.action_move_down) + " " + e.exerciseLog.exerciseNameSnapshot) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(order) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun NoteDialog(title: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 3, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
