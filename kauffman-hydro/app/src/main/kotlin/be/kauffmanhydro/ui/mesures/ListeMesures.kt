package be.kauffmanhydro.ui.mesures

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.StatutAssociation
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.MesureVue
import be.kauffmanhydro.ui.accueil.texteTendance
import be.kauffmanhydro.ui.commun.BadgeExemple
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.DialogueConfirmation
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.Pastille
import be.kauffmanhydro.ui.commun.chargerMiniature
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class MesuresVM(private val c: Conteneur) : ViewModel() {
    val vues: StateFlow<List<MesureVue>?> = c.mesures.vues.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val stations = combine(c.reglages.reglages, c.stations.stations) { r, s -> r to s }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val dossierPhotos: File get() = c.mesures.dossierPhotos

    fun supprimer(id: String, apres: () -> Unit) = viewModelScope.launch { c.mesures.supprimer(id); apres() }
    fun recalculer(id: String) = viewModelScope.launch {
        c.mesures.mesure(id)?.let { c.mesures.recalculer(it, c.reglages.actuels()) }
    }
}

@Composable
fun RouteListeMesures(onOuvrir: (String) -> Unit) {
    val vm = vueModele { MesuresVM(it) }
    val vues by vm.vues.collectAsStateWithLifecycle()
    var exemples by rememberSaveable { mutableStateOf(true) }
    val liste = vues ?: return
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val reelles = liste.count { !it.exemple }
            Text("$reelles mesure(s)" + if (liste.size > reelles) " + ${liste.size - reelles} exemple(s)" else "", Modifier.weight(1f))
            if (liste.any { it.exemple }) FilterChip(exemples, { exemples = !exemples }, label = { Text("Exemples") })
        }
        if (liste.isEmpty()) {
            Text("Aucune mesure. Utilisez « Nouvelle mesure ».", Modifier.padding(16.dp))
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(liste.filter { exemples || !it.exemple }, key = { it.id }) { v -> ElementMesure(v) { onOuvrir(v.id) } }
        }
    }
}

@Composable
private fun ElementMesure(v: MesureVue, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(Temps.dateHeure(v.instant), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (v.exemple) BadgeExemple()
                PastilleStatut(v)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(v.altitudeSiteMm?.let { "${Longueurs.texte(it, 2)} m" } ?: "—", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(v.tendance.symbole, fontSize = 22.sp, color = CouleursHydro.tendance(v.tendance))
            }
            Text(
                "Station : " + (v.coteStationMm?.let { "${Longueurs.texte(it, 2)} m" } ?: "en attente") +
                    " · ${v.mode.libelle}" + if (v.association?.avertissementEcart == true) " · ⚠ interpolation sur ${Temps.duree(v.association.ecartMs ?: 0)}" else "",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun PastilleStatut(v: MesureVue) {
    when (v.statut) {
        StatutAssociation.COMPLETE -> Pastille("Validée", CouleursHydro.disponible)
        StatutAssociation.PROVISOIRE -> Pastille("Provisoire", CouleursHydro.alerte)
        StatutAssociation.HORS_HISTORIQUE -> Pastille("Hors historique", CouleursHydro.stable)
        else -> Pastille("En attente", CouleursHydro.stable)
    }
}

@Composable
fun RouteDetailMesure(id: String, onModifier: () -> Unit, onSupprimee: () -> Unit) {
    val vm = vueModele { MesuresVM(it) }
    val vues by vm.vues.collectAsStateWithLifecycle()
    val st by vm.stations.collectAsStateWithLifecycle()
    val v = vues?.firstOrNull { it.id == id } ?: return
    var confirmer by remember { mutableStateOf(false) }
    val r = st?.first
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CarteSection("Mesure du ${Temps.dateHeure(v.instant)}") {
            if (v.exemple) BadgeExemple()
            Text(v.altitudeSiteMm?.let { "${Longueurs.texte(it, 2)} m" } ?: "—", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            LigneInfo("Mode", v.mode.libelle)
            if (v.mode == ModeMesure.RELATIF) {
                LigneInfo("Lecture brute", Longueurs.texteM(v.mesure.lectureMm, 2))
                LigneInfo(
                    "Zéro de la règle",
                    v.versionRegle?.let { "${v.libelleVersion} = ${Longueurs.texte(it.valeurMm, 3)} m" + if (it.valeurMm != it.valeurOrigineMm) " (corrigé, origine ${Longueurs.texte(it.valeurOrigineMm, 3)} m)" else "" } ?: "—",
                )
            } else {
                LigneInfo("Altitude saisie", Longueurs.texteM(v.mesure.altitudeSaisieMm, 2))
            }
            LigneInfo("Instant (UTC)", Temps.isoUtc(v.instant))
            v.mesure.precisionMm?.let { LigneInfo("Précision", "± ${Longueurs.texte(it, 3)} m") }
            if (v.mesure.operateur.isNotBlank()) LigneInfo("Opérateur", v.mesure.operateur)
            if (v.mesure.remarque.isNotBlank()) LigneInfo("Remarque", v.mesure.remarque)
            if (v.mesure.latitude != null && v.mesure.longitude != null) {
                LigneInfo("Position", "%.6f, %.6f".format(java.util.Locale.ROOT, v.mesure.latitude, v.mesure.longitude) + (v.mesure.precisionPositionM?.let { " (± %.0f m)".format(it) } ?: ""))
            }
            LigneInfo("Encodée le", Temps.dateHeure(v.mesure.encodeeLe) + if (v.mesure.modifieeLe != v.mesure.encodeeLe) " · modifiée le ${Temps.dateHeure(v.mesure.modifieeLe)}" else "")
        }
        v.mesure.photo?.let { nom ->
            val bmp = remember(nom) { chargerMiniature(File(vm.dossierPhotos, nom), 1200) }
            bmp?.let { Image(it.asImageBitmap(), "Photo", Modifier.fillMaxWidth().heightIn(max = 320.dp), contentScale = ContentScale.Fit) }
        }
        val a = v.association
        CarteSection("Station ${r?.stationPrincipale ?: ""} au même instant") {
            Row { PastilleStatut(v) }
            if (a == null || a.hauteurMm == null) {
                Text(
                    when (v.statut) {
                        StatutAssociation.HORS_HISTORIQUE -> "Aucune donnée de station avant cet instant dans l'historique collecté."
                        else -> "Données de la station pas encore publiées : l'association sera complétée automatiquement."
                    },
                )
            } else {
                LigneInfo("Cote interpolée", Longueurs.texteM(v.coteStationMm, 3))
                LigneInfo("Hauteur interpolée", Longueurs.texteM(a.hauteurMm, 3))
                LigneInfo("Zéro de la station", v.zeroStation?.let { "${Longueurs.texte(it.valeurMm, 3)} m" } ?: "—")
                LigneInfo(
                    "Valeurs encadrantes",
                    if (a.tAvant == a.tApres) "valeur exacte à ${a.tAvant?.let { Temps.heure(it) }}" else "${a.tAvant?.let { Temps.dateHeure(it) }} → ${a.tApres?.let { Temps.heure(it) }}",
                )
                if (a.avertissementEcart) Text("⚠ Écart de ${Temps.duree(a.ecartMs ?: 0)} entre les valeurs encadrantes (seuil ${r?.seuilEcartMin ?: 20} min).", color = CouleursHydro.alerte)
                LigneInfo("Tendance (heure précédente)", texteTendance(v.tendance, a.variationMmH))
                if (!a.valide) Text("Calculée avec des données brutes non validées : recalcul automatique lors de la relecture.", style = MaterialTheme.typography.bodySmall)
            }
            Text("Aval ${r?.stationAval ?: ""}", style = MaterialTheme.typography.titleSmall)
            LigneInfo("Cote", Longueurs.texteM(v.coteAvalMm, 3))
            LigneInfo("Hauteur", Longueurs.texteM(a?.hauteurAvalMm, 3))
            LigneInfo("Débit", Longueurs.texteDebit(a?.debitAval))
            a?.let { Text("Calculée le ${Temps.dateHeure(it.calculeeLe)}", style = MaterialTheme.typography.labelSmall) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onModifier) { Text("Modifier") }
            OutlinedButton(onClick = { vm.recalculer(id) }) { Text("Recalculer") }
            TextButton(onClick = { confirmer = true }) { Text("Supprimer", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirmer) {
        DialogueConfirmation(
            "Supprimer la mesure ?", "La mesure du ${Temps.dateHeure(v.instant)} et sa photo seront supprimées. L'opération est tracée dans le journal.",
            "Supprimer", { confirmer = false; vm.supprimer(id, onSupprimee) }, { confirmer = false }, destructif = true,
        )
    }
}
