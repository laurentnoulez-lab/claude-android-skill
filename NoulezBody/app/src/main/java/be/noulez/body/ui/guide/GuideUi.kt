package be.noulez.body.ui.guide

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import be.noulez.body.R
import be.noulez.body.core.matchesSearch
import be.noulez.body.data.guide.ExerciseGuide
import be.noulez.body.data.guide.ExerciseGuides
import be.noulez.body.data.guide.GuideCatalog
import be.noulez.body.data.guide.GuideVideo
import be.noulez.body.ui.components.SectionCard

/** Catalogue des fiches (null pendant le premier chargement, en arrière-plan). */
@Composable
fun rememberGuideCatalog(): GuideCatalog? {
    val context = LocalContext.current
    val state by produceState(ExerciseGuides.cached(), context) { value = ExerciseGuides.catalog(context) }
    return state
}

/** Fiche associée à [guideId] (null si aucune, inconnue ou pas encore chargée). */
@Composable
fun rememberGuide(guideId: String?): ExerciseGuide? = if (guideId == null) null else rememberGuideCatalog()?.get(guideId)

/** Proportions des schémas fournis (630 × 705 px). */
private const val SCHEMA_RATIO = 630f / 705f

/**
 * Schéma de la fiche sur fond blanc (aussi en thème sombre : les couleurs du schéma sont
 * prévues pour un fond clair). Description accessible : muscles principaux et secondaires.
 */
@Composable
fun GuideSchema(guide: ExerciseGuide, modifier: Modifier = Modifier, sampleSize: Int = 1) {
    val context = LocalContext.current
    val image: ImageBitmap? by produceState<ImageBitmap?>(null, guide.id, sampleSize) {
        value = ExerciseGuides.schema(context, guide, sampleSize)
    }
    val description = stringResource(
        R.string.guide_schema_description,
        guide.primaryMuscles.joinToString(", ") { it.libelle }.ifEmpty { guide.mainGroup },
        guide.secondaryMuscles.joinToString(", ") { it.libelle }.ifEmpty { stringResource(R.string.guide_none_short) },
    )
    Surface(color = Color.White, shape = MaterialTheme.shapes.medium, modifier = modifier.aspectRatio(SCHEMA_RATIO)) {
        image?.let {
            Image(it, contentDescription = description, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } ?: Box(Modifier.fillMaxSize())
    }
}

/** Contenu complet d'une fiche : schéma, muscles, matériel, explicatif, référence. */
@Composable
fun ExerciseGuideContent(guide: ExerciseGuide, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "${guide.category.libelle} · ${guide.mainGroup}",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GuideSchema(guide, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        GuideBlock(stringResource(R.string.guide_primary), guide.primaryMuscles.joinToString(", ") { it.libelle })
        if (guide.secondaryMuscles.isNotEmpty()) {
            GuideBlock(stringResource(R.string.guide_secondary), guide.secondaryMuscles.joinToString(", ") { it.libelle })
        }
        if (guide.equipment.isNotEmpty()) GuideBlock(stringResource(R.string.guide_equipment), guide.equipment.joinToString(", "))
        GuideBlock(stringResource(R.string.guide_start), guide.explanation.startPosition)
        GuideBlock(stringResource(R.string.guide_execution), guide.explanation.execution)
        if (guide.explanation.keyPoints.isNotEmpty()) {
            GuideBlock(stringResource(R.string.guide_key_points), guide.explanation.keyPoints.joinToString("\n") { "• $it" })
        }
        rememberGuideCatalog()?.video(guide.id)?.let { GuideVideoBlock(it) }
        guide.reference?.bookPage?.let {
            Text(stringResource(R.string.guide_reference, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.guide_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GuideBlock(title: String, body: String) {
    if (body.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Vidéo de démonstration : titre, chaîne, et bouton qui ouvre le lien dans l'application YouTube
 * ou le navigateur (l'application elle-même n'accède pas à Internet).
 */
@Composable
private fun GuideVideoBlock(video: GuideVideo) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.guide_video), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        Text("« ${video.title} »", style = MaterialTheme.typography.bodyMedium)
        val notes = buildList {
            add(stringResource(R.string.guide_video_channel, video.channel))
            if (!video.isFrench) add(stringResource(R.string.guide_video_english))
            if (!video.isExactMatch) add(stringResource(R.string.guide_video_close_match))
        }
        Text(notes.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilledTonalButton(
            onClick = { openVideo(context, video.url) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.PlayCircle, contentDescription = null)
            Text(stringResource(R.string.guide_video_open), modifier = Modifier.padding(start = 8.dp))
        }
        Text(stringResource(R.string.guide_video_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Ouvre [url] (YouTube) dans l'application adaptée ; message si aucune ne peut l'ouvrir. */
internal fun openVideo(context: Context, url: String) {
    if (!ExerciseGuides.isYoutubeWatchUrl(url)) return
    val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
    if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.guide_video_no_app, Toast.LENGTH_LONG).show()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Fiche en plein écran (depuis le détail d'un exercice, la séance ou le choix de fiche). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseGuideDialog(guide: ExerciseGuide, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text(guide.name, maxLines = 2) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.action_close)) } },
                )
            },
        ) { padding ->
            ExerciseGuideContent(
                guide,
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}

/** Carte « Fiche d'exercice » du détail d'un exercice : aperçu, ou proposition d'association. */
@Composable
fun GuideSummaryCard(guide: ExerciseGuide?, onOpen: () -> Unit, onChoose: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(
        modifier = modifier,
        title = stringResource(R.string.guide_section),
        trailing = { TextButton(onClick = onChoose) { Text(stringResource(if (guide == null) R.string.guide_link else R.string.guide_change)) } },
    ) {
        if (guide == null) {
            Text(stringResource(R.string.guide_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@SectionCard
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GuideSchema(guide, Modifier.width(96.dp), sampleSize = 4)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(guide.name, style = MaterialTheme.typography.titleSmall)
                Text(guide.mainGroup, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalButton(onClick = onOpen, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
            Text(stringResource(R.string.guide_open), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/**
 * Choix de la fiche d'un exercice : recherche (accents ignorés), fiches par catégorie,
 * « Aucune fiche » pour retirer le lien, aperçu avant de choisir.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuidePickerDialog(selectedId: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val catalog = rememberGuideCatalog()
    var query by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<ExerciseGuide?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.guide_pick_title)) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.action_close)) } },
                )
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text(stringResource(R.string.guide_search)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                val groups = catalog?.byCategory().orEmpty().map { (c, list) ->
                    c to list.filter { matchesSearch(query, it.name, it.mainGroup, c.libelle) }
                }.filter { it.second.isNotEmpty() }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item(key = "none") {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.guide_pick_none)) },
                            trailingContent = if (selectedId == null) ({ Icon(Icons.Filled.Check, stringResource(R.string.guide_selected)) }) else null,
                            modifier = Modifier.clickable { onPick(null) },
                        )
                        HorizontalDivider()
                    }
                    groups.forEach { (category, list) ->
                        item(key = "c-${category.id}") {
                            Text(
                                category.libelle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
                            )
                        }
                        items(list, key = { it.id }) { g ->
                            ListItem(
                                headlineContent = { Text(g.name) },
                                supportingContent = { Text(g.mainGroup) },
                                leadingContent = if (g.id == selectedId) ({ Icon(Icons.Filled.Check, stringResource(R.string.guide_selected)) }) else null,
                                trailingContent = {
                                    IconButton(onClick = { preview = g }) {
                                        Icon(Icons.Filled.Visibility, stringResource(R.string.guide_preview, g.name))
                                    }
                                },
                                modifier = Modifier.clickable { onPick(g.id) },
                            )
                        }
                    }
                    if (catalog != null && groups.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.exercises_no_result), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    preview?.let { ExerciseGuideDialog(it) { preview = null } }
}
