package be.noulez.body.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import be.noulez.body.R
import be.noulez.body.ui.format.Formatter

/** Widget « Statistiques » (1.6.0) : séances du mois, semaines d'affilée, total, dernier poids. */
class StatsWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val loader = context.widgetDataLoader()
        val initial = loadInitial(StatsWidgetData()) { loader.stats() }
        provideContent {
            val data by remember { loader.statsFlow().safeForWidget() }.collectAsState(initial)
            GlanceTheme { StatsWidgetContent(data) }
        }
    }
}

class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()
}

@Composable
fun StatsWidgetContent(data: StatsWidgetData) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val f = remember(context) { Formatter(context.resources) }
    Column(
        GlanceModifier.fillMaxSize().background(colors.widgetBackground).cornerRadius(16.dp).padding(12.dp)
            .clickable(actionStartActivity(WidgetIntents.openStats(context))),
    ) {
        Text(
            context.getString(R.string.stats_title),
            style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, color = colors.primary), maxLines = 1,
        )
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            Tile(data.monthCount.toString(), context.getString(R.string.home_month_workouts))
            Spacer(GlanceModifier.width(6.dp))
            Tile(data.weekStreak.toString(), context.getString(R.string.home_streak))
        }
        Spacer(GlanceModifier.height(6.dp))
        Row(GlanceModifier.fillMaxWidth()) {
            Tile(data.totalCount.toString(), context.getString(R.string.widget_total))
            Spacer(GlanceModifier.width(6.dp))
            Tile(data.lastWeightKg?.let { f.kg(it) } ?: context.getString(R.string.dash), context.getString(R.string.widget_last_weight))
        }
        Spacer(GlanceModifier.height(6.dp))
        val name = data.lastWorkoutName
        val date = data.lastWorkoutDate
        Text(
            if (name != null && date != null) context.getString(R.string.widget_last_workout, name, f.shortDate(date))
            else context.getString(R.string.home_no_workout),
            style = TextStyle(fontSize = 12.sp, color = colors.onSurfaceVariant), maxLines = 1,
        )
    }
}

@Composable
private fun RowScope.Tile(value: String, label: String) {
    val colors = GlanceTheme.colors
    Column(GlanceModifier.defaultWeight().background(colors.secondaryContainer).cornerRadius(12.dp).padding(horizontal = 8.dp, vertical = 5.dp)) {
        Text(value, style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = colors.onSecondaryContainer), maxLines = 1)
        Text(label, style = TextStyle(fontSize = 11.sp, color = colors.onSecondaryContainer), maxLines = 2)
    }
}
