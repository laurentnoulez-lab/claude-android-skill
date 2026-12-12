package be.noulez.body.ui.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import be.noulez.body.R
import be.noulez.body.data.db.entity.ProgramEntity
import be.noulez.body.data.share.ProgramImportPreview

/** Partage d'un entraînement : envoi via une autre application ou enregistrement dans un fichier. */
@Composable
fun ShareProgramDialog(
    program: ProgramEntity,
    onDismiss: () -> Unit,
    onSend: (includeWeights: Boolean) -> Unit,
    onSave: (includeWeights: Boolean) -> Unit,
) {
    var includeWeights by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.program_share_title, program.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.program_share_body), style = MaterialTheme.typography.bodyMedium)
                CheckRow(stringResource(R.string.program_share_include_weights), includeWeights) { includeWeights = it }
                Button(onClick = { onSend(includeWeights) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.program_share_send))
                }
                OutlinedButton(onClick = { onSave(includeWeights) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.program_share_save))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Résumé de l'import avant confirmation : rien n'est écrit tant que l'utilisateur n'a pas validé. */
@Composable
fun ImportProgramDialog(preview: ProgramImportPreview, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val program = preview.file.program
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.program_import_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(preview.programName, style = MaterialTheme.typography.titleMedium)
                if (program.description.isNotBlank()) Text(program.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    pluralStringResource(
                        R.plurals.program_import_summary, preview.sessionCount, preview.sessionCount,
                        pluralStringResource(R.plurals.program_import_sets, preview.setCount, preview.setCount),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
                program.sessions.forEach { s ->
                    Text("• " + s.name, style = MaterialTheme.typography.bodyMedium)
                }
                if (preview.reusedExercises.isNotEmpty()) {
                    Text(stringResource(R.string.program_import_reused, preview.reusedExercises.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
                }
                if (preview.newExercises.isNotEmpty()) {
                    Text(stringResource(R.string.program_import_new, preview.newExercises.joinToString(", ")), style = MaterialTheme.typography.bodySmall)
                }
                if (!preview.file.includesWeights) {
                    Text(stringResource(R.string.program_import_no_weights), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.program_import_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
