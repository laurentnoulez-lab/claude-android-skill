package be.noulez.body.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import be.noulez.body.R

/**
 * Widget « Entraînement » (1.6.0) : séances de l'entraînement actif ; un appui sur une séance la
 * démarre dans l'application (ou reprend la séance en cours). Bouton « Séance libre ».
 */
class TrainingWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val loader = context.widgetDataLoader()
        val initial = loadInitial(TrainingWidgetData()) { loader.training() }
        provideContent {
            // Données suivies en direct tant que le widget est actif ; sinon relues à la mise à jour.
            val data by remember { loader.trainingFlow().safeForWidget() }.collectAsState(initial)
            GlanceTheme { TrainingWidgetContent(data) }
        }
    }
}

class TrainingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TrainingWidget()
}

@Composable
fun TrainingWidgetContent(data: TrainingWidgetData) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    Column(
        GlanceModifier.fillMaxSize().background(colors.widgetBackground).cornerRadius(16.dp).padding(12.dp),
    ) {
        Text(
            data.programName ?: context.getString(R.string.widget_training_name),
            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, color = colors.primary),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity(WidgetIntents.openApp(context))),
        )
        Spacer(GlanceModifier.height(6.dp))
        if (data.inProgressId != null) {
            Text(
                context.getString(R.string.widget_resume, data.inProgressName.orEmpty()),
                style = TextStyle(fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer),
                maxLines = 2,
                modifier = GlanceModifier.fillMaxWidth().background(colors.primaryContainer).cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clickable(actionStartActivity(WidgetIntents.openWorkout(context, data.inProgressId))),
            )
            Spacer(GlanceModifier.height(6.dp))
        }
        Box(GlanceModifier.defaultWeight().fillMaxWidth()) {
            when {
                data.programName == null -> Text(
                    context.getString(R.string.widget_no_program),
                    style = TextStyle(color = colors.onSurfaceVariant),
                )
                data.sessions.isEmpty() -> Text(
                    context.getString(R.string.widget_no_session),
                    style = TextStyle(color = colors.onSurfaceVariant),
                )
                // Liste défilante : tout le programme reste accessible, quel que soit le nombre de séances.
                else -> LazyColumn(GlanceModifier.fillMaxSize()) {
                    items(data.sessions, itemId = { it.id }) { s -> SessionRow(s) }
                }
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        Button(
            text = context.getString(R.string.home_free_workout),
            onClick = actionStartActivity(WidgetIntents.startFree(context)),
            colors = ButtonDefaults.buttonColors(backgroundColor = colors.primary, contentColor = colors.onPrimary),
            modifier = GlanceModifier.fillMaxWidth(),
        )
    }
}

/** Ligne d'une séance (visible aussi des tests de rendu). */
@Composable
internal fun SessionRow(s: WidgetSession) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val details = context.resources.getQuantityString(R.plurals.widget_exercise_count, s.exerciseCount, s.exerciseCount)
    Column(GlanceModifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Column(
            GlanceModifier.fillMaxWidth()
                .background(if (s.suggested) colors.secondaryContainer else colors.surfaceVariant)
                .cornerRadius(10.dp)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clickable(actionStartActivity(WidgetIntents.startSession(context, s.id)))
                .semantics { contentDescription = context.getString(R.string.widget_start_session, s.name) },
        ) {
            Text(
                s.name, maxLines = 1,
                style = TextStyle(fontWeight = FontWeight.Bold, color = if (s.suggested) colors.onSecondaryContainer else colors.onSurfaceVariant),
            )
            Text(
                if (s.suggested) context.getString(R.string.widget_suggested, details) else details, maxLines = 1,
                style = TextStyle(fontSize = 12.sp, color = if (s.suggested) colors.onSecondaryContainer else colors.onSurfaceVariant),
            )
        }
    }
}
