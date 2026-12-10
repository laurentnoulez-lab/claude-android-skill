package be.kauffmanhydro.ui.zeros

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import be.kauffmanhydro.core.Zeros
import be.kauffmanhydro.data.CibleZero
import be.kauffmanhydro.data.DepotMesures
import be.kauffmanhydro.data.PrevisionNouveauZero
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StationZeroEntite
import be.kauffmanhydro.data.db.StatutZeroStation
import be.kauffmanhydro.data.db.ZeroCorrectionEntite
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.ChampMetres
import be.kauffmanhydro.ui.commun.ChoixDateHeure
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.Pastille
import be.kauffmanhydro.ui.commun.lireChamp
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

/** Version affichable (règle ou station). */
data class VersionAffichee(
    val id: Long,
    val libelle: String,
    val valeurMm: Int,
    val valeurOrigineMm: Int,
    val valideDepuis: Long,
    val motif: String,
    val remarque: String,
    val statut: String?,
    val nbMesures: Int,
)

data class EtatZeros(
    val reglages: Reglages,
    val stations: List<StationEntite>,
    val regle: List<VersionAffichee>,
    val parStation: Map<String, List<VersionAffichee>>,
    val corrections: List<ZeroCorrectionEntite>,
    val conflits: List<Zeros.Conflit>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ZerosVM(private val c: Conteneur) : ViewModel() {
    val message = MutableStateFlow<String?>(null)

    val etat: StateFlow<EtatZeros?> = combine(
        c.reglages.reglages, c.stations.stations, c.zeros.regle, c.zeros.stations,
        combine(c.zeros.corrections, c.mesures.vues) { a, b -> a to b },
    ) { r, st, rz, sz, cv -> Donnees(r, st, rz, sz, cv.first) }
        .mapLatest { d ->
            val nbR = c.zeros.nbMesuresParVersion(CibleZero.Regle)
            val libR = DepotMesures.libellesVersions(d.rz.map { it.id to it.valideDepuis })
            val codes = listOf(d.r.stationPrincipale, d.r.stationAval)
            EtatZeros(
                reglages = d.r,
                stations = d.st,
                regle = d.rz.sortedByDescending { it.valideDepuis }.map { it.affichee(libR[it.id] ?: "?", nbR[it.id] ?: 0) },
                parStation = codes.associateWith { code ->
                    val l = d.sz.filter { it.station == code }
                    val lib = DepotMesures.libellesVersions(l.map { it.id to it.valideDepuis })
                    val nb = c.zeros.nbMesuresParVersion(CibleZero.Station(code))
                    l.sortedByDescending { it.valideDepuis }.map { it.affichee(lib[it.id] ?: "?", nb[it.id] ?: 0) }
                },
                corrections = d.corr.sortedByDescending { it.corrigeeLe },
                conflits = c.zeros.conflitsRegle(),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private data class Donnees(val r: Reglages, val st: List<StationEntite>, val rz: List<RegleZeroEntite>, val sz: List<StationZeroEntite>, val corr: List<ZeroCorrectionEntite>)

    private fun RegleZeroEntite.affichee(lib: String, nb: Int) = VersionAffichee(id, lib, valeurMm, valeurOrigineMm, valideDepuis, motif, remarque, null, nb)
    private fun StationZeroEntite.affichee(lib: String, nb: Int) = VersionAffichee(id, lib, valeurMm, valeurOrigineMm, valideDepuis, source, remarque, statut, nb)

    suspend fun prevoir(cible: CibleZero, instant: Long): PrevisionNouveauZero = c.zeros.preparerNouveau(cible, instant)
    suspend fun plan(cible: CibleZero, versionId: Long, mm: Int): Result<Zeros.PlanCorrection> = runCatching { c.zeros.planCorrection(cible, versionId, mm) }

    fun maintenant(): Long = c.horloge()

    fun creer(
        cible: CibleZero, mm: Int, instant: Long, motif: String, remarque: String, rattacher: Boolean, confirme: Boolean,
        ok: () -> Unit, erreur: (String) -> Unit,
    ) = viewModelScope.launch {
        runCatching { c.zeros.creer(cible, mm, instant, motif, remarque, rattacher, confirme) }
            .onSuccess { message.value = "Nouvelle version enregistrée."; ok() }
            .onFailure { erreur(it.message ?: "Erreur") }
    }

    fun corriger(cible: CibleZero, plan: Zeros.PlanCorrection, motif: String, ok: () -> Unit) = viewModelScope.launch {
        runCatching { c.zeros.corriger(cible, plan, motif) }
            .onSuccess { message.value = "Correction appliquée : ${plan.impacts.size} mesure(s) recalculée(s)."; ok() }
            .onFailure { message.value = it.message }
    }

    fun confirmerStation(id: Long) = viewModelScope.launch { c.zeros.confirmerZeroStation(id, "Rattachement DNG confirmé par l'utilisateur.") }
    fun supprimerRegle(id: Long) = viewModelScope.launch { runCatching { c.zeros.supprimerVersionRegle(id) }.onFailure { message.value = it.message } }
    fun rattacher(mesureId: String, versionId: Long) = viewModelScope.launch { c.mesures.rattacher(mesureId, versionId) }
}

private sealed interface Dialogue {
    /** [depuis] : date de validité proposée (heure de la mesure en cours) ; [depuisMesure] : ouvert depuis le formulaire de mesure. */
    data class Nouveau(val cible: CibleZero, val depuis: Long? = null, val depuisMesure: Boolean = false) : Dialogue
    data class Corriger(val cible: CibleZero, val version: VersionAffichee) : Dialogue
}

@Composable
fun RouteZeros(nouveauRegle: Boolean = false, depuis: Long? = null, onCreeDepuisMesure: () -> Unit = {}) {
    val vm = vueModele { ZerosVM(it) }
    val etat by vm.etat.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var onglet by rememberSaveable { mutableStateOf(0) }
    val e = etat ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    var dialogue by remember { mutableStateOf<Dialogue?>(null) }
    var ouvertureFaite by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(nouveauRegle) {
        if (nouveauRegle && !ouvertureFaite) {
            ouvertureFaite = true
            dialogue = Dialogue.Nouveau(CibleZero.Regle, depuis, depuisMesure = true)
        }
    }
    val codes = listOf(e.reglages.stationPrincipale, e.reglages.stationAval)
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = onglet) {
            Tab(onglet == 0, { onglet = 0 }, text = { Text("Règle") })
            Tab(onglet == 1, { onglet = 1 }, text = { Text("Station ${codes[0]}") })
            Tab(onglet == 2, { onglet = 2 }, text = { Text("Aval ${codes[1]}") })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            val cible: CibleZero = if (onglet == 0) CibleZero.Regle else CibleZero.Station(codes[onglet - 1])
            val versions = if (onglet == 0) e.regle else e.parStation[codes[onglet - 1]].orEmpty()
            Text(
                if (onglet == 0) "Zéro de la règle graduée du site (altitude DNG du zéro). Mode relatif : altitude = zéro de la version liée + lecture."
                else "Zéro d'échelle de la station : cote = zéro + hauteur publiée par le SPW.",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = { dialogue = Dialogue.Nouveau(cible) }) {
                Text(if (onglet == 0 && versions.isEmpty()) "Créer le zéro de la règle" else "Nouveau zéro (nouvelle version)")
            }
            if (versions.isEmpty()) Text("Aucune version.")
            versions.forEachIndexed { i, v ->
                CarteVersion(
                    v, actuelle = i == 0, station = onglet != 0,
                    onCorriger = { dialogue = Dialogue.Corriger(cible, v) },
                    onConfirmer = { vm.confirmerStation(v.id) },
                    onSupprimer = if (onglet == 0 && v.nbMesures == 0) ({ vm.supprimerRegle(v.id) }) else null,
                )
            }
            if (onglet == 0 && e.conflits.isNotEmpty()) {
                CarteSection("Mesures liées à une autre version que celle valable à leur date", couleur = CouleursHydro.alerte.copy(alpha = 0.12f)) {
                    Text("Elles gardent leur version tant que vous ne décidez pas de les rattacher.", style = MaterialTheme.typography.bodySmall)
                    val lib = e.regle.associate { it.id to it.libelle }
                    e.conflits.forEach { cf ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${Temps.dateHeure(cf.instant)} : ${lib[cf.versionLiee]} (valable : ${cf.versionValide?.let { lib[it] } ?: "aucune"})", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            cf.versionValide?.let { vv -> TextButton(onClick = { vm.rattacher(cf.mesureId, vv) }) { Text("Rattacher") } }
                        }
                    }
                }
            }
            val corr = e.corrections.filter { it.cible == cible.code }
            if (corr.isNotEmpty()) {
                CarteSection("Historique des corrections") {
                    val lib = versions.associate { it.id to it.libelle }
                    corr.forEach { k ->
                        Text(
                            "${Temps.dateHeure(k.corrigeeLe)} · ${lib[k.versionId] ?: "?"} : ${Longueurs.texte(k.ancienneMm, 3)} → ${Longueurs.texte(k.nouvelleMm, 3)} m\nMotif : ${k.motif}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
    when (val d = dialogue) {
        is Dialogue.Nouveau -> DialogueNouveau(
            d.cible, vm, d.depuis, d.depuisMesure, premiere = (if (d.cible == CibleZero.Regle) e.regle else e.parStation[d.cible.code].orEmpty()).isEmpty(),
            onFermer = { dialogue = null },
            onCree = { dialogue = null; if (d.depuisMesure) onCreeDepuisMesure() },
        )
        is Dialogue.Corriger -> DialogueCorrection(d.cible, d.version, vm, onFermer = { dialogue = null })
        null -> {}
    }
}

@Composable
private fun CarteVersion(v: VersionAffichee, actuelle: Boolean, station: Boolean, onCorriger: () -> Unit, onConfirmer: () -> Unit, onSupprimer: (() -> Unit)?) {
    CarteSection(null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${v.libelle} · ${Longueurs.texte(v.valeurMm, 3)} m", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (actuelle) Pastille("Actuelle", MaterialTheme.colorScheme.primary)
            if (station) {
                if (v.statut == StatutZeroStation.CONFIRME) Pastille("Confirmé", CouleursHydro.disponible) else Pastille("À confirmer", CouleursHydro.alerte)
            }
        }
        LigneInfo("Valable depuis", Temps.dateHeure(v.valideDepuis))
        if (v.valeurOrigineMm != v.valeurMm) LigneInfo("Valeur d'origine", "${Longueurs.texte(v.valeurOrigineMm, 3)} m (corrigée)")
        LigneInfo(if (station) "Source" else "Motif", v.motif)
        if (v.remarque.isNotBlank()) LigneInfo("Remarque", v.remarque)
        LigneInfo("Mesures liées", "${v.nbMesures}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCorriger) { Text("Corriger") }
            if (station && v.statut != StatutZeroStation.CONFIRME) TextButton(onClick = onConfirmer) { Text("Marquer confirmé") }
            onSupprimer?.let { TextButton(onClick = it) { Text("Supprimer", color = MaterialTheme.colorScheme.error) } }
        }
    }
}

@Composable
private fun DialogueNouveau(
    cible: CibleZero, vm: ZerosVM, depuis: Long?, depuisMesure: Boolean, premiere: Boolean,
    onFermer: () -> Unit, onCree: () -> Unit,
) {
    val initial = remember { Temps.local(depuis ?: vm.maintenant()) }
    var valeur by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(initial.toLocalDate()) }
    var heure by remember { mutableStateOf(initial.toLocalTime().withSecond(0).withNano(0)) }
    var motif by remember { mutableStateOf("") }
    var erreurMotif by remember { mutableStateOf<String?>(null) }
    var erreurCreation by remember { mutableStateOf<String?>(null) }
    var remarque by remember { mutableStateOf("") }
    var rattacher by remember { mutableStateOf(false) }
    var confirme by remember { mutableStateOf(false) }
    var erreur by remember { mutableStateOf<String?>(null) }
    var prevision by remember { mutableStateOf<PrevisionNouveauZero?>(null) }
    val instant = Temps.versUtc(date, heure).ms
    LaunchedEffect(instant) { prevision = vm.prevoir(cible, instant) }
    AlertDialog(
        onDismissRequest = onFermer,
        title = { Text(if (cible == CibleZero.Regle) "Nouveau zéro de la règle" else "Nouveau zéro de la station ${cible.code}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (premiere) "Première version : indiquez la date de pose ou de nivellement. Une mesure antérieure à cette date ne pourra pas utiliser ce zéro."
                    else "Les mesures antérieures conservent leur version.",
                    style = MaterialTheme.typography.bodySmall,
                )
                ChampMetres(valeur, { valeur = it; erreur = null }, "Altitude du zéro (DNG)", aide = "au mm près, ex. 126,268", erreur = erreur)
                Text("Valable à partir du", style = MaterialTheme.typography.labelMedium)
                ChoixDateHeure(date, heure, { d, h -> date = d; heure = h })
                if (depuisMesure && depuis != null) Text("Pré-rempli avec l'heure de la mesure en cours.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    motif, { motif = it; erreurMotif = null },
                    label = { Text(if (cible == CibleZero.Regle) "Motif (obligatoire), ex. nivellement de la règle" else "Source (obligatoire), ex. fiche SPW") },
                    isError = erreurMotif != null,
                    supportingText = erreurMotif?.let { m -> { Text(m) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(remarque, { remarque = it }, label = { Text("Remarque") }, modifier = Modifier.fillMaxWidth())
                prevision?.erreur?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                erreurCreation?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                val n = prevision?.conflits?.size ?: 0
                if (n > 0) {
                    Text("$n mesure(s) déjà encodée(s) après cette date sont liées à une version antérieure.", color = CouleursHydro.alerte)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(rattacher, { rattacher = it })
                        Text("Les rattacher à cette nouvelle version", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (cible != CibleZero.Regle) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(confirme, { confirme = it })
                    Text("Rattachement DNG confirmé", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val (mm, err) = lireChamp(valeur, 3, true)
                erreur = err
                erreurMotif = if (motif.isBlank()) "Obligatoire : indiquez le motif ou la source de cette version." else null
                erreurCreation = null
                if (mm != null && erreurMotif == null) {
                    vm.creer(cible, mm, instant, motif, remarque, rattacher, confirme, ok = onCree, erreur = { erreurCreation = it })
                }
            }) { Text("Créer") }
        },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler") } },
    )
}

@Composable
private fun DialogueCorrection(cible: CibleZero, v: VersionAffichee, vm: ZerosVM, onFermer: () -> Unit) {
    var valeur by remember { mutableStateOf(Longueurs.texte(v.valeurMm, 3)) }
    var motif by remember { mutableStateOf("") }
    var erreur by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<Zeros.PlanCorrection?>(null) }
    var confirmation by remember { mutableStateOf(false) }
    var calcul by remember { mutableStateOf<Long?>(null) }
    val nouvelleMm = lireChamp(valeur, 3, true).first
    LaunchedEffect(calcul) {
        if (calcul != null && nouvelleMm != null) {
            vm.plan(cible, v.id, nouvelleMm).onSuccess { plan = it; erreur = null }.onFailure { erreur = it.message; plan = null }
        }
    }
    AlertDialog(
        onDismissRequest = onFermer,
        title = { Text("Corriger ${v.libelle} (${Longueurs.texte(v.valeurMm, 3)} m)") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("À utiliser uniquement si cette version est erronée. Pour un zéro qui a réellement changé, créez une nouvelle version.", style = MaterialTheme.typography.bodySmall)
                ChampMetres(valeur, { valeur = it; plan = null; confirmation = false }, "Valeur corrigée", erreur = erreur ?: lireChamp(valeur, 3, true).second)
                OutlinedTextField(motif, { motif = it }, label = { Text("Motif de la correction (obligatoire)") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { calcul = System.nanoTime() }, enabled = nouvelleMm != null) { Text("Prévisualiser les impacts") }
                plan?.let { p ->
                    Text("Écart ${Longueurs.texte(p.ecartMm, 3, signe = true)} m. Seules les ${p.impacts.size} mesure(s) liée(s) à cette version changent :", fontWeight = FontWeight.Bold)
                    p.impacts.take(50).forEach { i ->
                        Text("${Temps.dateHeure(i.instant)} : ${Longueurs.texte(i.avantMm, 3)} → ${Longueurs.texte(i.apresMm, 3)} m", style = MaterialTheme.typography.bodySmall)
                    }
                    if (p.impacts.size > 50) Text("… et ${p.impacts.size - 50} autre(s)", style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(confirmation, { confirmation = it })
                        Text("Je confirme la correction de cette version erronée.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { plan?.let { vm.corriger(cible, it, motif, onFermer) } },
                enabled = plan != null && confirmation && motif.isNotBlank(),
            ) { Text("Appliquer la correction") }
        },
        dismissButton = { TextButton(onClick = onFermer) { Text("Annuler") } },
    )
}
