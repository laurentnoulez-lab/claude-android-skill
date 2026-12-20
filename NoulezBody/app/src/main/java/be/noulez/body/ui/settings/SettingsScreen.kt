package be.noulez.body.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.noulez.body.R
import be.noulez.body.data.backup.summary
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.model.SuggestionMode
import be.noulez.body.domain.model.ThemeMode
import be.noulez.body.ui.components.ConfirmDialog
import be.noulez.body.ui.components.MessageEffect
import be.noulez.body.ui.components.NoulezTopBar
import be.noulez.body.ui.components.NumberInputDialog
import be.noulez.body.ui.format.Formatter
import be.noulez.body.ui.format.labelRes
import be.noulez.body.ui.format.rememberFormatter
import java.time.LocalDateTime

private const val MAX_REST_SEC = 900
private const val MIN_INCREMENT = 0.25
private const val MAX_INCREMENT = 50.0

/** Réglage numérique en cours d'édition. */
private class NumberSetting(val title: String, val initial: Double, val decimal: Boolean, val apply: (AppSettings, Double) -> AppSettings)

@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val pendingImport by viewModel.pendingImport.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    MessageEffect(viewModel)
    val f = rememberFormatter()
    var editing by remember { mutableStateOf<NumberSetting?>(null) }

    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportKind.JSON.mime)) { uri ->
        uri?.let { viewModel.export(ExportKind.JSON, it) }
    }
    val exportSets = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportKind.CSV_SETS.mime)) { uri ->
        uri?.let { viewModel.export(ExportKind.CSV_SETS, it) }
    }
    val exportWeights = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportKind.CSV_WEIGHTS.mime)) { uri ->
        uri?.let { viewModel.export(ExportKind.CSV_WEIGHTS, it) }
    }
    val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.readImport(it) }
    }
    val context = LocalContext.current
    val chooserTitle = stringResource(R.string.settings_backup_send_chooser)
    LaunchedEffect(viewModel) {
        viewModel.sendEvents.collect { uri ->
            val send = Intent(Intent.ACTION_SEND).apply {
                type = ExportKind.JSON.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                context.startActivity(Intent.createChooser(send, chooserTitle))
            } catch (_: ActivityNotFoundException) {
                // Aucune application de partage : « Enregistrer une sauvegarde » reste disponible.
            }
        }
    }

    Scaffold(
        topBar = { NoulezTopBar(stringResource(R.string.settings_title), onBack = onBack) },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        val s = settings ?: return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            // Sauvegarde en premier : c'est ce qui protège les données (changement de téléphone).
            Section(stringResource(R.string.settings_section_backup))
            Text(
                s.lastBackupAt?.let { stringResource(R.string.settings_backup_last, f.date(it), f.time(it)) }
                    ?: stringResource(R.string.settings_backup_never),
                style = MaterialTheme.typography.bodyMedium,
                color = if (s.lastBackupAt == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ActionRow(Icons.Filled.Share, stringResource(R.string.settings_backup_send), !busy) { viewModel.sendBackup() }
            ActionRow(Icons.Filled.FileDownload, stringResource(R.string.settings_export_json), !busy) { exportJson.launch(ExportKind.JSON.fileName()) }
            ActionRow(Icons.Filled.FileUpload, stringResource(R.string.settings_import_json), !busy) {
                importJson.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }
            Text(
                stringResource(R.string.settings_backup_help), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Section(stringResource(R.string.settings_section_rest))
            val restSets = stringResource(R.string.settings_rest_sets)
            ValueRow(restSets, f.rest(s.defaultRestBetweenSetsSec)) {
                editing = NumberSetting(restSets, s.defaultRestBetweenSetsSec.toDouble(), false) { a, v -> a.copy(defaultRestBetweenSetsSec = v.toInt().coerceIn(0, MAX_REST_SEC)) }
            }
            Text(
                stringResource(R.string.settings_rest_exercises_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            Section(stringResource(R.string.settings_section_increments))
            val barbell = stringResource(R.string.settings_increment_barbell)
            ValueRow(barbell, f.kg(s.incrementBarbellKg)) {
                editing = NumberSetting(barbell, s.incrementBarbellKg, true) { a, v -> a.copy(incrementBarbellKg = v.coerceIn(MIN_INCREMENT, MAX_INCREMENT)) }
            }
            val dumbbell = stringResource(R.string.settings_increment_dumbbell)
            ValueRow(dumbbell, f.kg(s.incrementDumbbellKg)) {
                editing = NumberSetting(dumbbell, s.incrementDumbbellKg, true) { a, v -> a.copy(incrementDumbbellKg = v.coerceIn(MIN_INCREMENT, MAX_INCREMENT)) }
            }
            val machine = stringResource(R.string.settings_increment_machine)
            ValueRow(machine, f.kg(s.incrementMachineKg)) {
                editing = NumberSetting(machine, s.incrementMachineKg, true) { a, v -> a.copy(incrementMachineKg = v.coerceIn(MIN_INCREMENT, MAX_INCREMENT)) }
            }

            Section(stringResource(R.string.settings_section_progression))
            RadioRow(stringResource(R.string.settings_suggestion_auto), s.suggestionMode == SuggestionMode.AUTO_APPLY) {
                viewModel.update { it.copy(suggestionMode = SuggestionMode.AUTO_APPLY) }
            }
            RadioRow(stringResource(R.string.settings_suggestion_display), s.suggestionMode == SuggestionMode.DISPLAY_ONLY) {
                viewModel.update { it.copy(suggestionMode = SuggestionMode.DISPLAY_ONLY) }
            }
            SwitchRow(stringResource(R.string.settings_rest_reduction), s.restReductionEnabled) { v -> viewModel.update { it.copy(restReductionEnabled = v) } }
            if (s.restReductionEnabled) {
                val floor = stringResource(R.string.settings_rest_floor)
                ValueRow(floor, f.rest(s.restFloorSec)) {
                    editing = NumberSetting(floor, s.restFloorSec.toDouble(), false) { a, v -> a.copy(restFloorSec = v.toInt().coerceIn(0, MAX_REST_SEC)) }
                }
            }
            SwitchRow(stringResource(R.string.settings_duration_load), s.durationAddLoadEnabled) { v -> viewModel.update { it.copy(durationAddLoadEnabled = v) } }
            SwitchRow(stringResource(R.string.settings_deload), s.deloadEnabled) { v -> viewModel.update { it.copy(deloadEnabled = v) } }

            Section(stringResource(R.string.settings_section_display))
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
            ThemeMode.entries.forEach { m ->
                RadioRow(stringResource(m.labelRes), s.themeMode == m) { viewModel.update { it.copy(themeMode = m) } }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchRow(stringResource(R.string.settings_dynamic_color), s.dynamicColor) { v -> viewModel.update { it.copy(dynamicColor = v) } }
            }

            Section(stringResource(R.string.settings_section_timer))
            SwitchRow(stringResource(R.string.settings_timer_sound), s.timerSound) { v -> viewModel.update { it.copy(timerSound = v) } }
            SwitchRow(stringResource(R.string.settings_timer_vibration), s.timerVibration) { v -> viewModel.update { it.copy(timerVibration = v) } }
            ActionRow(Icons.Filled.NotificationsActive, stringResource(R.string.settings_timer_test), true) { viewModel.testAlert() }
            Text(
                stringResource(R.string.settings_timer_sound_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            SwitchRow(stringResource(R.string.settings_keep_screen_on), s.keepScreenOn) { v -> viewModel.update { it.copy(keepScreenOn = v) } }

            Section(stringResource(R.string.settings_section_data))
            ActionRow(Icons.Filled.TableChart, stringResource(R.string.settings_export_csv_sets), !busy) { exportSets.launch(ExportKind.CSV_SETS.fileName()) }
            ActionRow(Icons.Filled.TableChart, stringResource(R.string.settings_export_csv_weights), !busy) { exportWeights.launch(ExportKind.CSV_WEIGHTS.fileName()) }
            Text(
                stringResource(R.string.settings_data_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp),
            )
        }
    }

    editing?.let { e ->
        NumberInputDialog(
            title = e.title, initial = plain(e.initial), decimal = e.decimal, onDismiss = { editing = null },
            onConfirm = { v -> editing = null; if (v != null) viewModel.update { e.apply(it, v) } },
        )
    }
    pendingImport?.let { backup ->
        val sum = backup.summary()
        ConfirmDialog(
            title = stringResource(R.string.settings_import_confirm_title),
            body = stringResource(
                R.string.settings_import_confirm_body, exportedText(sum.exportedAt, f), sum.appVersion,
                sum.exercises, sum.programs, sum.workouts, sum.weights,
            ),
            confirmLabel = stringResource(R.string.action_replace),
            onConfirm = viewModel::confirmImport, onDismiss = viewModel::cancelImport,
        )
    }
}

private fun exportedText(raw: String, f: Formatter): String = try {
    val t = LocalDateTime.parse(raw)
    f.date(t.toLocalDate()) + " " + "%02d:%02d".format(t.hour, t.minute)
} catch (_: java.time.format.DateTimeParseException) {
    raw
}

private fun plain(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString().replace('.', ',')

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(
        title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Text(value, style = MaterialTheme.typography.titleMedium) },
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}

@Composable
private fun ActionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}
