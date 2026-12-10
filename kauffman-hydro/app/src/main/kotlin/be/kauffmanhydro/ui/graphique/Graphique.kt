package be.kauffmanhydro.ui.graphique

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Graduations
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Regression
import be.kauffmanhydro.core.Regressions
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Tendance
import be.kauffmanhydro.data.MesureVue
import be.kauffmanhydro.ui.accueil.texteTendance
import be.kauffmanhydro.ui.commun.BadgeExemple
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.mesures.PastilleStatut
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlin.math.hypot

class GraphiqueVM(c: Conteneur) : ViewModel() {
    val donnees: StateFlow<Pair<List<MesureVue>, String>?> = combine(c.mesures.vues, c.reglages.reglages) { v, r -> v.filter { it.pointGraphique } to r.stationPrincipale }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

fun texteRegression(r: Regression): String =
    "y = %.4f·x %s %.3f   R² = %.4f   (n = %d)".format(Locale.FRANCE, r.pente, if (r.ordonnee < 0) "−" else "+", kotlin.math.abs(r.ordonnee), r.r2, r.n)

private typealias Locale = java.util.Locale

@Composable
fun RouteGraphique(onOuvrirMesure: (String) -> Unit) {
    val vm = vueModele { GraphiqueVM(it) }
    val d by vm.donnees.collectAsStateWithLifecycle()
    val (tous, station) = d ?: return
    var regression by rememberSaveable { mutableStateOf(true) }
    var exemples by rememberSaveable { mutableStateOf(true) }
    var selection by rememberSaveable { mutableStateOf<String?>(null) }
    val points = tous.filter { exemples || !it.exemple }
    val reg = if (regression) Regressions.calculer(points.map { it.coteStationMm!! / 1000.0 }, points.map { it.altitudeSiteMm!! / 1000.0 }) else null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(regression, { regression = !regression }, label = { Text("Régression") })
            if (tous.any { it.exemple }) FilterChip(exemples, { exemples = !exemples }, label = { Text("Exemples") })
        }
        if (points.isEmpty()) {
            Text("Aucune mesure associée à une cote de station pour l'instant.")
            return@Column
        }
        Nuage(points, reg, selection, { selection = it }, station, Modifier.fillMaxWidth().height(380.dp))
        Legende(points.any { it.exemple })
        reg?.let {
            Text(texteRegression(it), style = MaterialTheme.typography.titleSmall)
            val nbEx = points.count { p -> p.exemple }
            if (nbEx > 0) {
                Text(
                    "Attention : régression calculée avec $nbEx mesure(s) d'EXEMPLE fictive(s). Masquez les exemples pour la loi réelle.",
                    style = MaterialTheme.typography.bodySmall, color = CouleursHydro.alerte,
                )
            }
            Text("x = cote à la station $station (m), y = altitude au site (m). Ajustement linéaire valable dans la plage des mesures.", style = MaterialTheme.typography.bodySmall)
        }
        if (regression && reg == null) Text("Régression : au moins 2 points de cotes différentes nécessaires.", style = MaterialTheme.typography.bodySmall)
        points.firstOrNull { it.id == selection }?.let { v ->
            CarteSection("Mesure du ${Temps.dateHeure(v.instant)}") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { PastilleStatut(v); if (v.exemple) BadgeExemple() }
                LigneInfo("Altitude au site", Longueurs.texteM(v.altitudeSiteMm, 2))
                LigneInfo("Cote station $station", Longueurs.texteM(v.coteStationMm, 3))
                LigneInfo("Tendance", texteTendance(v.tendance, v.association?.variationMmH))
                LigneInfo("Mode", v.mode.libelle)
                reg?.let { r -> LigneInfo("Écart à la droite", "${Longueurs.texte(v.altitudeSiteMm!! - r.y(v.coteStationMm!! / 1000.0) * 1000, 3, signe = true)} m") }
                TextButton(onClick = { onOuvrirMesure(v.id) }) { Text("Ouvrir la mesure") }
            }
        }
    }
}

@Composable
private fun Legende(avecExemples: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(Tendance.MONTEE to "Montée", Tendance.DESCENTE to "Descente", Tendance.STABLE to "Stable / ?").forEach { (t, l) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(CouleursHydro.tendance(t), CircleShape))
                Text(" $l", style = MaterialTheme.typography.labelSmall)
            }
        }
        if (avecExemples) Text("○ exemple", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun Nuage(
    points: List<MesureVue>,
    reg: Regression?,
    selection: String?,
    onSelection: (String?) -> Unit,
    station: String,
    modifier: Modifier = Modifier,
) {
    val mesureur = rememberTextMeasurer()
    val couleurAxe = MaterialTheme.colorScheme.outline
    val couleurTexte = MaterialTheme.colorScheme.onSurface
    val couleurReg = MaterialTheme.colorScheme.primary
    val styleTexte = TextStyle(fontSize = 10.sp, color = couleurTexte)
    val xs = points.map { it.coteStationMm!! / 1000.0 }
    val ys = points.map { it.altitudeSiteMm!! / 1000.0 }
    val gx = Graduations.calculer(xs.min() - 0.05, xs.max() + 0.05, 5)
    val gy = Graduations.calculer(ys.min() - 0.05, ys.max() + 0.05, 5)
    val (x0, x1) = gx.first() to gx.last()
    val (y0, y1) = gy.first() to gy.last()
    Canvas(
        modifier.pointerInput(points, x0, x1, y0, y1) {
            detectTapGestures { o ->
                val g = 56.dp.toPx(); val b = 36.dp.toPx(); val w = size.width - g - 8.dp.toPx(); val h = size.height - b - 8.dp.toPx()
                val plus = points.minByOrNull { v ->
                    val px = g + w * ((v.coteStationMm!! / 1000.0 - x0) / (x1 - x0)).toFloat()
                    val py = 8.dp.toPx() + h * (1f - ((v.altitudeSiteMm!! / 1000.0 - y0) / (y1 - y0)).toFloat())
                    hypot(px - o.x, py - o.y)
                }
                val dist = plus?.let { v ->
                    val px = g + w * ((v.coteStationMm!! / 1000.0 - x0) / (x1 - x0)).toFloat()
                    val py = 8.dp.toPx() + h * (1f - ((v.altitudeSiteMm!! / 1000.0 - y0) / (y1 - y0)).toFloat())
                    hypot(px - o.x, py - o.y)
                }
                onSelection(if (dist != null && dist < 28.dp.toPx()) plus.id else null)
            }
        },
    ) {
        val g = 56.dp.toPx(); val b = 36.dp.toPx(); val haut = 8.dp.toPx()
        val w = size.width - g - 8.dp.toPx(); val h = size.height - b - haut
        fun px(x: Double) = g + w * ((x - x0) / (x1 - x0)).toFloat()
        fun py(y: Double) = haut + h * (1f - ((y - y0) / (y1 - y0)).toFloat())
        gx.forEach { x ->
            drawLine(couleurAxe.copy(alpha = 0.3f), Offset(px(x), haut), Offset(px(x), haut + h), 1f)
            val t = mesureur.measure(Longueurs.texte(Math.round(x * 1000).toInt(), 2), styleTexte)
            drawText(t, topLeft = Offset(px(x) - t.size.width / 2, haut + h + 4.dp.toPx()))
        }
        gy.forEach { y ->
            drawLine(couleurAxe.copy(alpha = 0.3f), Offset(g, py(y)), Offset(g + w, py(y)), 1f)
            val t = mesureur.measure(Longueurs.texte(Math.round(y * 1000).toInt(), 2), styleTexte)
            drawText(t, topLeft = Offset(g - t.size.width - 4.dp.toPx(), py(y) - t.size.height / 2))
        }
        drawLine(couleurAxe, Offset(g, haut), Offset(g, haut + h), 2f)
        drawLine(couleurAxe, Offset(g, haut + h), Offset(g + w, haut + h), 2f)
        val tx = mesureur.measure("Cote station $station (m)", styleTexte)
        drawText(tx, topLeft = Offset(g + w / 2 - tx.size.width / 2, size.height - tx.size.height))
        reg?.let { r ->
            drawLine(
                couleurReg, Offset(px(x0), py(r.y(x0))), Offset(px(x1), py(r.y(x1))), 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
            )
        }
        clipRect(g - 12f, haut - 12f, g + w + 12f, haut + h + 12f) {
            points.forEach { v ->
                val c = Offset(px(v.coteStationMm!! / 1000.0), py(v.altitudeSiteMm!! / 1000.0))
                val coul = CouleursHydro.tendance(v.tendance)
                if (v.exemple) drawCircle(coul, 5.dp.toPx(), c, style = Stroke(2.dp.toPx())) else drawCircle(coul, 5.dp.toPx(), c)
                if (v.id == selection) drawCircle(Color.Black, 9.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            }
        }
    }
    Text("Altitude au site (m) en ordonnée", style = MaterialTheme.typography.labelSmall)
}

