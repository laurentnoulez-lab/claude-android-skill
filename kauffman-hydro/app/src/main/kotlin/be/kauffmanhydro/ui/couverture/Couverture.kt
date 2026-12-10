package be.kauffmanhydro.ui.couverture

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import be.kauffmanhydro.core.Fenetre
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Tranche
import be.kauffmanhydro.data.ResultatCouverture
import be.kauffmanhydro.ui.commun.Pastille
import be.kauffmanhydro.ui.commun.pourcent
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class EtatCouverture(
    val chargement: Boolean = true,
    val resultat: ResultatCouverture? = null,
    val trancheCourante: Long? = null,
    val largeurMm: Int = 100,
    val seuilRarePct: Double = 1.0,
    val erreur: String? = null,
)

class CouvertureVM(private val c: Conteneur) : ViewModel() {
    private val _etat = MutableStateFlow(EtatCouverture())
    val etat: StateFlow<EtatCouverture> = _etat.asStateFlow()

    init { charger() }

    fun charger() {
        _etat.value = _etat.value.copy(chargement = true, erreur = null)
        viewModelScope.launch {
            runCatching {
                val r = c.reglages.actuels()
                val res = c.mesures.couverture()
                val cote = c.mesures.situationActuelle().niveau?.coteMm
                EtatCouverture(false, res, cote?.let { Fenetre.tranche(it, r.largeurFenetreMm) }, r.largeurFenetreMm, r.seuilRarePct)
            }.onSuccess { _etat.value = it }.onFailure { _etat.value = _etat.value.copy(chargement = false, erreur = it.message) }
        }
    }
}

@Composable
fun RouteCouverture() {
    val vm = vueModele { CouvertureVM(it) }
    val e by vm.etat.collectAsStateWithLifecycle()
    var filtre by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Temps passé par la station dans chaque tranche de ${Longueurs.texte(e.largeurMm, 2)} m et mesures de terrain correspondantes.", style = MaterialTheme.typography.bodySmall)
            e.resultat?.let { r ->
                Text(
                    "Données station : " + (r.debut?.let { "du ${Temps.date(it)} au ${r.fin?.let { f -> Temps.date(f) }}" } ?: "aucune") +
                        " · tranches rares (hautes eaux) : < ${e.seuilRarePct.toString().replace('.', ',')} % du temps",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                FilterChip(filtre == 0, { filtre = 0 }, label = { Text("Toutes") })
                FilterChip(filtre == 1, { filtre = 1 }, label = { Text("Sans mesure") })
                FilterChip(filtre == 2, { filtre = 2 }, label = { Text("Hautes eaux") })
                TextButton(onClick = vm::charger) { Text("Actualiser") }
            }
        }
        when {
            e.chargement -> CircularProgressIndicator(Modifier.padding(24.dp))
            e.erreur != null -> Text(e.erreur!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
            e.resultat?.tranches.isNullOrEmpty() -> Text("Pas encore de données.", Modifier.padding(12.dp))
            else -> {
                val toutes = e.resultat!!.tranches
                val max = toutes.maxOf { it.pourcentTemps }.coerceAtLeast(0.0001)
                val liste = when (filtre) {
                    1 -> toutes.filter { it.nbMesures == 0 && it.dureeObserveeS > 0 }
                    2 -> toutes.filter { it.rare }
                    else -> toutes
                }
                val sans = toutes.count { it.nbMesures == 0 && it.dureeObserveeS > 0 }
                Text("${toutes.size} tranches · $sans sans mesure · ${toutes.sumOf { it.nbMesures }} mesure(s)", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium)
                LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(liste, key = { it.index }) { t -> LigneTranche(t, max, t.index == e.trancheCourante) }
                }
            }
        }
    }
}

@Composable
private fun LigneTranche(t: Tranche, max: Double, courante: Boolean) {
    val fond = when {
        t.rare -> CouleursHydro.montee.copy(alpha = 0.10f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    }
    Row(
        Modifier.fillMaxWidth()
            .background(fond, RoundedCornerShape(6.dp))
            .then(if (courante) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp)) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("${Longueurs.texte(t.basseMm, 2)} – ${Longueurs.texte(t.hauteMm, 2)}", Modifier.width(118.dp), style = MaterialTheme.typography.bodySmall, fontWeight = if (courante) FontWeight.Bold else null)
        Box(Modifier.weight(1f).height(14.dp)) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth((t.pourcentTemps / max).toFloat().coerceIn(0.01f, 1f))
                    .background(if (t.rare) CouleursHydro.montee else CouleursHydro.descente, RoundedCornerShape(3.dp)),
            )
        }
        Text(pourcent(t.pourcentTemps), Modifier.width(64.dp), style = MaterialTheme.typography.labelSmall)
        if (t.nbMesures > 0) Pastille("${t.nbMesures}", CouleursHydro.disponible) else if (t.dureeObserveeS > 0) Pastille("0", CouleursHydro.aMesurer) else Text("–")
    }
}
