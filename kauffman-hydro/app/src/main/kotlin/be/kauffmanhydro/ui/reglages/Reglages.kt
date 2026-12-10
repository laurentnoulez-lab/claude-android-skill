package be.kauffmanhydro.ui.reglages

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.TypeJournal
import be.kauffmanhydro.travail.Planification
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.ChampMetres
import be.kauffmanhydro.ui.commun.ChoixDateHeure
import be.kauffmanhydro.ui.commun.lireChamp
import be.kauffmanhydro.ui.commun.vueModele
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalTime

/** Formulaire : textes saisis, convertis et validés à l'enregistrement. */
data class FormReglages(
    val principale: String = "", val aval: String = "",
    val largeur: String = "", val seuilEcart: String = "", val seuilTendanceCmH: String = "", val seuilSaut: String = "",
    val periode: String = "", val relecture: String = "", val retention: String = "", val debutHistorique: Long = 0,
    val plageMin: String = "", val plageMax: String = "",
    val notifications: Boolean = true, val silenceDebut: Int = 0, val silenceFin: Int = 0,
    val rearmement: String = "", val seuilRare: String = "", val ancienne: String = "",
) {
    companion object {
        fun de(r: Reglages) = FormReglages(
            r.stationPrincipale, r.stationAval, Longueurs.texte(r.largeurFenetreMm, 3), "${r.seuilEcartMin}",
            "%.1f".format(r.seuilTendanceMmH / 10.0).replace('.', ','), Longueurs.texte(r.seuilSautMm, 3),
            "${r.periodeCollecteMin}", "${r.relectureJours}", "${r.retentionAvalJours}", r.debutHistorique,
            Longueurs.texte(r.plageMinMm, 2), Longueurs.texte(r.plageMaxMm, 2),
            r.notifications, r.silenceDebutMin, r.silenceFinMin, "${r.rearmementH}",
            r.seuilRarePct.toString().replace('.', ','), "${r.donneeAncienneMin}",
        )
    }
}

data class EtatReglages(val charge: Boolean = false, val form: FormReglages = FormReglages(), val erreurs: Map<String, String> = emptyMap(), val message: String? = null)

class ReglagesVM(private val c: Conteneur) : ViewModel() {
    private val _etat = MutableStateFlow(EtatReglages())
    val etat: StateFlow<EtatReglages> = _etat.asStateFlow()

    init { viewModelScope.launch { _etat.value = EtatReglages(true, FormReglages.de(c.reglages.actuels())) } }

    fun maj(f: (FormReglages) -> FormReglages) = _etat.update { it.copy(form = f(it.form), message = null) }
    fun notificationsAutorisees() = c.notificateur.autorisees()

    fun enregistrer() {
        val f = _etat.value.form
        val err = mutableMapOf<String, String>()
        fun entier(cle: String, v: String, min: Int, max: Int): Int? {
            val n = v.trim().toIntOrNull()
            if (n == null || n < min || n > max) { err[cle] = "Entier entre $min et $max"; return null }
            return n
        }
        fun metres(cle: String, v: String, dec: Int): Int? = lireChamp(v, dec, true).let { (mm, e) -> e?.let { err[cle] = it }; mm }
        val code = Regex("^\\d{3,6}$")
        if (!code.matches(f.principale.trim())) err["principale"] = "Code de station SPW (chiffres)"
        if (!code.matches(f.aval.trim())) err["aval"] = "Code de station SPW (chiffres)"
        if (f.principale.trim() == f.aval.trim()) err["aval"] = "Doit différer de la station principale"
        val largeur = metres("largeur", f.largeur, 3)?.also { if (it <= 0) err["largeur"] = "Doit être positive" }
        val tendance = f.seuilTendanceCmH.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { Math.round(it * 10).toInt() }
            ?: null.also { err["tendance"] = "Nombre positif (cm/h)" }
        val saut = metres("saut", f.seuilSaut, 3)
        val pMin = metres("plageMin", f.plageMin, 2)
        val pMax = metres("plageMax", f.plageMax, 2)
        if (pMin != null && pMax != null && pMin >= pMax) err["plageMax"] = "Doit dépasser le minimum"
        val rare = f.seuilRare.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 100 } ?: null.also { err["rare"] = "Pourcentage entre 0 et 100" }
        val r = Reglages(
            stationPrincipale = f.principale.trim(), stationAval = f.aval.trim(),
            largeurFenetreMm = largeur ?: 0, seuilEcartMin = entier("ecart", f.seuilEcart, 1, 360) ?: 0,
            seuilTendanceMmH = tendance ?: 0, seuilSautMm = saut ?: 0,
            periodeCollecteMin = entier("periode", f.periode, 15, 1440) ?: 0,
            relectureJours = entier("relecture", f.relecture, 1, 60) ?: 0,
            retentionAvalJours = entier("retention", f.retention, 7, 3650) ?: 0,
            debutHistorique = f.debutHistorique,
            plageMinMm = pMin ?: 0, plageMaxMm = pMax ?: 0,
            notifications = f.notifications, silenceDebutMin = f.silenceDebut, silenceFinMin = f.silenceFin,
            rearmementH = entier("rearmement", f.rearmement, 1, 240) ?: 0, seuilRarePct = rare ?: 0.0,
            donneeAncienneMin = entier("ancienne", f.ancienne, 15, 1440) ?: 0,
        )
        if (err.isNotEmpty()) { _etat.update { it.copy(erreurs = err, message = "Corrigez les champs signalés.") }; return }
        viewModelScope.launch {
            val ancien = c.reglages.actuels()
            c.reglages.enregistrer(r.copy(operateurParDefaut = ancien.operateurParDefaut))
            val changes = ancien.resume().zip(r.resume()).filter { it.first.second != it.second.second }
                .joinToString("; ") { "${it.first.first} : ${it.first.second} → ${it.second.second}" }
            if (changes.isNotEmpty()) c.journal.ecrire(TypeJournal.REGLAGES, "Réglages", changes)
            if (r.periodeCollecteMin != ancien.periodeCollecteMin) Planification.planifier(c.app, r.periodeCollecteMin, remplacer = true)
            val stationsChangees = r.stationPrincipale != ancien.stationPrincipale || r.stationAval != ancien.stationAval
            if (r.debutHistorique < ancien.debutHistorique) { c.stations.relancerHistorique(); Planification.rattrapage(c.app, enchainer = false) }
            if (stationsChangees) c.collecterMaintenant()
            if (stationsChangees || r.seuilEcartMin != ancien.seuilEcartMin || r.seuilTendanceMmH != ancien.seuilTendanceMmH) {
                c.mesures.completerAssociations(depuis = Long.MIN_VALUE)
            }
            _etat.update { it.copy(erreurs = emptyMap(), message = "Réglages enregistrés.") }
        }
    }
}

@Composable
fun RouteReglages(onBatterie: () -> Unit) {
    val vm = vueModele { ReglagesVM(it) }
    val e by vm.etat.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    if (!e.charge) return
    val f = e.form
    val err = e.erreurs
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CarteSection("Stations SPW") {
            Entier(f.principale, { v -> vm.maj { it.copy(principale = v) } }, "Station principale (cote de référence)", err["principale"])
            Entier(f.aval, { v -> vm.maj { it.copy(aval = v) } }, "Station aval (H, Q)", err["aval"])
            Text("Changer de station configure automatiquement les séries et le zéro publié (à confirmer).", style = MaterialTheme.typography.bodySmall)
        }
        CarteSection("Aide à la décision") {
            ChampMetres(f.largeur, { v -> vm.maj { it.copy(largeur = v) } }, "Largeur de la fenêtre", aide = "Fenêtre = cote ± largeur/2", erreur = err["largeur"])
            Entier(f.seuilEcart, { v -> vm.maj { it.copy(seuilEcart = v) } }, "Avertissement d'interpolation (min)", err["ecart"])
            ChampMetres(f.seuilTendanceCmH, { v -> vm.maj { it.copy(seuilTendanceCmH = v) } }, "Seuil « stable »", suffixe = "cm/h", erreur = err["tendance"])
            ChampMetres(f.seuilSaut, { v -> vm.maj { it.copy(seuilSaut = v) } }, "Saut suspect (en ≤ 15 min)", erreur = err["saut"])
            ChampMetres(f.plageMin, { v -> vm.maj { it.copy(plageMin = v) } }, "Plage de vraisemblance au site : minimum", erreur = err["plageMin"])
            ChampMetres(f.plageMax, { v -> vm.maj { it.copy(plageMax = v) } }, "Plage de vraisemblance au site : maximum", erreur = err["plageMax"])
            ChampMetres(f.seuilRare, { v -> vm.maj { it.copy(seuilRare = v) } }, "Tranche rare (hautes eaux) si moins de", suffixe = "% du temps", erreur = err["rare"])
        }
        CarteSection("Notifications") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Prévenir quand aucune mesure n'existe au niveau actuel", Modifier.weight(1f))
                Switch(f.notifications, { on ->
                    vm.maj { it.copy(notifications = on) }
                    if (on && Build.VERSION.SDK_INT >= 33 && !vm.notificationsAutorisees()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
            }
            Text("Heures de silence (aucune notification)", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ChoixHeure(f.silenceDebut) { m -> vm.maj { it.copy(silenceDebut = m) } }
                Text("à")
                ChoixHeure(f.silenceFin) { m -> vm.maj { it.copy(silenceFin = m) } }
            }
            Entier(f.rearmement, { v -> vm.maj { it.copy(rearmement = v) } }, "Nouvelle notification pour une tranche après (h hors tranche)", err["rearmement"])
        }
        CarteSection("Collecte") {
            Entier(f.periode, { v -> vm.maj { it.copy(periode = v) } }, "Fréquence (min, minimum Android : 15)", err["periode"])
            Entier(f.relecture, { v -> vm.maj { it.copy(relecture = v) } }, "Relecture quotidienne des derniers (jours)", err["relecture"])
            Entier(f.retention, { v -> vm.maj { it.copy(retention = v) } }, "Conservation des données aval (jours)", err["retention"])
            Entier(f.ancienne, { v -> vm.maj { it.copy(ancienne = v) } }, "Donnée « ancienne » après (min)", err["ancienne"])
            Text("Début de l'historique de la station principale", style = MaterialTheme.typography.labelMedium)
            val l = Temps.local(f.debutHistorique)
            ChoixDateHeure(l.toLocalDate(), l.toLocalTime(), { d, h -> vm.maj { it.copy(debutHistorique = Temps.versUtc(d, h).ms) } })
            TextButton(onClick = onBatterie) { Text("Batterie et collecte en arrière-plan") }
        }
        e.message?.let { Text(it, color = if (err.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        Button(onClick = vm::enregistrer, modifier = Modifier.fillMaxWidth()) { Text("Enregistrer les réglages") }
    }
}

@Composable
private fun Entier(v: String, onChange: (String) -> Unit, libelle: String, erreur: String?) {
    OutlinedTextField(
        v, onChange, label = { Text(libelle) }, singleLine = true, isError = erreur != null,
        supportingText = erreur?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ChoixHeure(minutes: Int, onChange: (Int) -> Unit) {
    var ouvert by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    OutlinedButton(onClick = { ouvert = true }) { Text(Reglages.hm(minutes)) }
    if (ouvert) {
        val etat = androidx.compose.material3.rememberTimePickerState(minutes / 60, minutes % 60, is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { ouvert = false },
            confirmButton = { TextButton(onClick = { onChange(etat.hour * 60 + etat.minute); ouvert = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { ouvert = false }) { Text("Annuler") } },
            text = { androidx.compose.material3.TimePicker(state = etat) },
        )
    }
}

@Suppress("unused")
private val minuit = LocalTime.MIDNIGHT
