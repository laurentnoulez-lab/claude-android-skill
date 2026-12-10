package be.kauffmanhydro.ui.accueil

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Tendance
import be.kauffmanhydro.data.BilanCollecte
import be.kauffmanhydro.data.Situation
import be.kauffmanhydro.travail.Planification
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.Pastille
import be.kauffmanhydro.ui.commun.maintenantRafraichi
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class EtatAccueil(
    val situation: Situation? = null,
    val derniereCollecte: Long? = null,
    val collecteEnCours: Boolean = false,
    val curseurs: Map<String, Long> = emptyMap(),
    val anomaliesOuvertes: Int = 0,
    val dernierBilan: BilanCollecte? = null,
    val notificationsActivees: Boolean = true,
)

class AccueilVM(private val c: Conteneur) : ViewModel() {
    val etat: StateFlow<EtatAccueil> = combine(
        c.mesures.situation(),
        c.stations.derniereCollecteReussie,
        combine(c.collecteManuelle, Planification.enCours(c.app)) { a, b -> a || b },
        c.reglages.etat.map { it.curseurs },
        combine(c.stations.nombreAnomaliesOuvertes, c.dernierBilan, c.reglages.reglages) { n, b, r -> Triple(n, b, r.notifications) },
    ) { s, d, enCours, cur, autres ->
        EtatAccueil(s, d, enCours, cur, autres.first, autres.second, autres.third)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EtatAccueil())

    val horloge: () -> Long = c.horloge
    fun collecter() = c.collecterMaintenant()
    fun notificationsAutorisees() = c.notificateur.autorisees()
}

@Composable
fun RouteAccueil(onNouvelleMesure: () -> Unit, onStations: () -> Unit, onBatterie: () -> Unit, onZeros: () -> Unit) {
    val vm = vueModele { AccueilVM(it) }
    val etat by vm.etat.collectAsStateWithLifecycle()
    var rafraichir by remember { mutableIntStateOf(0) }
    val permissionNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { rafraichir++ }
    val context = LocalContext.current
    EcranAccueil(
        etat = etat,
        maintenant = maintenantRafraichi(vm.horloge),
        notificationsBloquees = remember(rafraichir, etat.notificationsActivees) { etat.notificationsActivees && !vm.notificationsAutorisees() },
        batterieOptimisee = remember(rafraichir) { batterieOptimisee(context) },
        onCollecter = vm::collecter,
        onNouvelleMesure = onNouvelleMesure,
        onStations = onStations,
        onBatterie = onBatterie,
        onZeros = onZeros,
        onAutoriserNotifications = {
            if (Build.VERSION.SDK_INT >= 33) permissionNotif.launch(Manifest.permission.POST_NOTIFICATIONS) else onBatterie()
        },
    )
}

fun batterieOptimisee(context: Context): Boolean =
    !(context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

@Composable
fun EcranAccueil(
    etat: EtatAccueil,
    maintenant: Long,
    notificationsBloquees: Boolean,
    batterieOptimisee: Boolean,
    onCollecter: () -> Unit,
    onNouvelleMesure: () -> Unit,
    onStations: () -> Unit,
    onBatterie: () -> Unit,
    onZeros: () -> Unit,
    onAutoriserNotifications: () -> Unit,
) {
    val s = etat.situation
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (s?.niveau == null) {
            CarteSection("Bienvenue") {
                Text("Aucune donnée de station pour l'instant. La première collecte télécharge les 7 derniers jours, puis l'historique est rattrapé en arrière-plan.")
                Button(onClick = onCollecter, enabled = !etat.collecteEnCours) { Text(if (etat.collecteEnCours) "Collecte en cours…" else "Collecter maintenant") }
            }
        } else {
            CarteNiveau(s, maintenant)
            CarteDecision(s, onNouvelleMesure)
            CarteSection("Évolution sur 48 h") {
                Courbe48h(s, Modifier.fillMaxWidth().height(150.dp))
                Text("Bande verte : fenêtre de ± ${Longueurs.texte(s.reglages.largeurFenetreMm / 2, 2)} m autour de la cote actuelle.", style = MaterialTheme.typography.bodySmall)
            }
            CarteAval(s)
        }
        if (s?.zeroPrincipalAConfirmer == true) {
            CarteSection("Zéro de la station à confirmer", couleur = CouleursHydro.alerte.copy(alpha = 0.15f)) {
                Text("Le zéro d'échelle de la station ${s.reglages.stationPrincipale} est celui publié par le SPW ; son rattachement au DNG reste à confirmer. Les cotes sont calculées avec cette valeur.")
                TextButton(onClick = onZeros) { Text("Voir les zéros") }
            }
        }
        if (notificationsBloquees) {
            CarteSection("Notifications désactivées", couleur = CouleursHydro.aMesurer.copy(alpha = 0.12f)) {
                Text("Autorisez les notifications pour être prévenu quand le niveau n'a encore aucune mesure.")
                TextButton(onClick = onAutoriserNotifications) { Text("Autoriser") }
            }
        }
        if (batterieOptimisee) {
            CarteSection("Collecte en arrière-plan", couleur = CouleursHydro.alerte.copy(alpha = 0.12f)) {
                Text("L'optimisation de batterie d'Android peut retarder la collecte toutes les 15 minutes.")
                TextButton(onClick = onBatterie) { Text("Réglages de batterie conseillés") }
            }
        }
        CarteCollecte(etat, maintenant, onCollecter, onStations)
    }
}

@Composable
private fun CarteNiveau(s: Situation, maintenant: Long) {
    val n = s.niveau ?: return
    val st = s.principale
    CarteSection("${st?.code ?: s.reglages.stationPrincipale} ${st?.nom ?: ""}${st?.riviere?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                n.coteMm?.let { "${Longueurs.texte(it, 2)} m" } ?: "H ${Longueurs.texte(n.hauteurMm, 2)} m",
                fontSize = 36.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            s.tendance?.let { t ->
                Column(horizontalAlignment = Alignment.End) {
                    Text(t.tendance.symbole, fontSize = 28.sp, color = CouleursHydro.tendance(t.tendance))
                    Text(
                        t.tendance.libelle + (t.variationMmParHeure?.let { " (%+.1f cm/h)".format(java.util.Locale.FRANCE, it / 10.0) } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        LigneInfo("Hauteur à l'échelle", "${Longueurs.texte(n.hauteurMm, 3)} m")
        val age = maintenant - n.t
        LigneInfo(
            "Valeur de", "${Temps.dateHeure(n.t)} (il y a ${Temps.duree(age.coerceAtLeast(0))})",
            couleur = if (age > s.reglages.donneeAncienneMin * Temps.MINUTE) CouleursHydro.aMesurer else Color.Unspecified,
        )
        if ((n.qualite ?: 0) >= 200) Text("Donnée brute, non encore validée par le SPW.", style = MaterialTheme.typography.bodySmall)
        if (n.coteMm == null) Text("Aucun zéro de station valable : saisissez-le dans « Zéros ».", color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun CarteDecision(s: Situation, onNouvelleMesure: () -> Unit) {
    val f = s.fenetre ?: return
    val couleur = when {
        s.mesureRecenteEnAttente -> CouleursHydro.stable
        f.mesureDisponible -> CouleursHydro.disponible
        else -> CouleursHydro.aMesurer
    }
    CarteSection(null, couleur = couleur.copy(alpha = 0.15f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(f.message, style = MaterialTheme.typography.titleLarge, color = couleur, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
            if (s.donneeAncienne) Pastille("Donnée ancienne", CouleursHydro.alerte)
        }
        LigneInfo("Fenêtre", "${Longueurs.texte(f.basseMm, 3)} – ${Longueurs.texte(f.hauteMm, 3)} m")
        LigneInfo("Mesures dans la fenêtre", "${f.nbMesures}")
        if (s.mesuresEnAttente > 0) {
            Text(
                "${s.mesuresEnAttente} mesure(s) en attente des données de la station (complétées à la prochaine collecte)." +
                    if (s.mesureRecenteEnAttente) " Une mesure récente est en attente : pas de notification." else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Button(onClick = onNouvelleMesure, modifier = Modifier.fillMaxWidth()) { Text("Nouvelle mesure") }
    }
}

@Composable
private fun CarteAval(s: Situation) {
    val a = s.niveauAval
    val st = s.aval
    CarteSection("Aval : ${st?.code ?: s.reglages.stationAval} ${st?.nom ?: ""}") {
        if (a == null && s.debitAval == null) {
            Text("Pas encore de données.")
        } else {
            a?.let {
                LigneInfo("Cote", it.coteMm?.let { c -> "${Longueurs.texte(c, 2)} m" } ?: "—")
                LigneInfo("Hauteur", "${Longueurs.texte(it.hauteurMm, 3)} m")
            }
            LigneInfo("Débit", Longueurs.texteDebit(s.debitAval))
            LigneInfo("Valeur de", (a?.t ?: s.tDebitAval)?.let { Temps.dateHeure(it) } ?: "—")
        }
    }
}

@Composable
private fun CarteCollecte(etat: EtatAccueil, maintenant: Long, onCollecter: () -> Unit, onStations: () -> Unit) {
    CarteSection("Collecte SPW") {
        LigneInfo(
            "Dernière collecte réussie",
            etat.derniereCollecte?.let { "${Temps.dateHeure(it)} (il y a ${Temps.duree((maintenant - it).coerceAtLeast(0))})" } ?: "aucune",
        )
        etat.dernierBilan?.takeIf { !it.succes }?.let { Text("Dernière tentative : ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (etat.curseurs.isNotEmpty()) {
            Text(
                "Rattrapage de l'historique en cours : " + etat.curseurs.entries.joinToString(" ; ") { "${it.key} atteint le ${Temps.date(it.value)}" },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCollecter, enabled = !etat.collecteEnCours) { Text("Collecter maintenant") }
            if (etat.collecteEnCours) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        TextButton(onClick = onStations) {
            Text(if (etat.anomaliesOuvertes > 0) "Stations, collectes et ${etat.anomaliesOuvertes} anomalie(s) à examiner" else "Stations, collectes et anomalies")
        }
        Text("Sources des données : SPW – hydrometrie.wallonie.be", style = MaterialTheme.typography.labelSmall)
    }
}

/** Courbe 48 h de la cote avec la bande de la fenêtre actuelle. */
@Composable
fun Courbe48h(s: Situation, modifier: Modifier = Modifier) {
    val pts = s.courbe
    val couleurLigne = MaterialTheme.colorScheme.primary
    val couleurAxe = MaterialTheme.colorScheme.outline
    val bande = s.fenetre
    Canvas(modifier) {
        if (pts.size < 2) return@Canvas
        val t0 = s.maintenant - 48 * Temps.HEURE
        var min = pts.minOf { it.second }.toDouble()
        var max = pts.maxOf { it.second }.toDouble()
        bande?.let { min = minOf(min, it.basseMm); max = maxOf(max, it.hauteMm) }
        if (max - min < 50) { val m = (max + min) / 2; min = m - 25; max = m + 25 }
        fun x(t: Long) = size.width * ((t - t0).toFloat() / (48 * Temps.HEURE))
        fun y(v: Double) = size.height * (1f - ((v - min) / (max - min)).toFloat())
        bande?.let { drawRect(CouleursHydro.disponible.copy(alpha = 0.18f), Offset(0f, y(it.hauteMm)), androidx.compose.ui.geometry.Size(size.width, y(it.basseMm) - y(it.hauteMm))) }
        drawLine(couleurAxe, Offset(x(s.maintenant - 24 * Temps.HEURE), 0f), Offset(x(s.maintenant - 24 * Temps.HEURE), size.height), 1f)
        val p = Path()
        var prec: Long? = null
        pts.filter { it.first >= t0 }.forEach { (t, v) ->
            if (prec == null || t - prec!! > 2 * Temps.HEURE) p.moveTo(x(t), y(v.toDouble())) else p.lineTo(x(t), y(v.toDouble()))
            prec = t
        }
        drawPath(p, couleurLigne, style = Stroke(width = 2.dp.toPx()))
    }
    Row(Modifier.fillMaxWidth()) {
        Text("−48 h", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text("−24 h", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        Text(
            pts.minOfOrNull { it.second }?.let { "min ${Longueurs.texte(it, 2)} · max ${Longueurs.texte(pts.maxOf { p -> p.second }, 2)} m" } ?: "",
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

fun texteTendance(t: Tendance, variationMmH: Double?): String =
    t.symbole + " " + t.libelle + (variationMmH?.let { " (%+.1f cm/h)".format(java.util.Locale.FRANCE, it / 10.0) } ?: "")
