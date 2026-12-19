package be.noulez.body.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.noulez.body.R
import be.noulez.body.ui.format.rememberFormatter
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalBox
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.ColumnCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import java.time.LocalDate
import kotlin.math.ceil

/** Point d'une série temporelle (x = date). */
data class DatePoint(val date: LocalDate, val value: Double)

/** Bande horizontale colorée (ex. catégories d'IMC de l'OMS). */
data class ChartBand(val range: ClosedFloatingPointRange<Double>, val color: Color, val label: String)

/**
 * Courbe temporelle interactive (toucher un point affiche la valeur et la date). Gère les cas
 * « aucune donnée » et « une seule donnée » par un message explicite.
 */
@Composable
fun TimeLineChart(
    title: String,
    points: List<DatePoint>,
    valueText: (Double) -> String,
    modifier: Modifier = Modifier,
    secondary: List<DatePoint> = emptyList(),
    bands: List<ChartBand> = emptyList(),
    decimals: Int = 1,
) {
    val f = rememberFormatter()
    when {
        points.isEmpty() -> ChartMessage(stringResource(R.string.stats_no_data), modifier)
        points.size == 1 -> ChartMessage(
            stringResource(R.string.stats_single_data, valueText(points[0].value), f.date(points[0].date)), modifier,
        )
        else -> ProvideVicoTheme(rememberM3VicoTheme()) {
            val producer = remember { CartesianChartModelProducer() }
            LaunchedEffect(points, secondary) {
                producer.runTransaction {
                    lineModel {
                        series(points.map { it.date.toEpochDay() }, points.map { it.value })
                        if (secondary.size >= 2) series(secondary.map { it.date.toEpochDay() }, secondary.map { it.value })
                    }
                }
            }
            val primary = MaterialTheme.colorScheme.primary
            val tertiary = MaterialTheme.colorScheme.tertiary
            val lines = listOf(
                LineCartesianLayer.rememberLine(
                    fill = remember(primary) { LineCartesianLayer.LineFill.single(Fill(primary)) },
                    pointProvider = LineCartesianLayer.PointProvider.single(
                        LineCartesianLayer.Point(rememberShapeComponent(Fill(primary), CircleShape), 6.dp),
                    ),
                ),
                LineCartesianLayer.rememberLine(
                    fill = remember(tertiary) { LineCartesianLayer.LineFill.single(Fill(tertiary)) },
                    stroke = LineCartesianLayer.LineStroke.Dashed(),
                ),
            )
            val all = points.map { it.value } + secondary.map { it.value }
            val span = (all.max() - all.min()).coerceAtLeast(1.0)
            val minY = all.min() - span * 0.15
            val maxY = all.max() + span * 0.15
            val minDay = points.minOf { it.date.toEpochDay() }.toDouble()
            val maxDay = points.maxOf { it.date.toEpochDay() }.toDouble()
            val labelSpacing = ceil((maxDay - minDay) / 4.0).toInt().coerceAtLeast(1)
            val bandComponents = bands.mapNotNull { band ->
                val from = maxOf(band.range.start, minY)
                val to = minOf(band.range.endInclusive, maxY)
                if (from >= to) null else HorizontalBox(y = { from..to }, box = ShapeComponent(Fill(band.color.copy(alpha = 0.16f))))
            }
            val chart = rememberCartesianChart(
                rememberLineCartesianLayer(
                    lineProvider = LineCartesianLayer.LineProvider.series(lines),
                    rangeProvider = remember(minY, maxY) { CartesianLayerRangeProvider.fixed(minY = minY, maxY = maxY) },
                ),
                startAxis = VerticalAxis.rememberStart(
                    valueFormatter = remember(f) { CartesianValueFormatter { _, v, _ -> f.number(v, decimals) } },
                ),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = remember(f) { CartesianValueFormatter { _, v, _ -> f.shortDate(LocalDate.ofEpochDay(v.toLong())) } },
                    itemPlacer = remember(labelSpacing) { HorizontalAxis.ItemPlacer.aligned(spacing = { labelSpacing }) },
                ),
                marker = rememberMarker { targets ->
                    val t = targets.firstOrNull() as? LineCartesianLayerMarkerTarget
                    val y = t?.points?.firstOrNull()?.entry?.y
                    if (t == null || y == null) "" else "${f.date(LocalDate.ofEpochDay(t.x.toLong()))} : ${valueText(y)}"
                },
                decorations = bandComponents,
                getXStep = { _, _, _ -> 1.0 },
            )
            CartesianChartHost(
                chart = chart,
                modelProducer = producer,
                modifier = modifier.fillMaxWidth().height(220.dp).semantics { contentDescription = title },
                scrollState = rememberVicoScrollState(scrollEnabled = false),
                zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
            )
        }
    }
}

/** Libellés des barres, enregistrés dans le modèle du graphique avec les valeurs. */
private val BarLabelsKey = ExtraStore.Key<List<String>>()

/** Libellé d'une barre ; jamais vide (Vico refuse un libellé vide et lève une exception). */
internal fun barLabel(labels: List<String>?, x: Double): String =
    labels?.getOrNull(x.toInt())?.takeIf { it.isNotBlank() } ?: "–"

/** Histogramme (catégories textuelles en abscisse). */
@Composable
fun BarChart(
    title: String,
    labels: List<String>,
    values: List<Double>,
    valueText: (Double) -> String,
    modifier: Modifier = Modifier,
) {
    if (values.isEmpty() || values.all { it == 0.0 }) {
        ChartMessage(stringResource(R.string.stats_no_data), modifier)
        return
    }
    ProvideVicoTheme(rememberM3VicoTheme()) {
        val producer = remember { CartesianChartModelProducer() }
        // Les libellés voyagent AVEC les valeurs dans le modèle du graphique. Auparavant, au passage
        // « Par semaine » → « Par mois », les nouveaux libellés (moins nombreux) étaient lus alors que
        // le graphique contenait encore les barres hebdomadaires : libellé vide → exception Vico
        // (« CartesianValueFormatter.format returned a blank string ») et arrêt de l'application.
        LaunchedEffect(values, labels) {
            producer.runTransaction {
                columnModel { series(values) }
                extras { it[BarLabelsKey] = labels }
            }
        }
        val primary = MaterialTheme.colorScheme.primary
        val labelSpacing = ceil(labels.size / 6.0).toInt().coerceAtLeast(1)
        val chart = rememberCartesianChart(
            rememberColumnCartesianLayer(
                columnProvider = com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer.ColumnProvider.series(
                    rememberLineComponent(Fill(primary), thickness = 14.dp, shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                ),
                rangeProvider = remember { CartesianLayerRangeProvider.fixed(minY = 0.0) },
            ),
            startAxis = VerticalAxis.rememberStart(
                valueFormatter = remember { CartesianValueFormatter { _, v, _ -> v.toInt().toString() } },
                itemPlacer = remember { VerticalAxis.ItemPlacer.step(step = { 1.0 }) },
            ),
            bottomAxis = HorizontalAxis.rememberBottom(
                valueFormatter = remember { CartesianValueFormatter { context, v, _ -> barLabel(context.model.extraStore.getOrNull(BarLabelsKey), v) } },
                itemPlacer = remember(labelSpacing) { HorizontalAxis.ItemPlacer.aligned(spacing = { labelSpacing }) },
            ),
            marker = rememberMarker { targets ->
                val t = targets.firstOrNull() as? ColumnCartesianLayerMarkerTarget
                val y = t?.columns?.firstOrNull()?.entry?.y
                if (t == null || y == null) "" else "${labels.getOrElse(t.x.toInt()) { "" }} : ${valueText(y)}"
            },
        )
        CartesianChartHost(
            chart = chart,
            modelProducer = producer,
            modifier = modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = title },
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
        )
    }
}

@Composable
private fun rememberMarker(text: (List<com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarker.Target>) -> String): DefaultCartesianMarker {
    val surface = MaterialTheme.colorScheme.inverseSurface
    val onSurface = MaterialTheme.colorScheme.inverseOnSurface
    val label = rememberTextComponent(
        style = TextStyle(color = onSurface, fontSize = 13.sp),
        padding = Insets(horizontal = 8.dp, vertical = 4.dp),
        background = rememberShapeComponent(Fill(surface), RoundedCornerShape(6.dp)),
    )
    return rememberDefaultCartesianMarker(
        label = label,
        valueFormatter = remember(text) { DefaultCartesianMarker.ValueFormatter { _, targets -> text(targets) } },
        guideline = rememberLineComponent(Fill(MaterialTheme.colorScheme.outline), thickness = 1.dp),
    )
}

@Composable
private fun ChartMessage(text: String, modifier: Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 24.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
