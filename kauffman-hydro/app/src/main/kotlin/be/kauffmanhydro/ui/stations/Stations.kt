package be.kauffmanhydro.ui.stations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.TypeAnomalie
import be.kauffmanhydro.data.TypeCollecte
import be.kauffmanhydro.data.db.AnomalieEntite
import be.kauffmanhydro.data.db.CollecteEntite
import be.kauffmanhydro.data.db.RoleStation
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StatutAnomalie
import be.kauffmanhydro.travail.Planification
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.Pastille
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EtatStations(
    val stations: List<StationEntite>,
    val collectes: List<CollecteEntite>,
    val anomalies: List<AnomalieEntite>,
    val curseurs: Map<String, Long>,
    val enCours: Boolean,
)

class StationsVM(private val c: Conteneur) : ViewModel() {
    val etat = combine(
        c.stations.stations, c.stations.collectesRecentes, c.stations.anomaliesRecentes, c.reglages.etat,
        combine(c.collecteManuelle, Planification.enCours(c.app)) { a, b -> a || b },
    ) { s, col, an, e, enCours -> EtatStations(s, col, an, e.curseurs, enCours) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun collecter() = c.collecterMaintenant()
    fun relire() = c.collecterMaintenant(TypeCollecte.RELECTURE)
    fun rattrapage() = Planification.rattrapage(c.app, enchainer = false)
    fun acquitter(id: Long) = viewModelScope.launch { c.stations.acquitter(id) }
    fun toutAcquitter() = viewModelScope.launch { c.stations.toutAcquitter() }
}

@Composable
fun RouteStations() {
    val vm = vueModele { StationsVM(it) }
    val e by vm.etat.collectAsStateWithLifecycle()
    val etat = e ?: return
    var toutes by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        etat.stations.filter { it.role != RoleStation.INACTIVE }.forEach { s ->
            CarteSection("${s.code} ${s.nom}") {
                LigneInfo("Rôle", if (s.role == RoleStation.PRINCIPALE) "Station principale" else "Station aval")
                if (s.riviere.isNotBlank()) LigneInfo("Cours d'eau", s.riviere)
                LigneInfo("Série hauteur (ts_id)", s.tsHauteur ?: "—")
                LigneInfo("Série débit (ts_id)", s.tsDebit ?: "—")
                LigneInfo("Zéro publié (SPW)", s.zeroPublieMm?.let { "${Longueurs.texte(it, 3)} m" + (s.zeroPublieDepuis?.let { d -> " depuis le ${Temps.date(d)}" } ?: "") } ?: "—")
                s.debutHauteur?.let { LigneInfo("Série publiée depuis", Temps.date(it)) }
                LigneInfo("Mise à jour", Temps.dateHeure(s.majLe))
            }
        }
        CarteSection("Collecte") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::collecter, enabled = !etat.enCours) { Text("Collecter") }
                OutlinedButton(onClick = vm::relire, enabled = !etat.enCours) { Text("Relire 7 jours") }
            }
            if (etat.curseurs.isNotEmpty()) {
                Text("Rattrapage de l'historique : " + etat.curseurs.entries.joinToString(" ; ") { "${it.key} jusqu'au ${Temps.date(it.value)}" }, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = vm::rattrapage) { Text("Relancer le rattrapage") }
            }
            etat.collectes.take(30).forEach { k ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pastille(if (k.succes) "OK" else "Échec", if (k.succes) CouleursHydro.disponible else CouleursHydro.montee)
                    Text(
                        "${Temps.jourHeure(k.debut)} · ${runCatching { TypeCollecte.valueOf(k.type).libelle }.getOrDefault(k.type)} · ${k.message}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        CarteSection("Anomalies (les valeurs ne sont jamais corrigées)") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!toutes, { toutes = false }, label = { Text("À examiner") })
                FilterChip(toutes, { toutes = true }, label = { Text("Toutes") })
                TextButton(onClick = vm::toutAcquitter) { Text("Tout marquer vu") }
            }
            val liste = etat.anomalies.filter { toutes || it.statut == StatutAnomalie.OUVERTE }
            if (liste.isEmpty()) Text("Aucune anomalie.")
            liste.take(150).forEach { a ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (runCatching { TypeAnomalie.valueOf(a.type).libelle }.getOrDefault(a.type)) + (a.serie?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                        )
                        if (a.statut == StatutAnomalie.OUVERTE) TextButton(onClick = { vm.acquitter(a.id) }) { Text("Vu") }
                    }
                    Text(
                        (if (a.debut == a.fin) Temps.dateHeure(a.debut) else "${Temps.dateHeure(a.debut)} → ${Temps.dateHeure(a.fin)}") + " — ${a.detail}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        Text("Sources des données : SPW – hydrometrie.wallonie.be (service KiWIS).", style = MaterialTheme.typography.labelSmall)
    }
}
