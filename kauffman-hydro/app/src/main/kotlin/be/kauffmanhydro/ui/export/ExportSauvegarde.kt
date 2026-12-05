package be.kauffmanhydro.ui.export

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.xlsx.ExportMesures
import be.kauffmanhydro.data.ApercuRestauration
import be.kauffmanhydro.travail.Planification
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.DialogueConfirmation
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.widget.WidgetHydro
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EtatExport(
    val enCours: String? = null,
    val message: String? = null,
    val erreur: Boolean = false,
    val apercu: ApercuRestauration? = null,
)

class ExportVM(private val c: Conteneur) : ViewModel() {
    private val _etat = MutableStateFlow(EtatExport())
    val etat: StateFlow<EtatExport> = _etat.asStateFlow()
    val nbExemples: StateFlow<Int> = c.mesures.vues.map { l -> l.count { it.exemple } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private fun tache(libelle: String, bloc: suspend () -> String) {
        if (_etat.value.enCours != null) return
        _etat.update { it.copy(enCours = libelle, message = null, erreur = false) }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { bloc() } }
                .onSuccess { m -> _etat.update { it.copy(enCours = null, message = m) } }
                .onFailure { e -> _etat.update { it.copy(enCours = null, message = "Échec : ${e.message}", erreur = true) } }
        }
    }

    fun nomExcel() = c.export.nomFichier()
    fun nomSauvegarde() = c.sauvegarde.nomFichier()

    fun partagerExcel(exemples: Boolean) = tache("Export Excel…") {
        val f = Fichiers.temporaire(c.app, c.export.nomFichier())
        val n = f.outputStream().use { c.export.ecrire(it, exemples) }
        withContext(Dispatchers.Main) { Fichiers.partager(c.app, f, Fichiers.MIME_XLSX, "Partager l'export Excel") }
        "Export de $n mesure(s) prêt à partager."
    }

    fun excelTelechargements(exemples: Boolean) = tache("Export Excel…") {
        if (Build.VERSION.SDK_INT < 29) error("Utilisez « Enregistrer sous… »")
        var n = 0
        Fichiers.versTelechargements(c.app, c.export.nomFichier(), Fichiers.MIME_XLSX) { n = c.export.ecrire(it, exemples) }
        "Enregistré dans Téléchargements/Hydro Kauffman (${c.export.nomFichier()}, $n mesure(s))."
    }

    fun excelVers(uri: Uri, exemples: Boolean) = tache("Export Excel…") {
        val n = c.app.contentResolver.openOutputStream(uri)!!.use { c.export.ecrire(it, exemples) }
        "Export enregistré ($n mesure(s))."
    }

    private fun resume(r: Map<String, Int>) = "${r["mesures"]} mesure(s), ${r["photos"]} photo(s), ${r["valeurs_station"]} valeur(s) de station"

    fun partagerSauvegarde(valeurs: Boolean) = tache("Sauvegarde…") {
        val f = Fichiers.temporaire(c.app, c.sauvegarde.nomFichier())
        val r = f.outputStream().buffered().use { c.sauvegarde.ecrire(it, valeurs) }
        withContext(Dispatchers.Main) { Fichiers.partager(c.app, f, Fichiers.MIME_ZIP, "Partager la sauvegarde") }
        "Sauvegarde prête : ${resume(r)}."
    }

    fun sauvegardeTelechargements(valeurs: Boolean) = tache("Sauvegarde…") {
        if (Build.VERSION.SDK_INT < 29) error("Utilisez « Enregistrer sous… »")
        var r = emptyMap<String, Int>()
        Fichiers.versTelechargements(c.app, c.sauvegarde.nomFichier(), Fichiers.MIME_ZIP) { os -> r = os.buffered().let { b -> c.sauvegarde.ecrire(b, valeurs).also { b.flush() } } }
        "Sauvegarde enregistrée dans Téléchargements/Hydro Kauffman : ${resume(r)}."
    }

    fun sauvegardeVers(uri: Uri, valeurs: Boolean) = tache("Sauvegarde…") {
        val r = c.app.contentResolver.openOutputStream(uri)!!.buffered().use { c.sauvegarde.ecrire(it, valeurs) }
        "Sauvegarde enregistrée : ${resume(r)}."
    }

    fun verifier(uri: Uri) = tache("Vérification de la sauvegarde…") {
        val a = c.app.contentResolver.openInputStream(uri)!!.buffered().use { c.sauvegarde.verifier(it) }
        _etat.update { it.copy(apercu = a) }
        "Sauvegarde valide (empreintes vérifiées)."
    }

    fun annulerRestauration() {
        _etat.value.apercu?.dossier?.deleteRecursively()
        _etat.update { it.copy(apercu = null) }
    }

    fun restaurer() {
        val a = _etat.value.apercu ?: return
        _etat.update { it.copy(apercu = null) }
        tache("Restauration…") {
            val securite = c.sauvegarde.restaurer(a)
            Planification.planifier(c.app, c.reglages.actuels().periodeCollecteMin, remplacer = true)
            runCatching { WidgetHydro.majTous(c.app) }
            "Restauration terminée. L'état précédent est conservé dans le fichier de sécurité ${securite.name}."
        }
    }

    fun creerExemples() = tache("Création des exemples…") { "${c.mesures.creerExemples()} mesure(s) d'EXEMPLE créée(s)." }
    fun supprimerExemples() = tache("Suppression des exemples…") { "${c.mesures.supprimerExemples()} mesure(s) d'exemple supprimée(s)." }
}

@Composable
fun RouteExport() {
    val vm = vueModele { ExportVM(it) }
    val e by vm.etat.collectAsStateWithLifecycle()
    val nbExemples by vm.nbExemples.collectAsStateWithLifecycle()
    var exemples by remember { mutableStateOf(false) }
    var valeurs by remember { mutableStateOf(true) }
    var confirmerSuppression by remember { mutableStateOf(false) }
    val creerExcel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Fichiers.MIME_XLSX)) { it?.let { u -> vm.excelVers(u, exemples) } }
    val creerZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Fichiers.MIME_ZIP)) { it?.let { u -> vm.sauvegardeVers(u, valeurs) } }
    val ouvrirZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::verifier) }
    val telechargementsDirect = Build.VERSION.SDK_INT >= 29
    LocalContext.current

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        e.enCours?.let { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("  $it") } }
        e.message?.let { Text(it, color = if (e.erreur) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }

        CarteSection("Export Excel") {
            Text("Feuilles : Mesures, Graphique (nuage de points natif, courbe de tendance linéaire, équation et R²), Données graphique, Zéros (versions et corrections), Infos.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(exemples, { exemples = it }); Text("  Inclure les mesures d'exemple")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.partagerExcel(exemples) }, enabled = e.enCours == null) { Text("Partager…") }
                OutlinedButton(
                    onClick = { if (telechargementsDirect) vm.excelTelechargements(exemples) else creerExcel.launch(vm.nomExcel()) },
                    enabled = e.enCours == null,
                ) { Text("Dans Téléchargements") }
            }
            TextButton(onClick = { creerExcel.launch(vm.nomExcel()) }, enabled = e.enCours == null) { Text("Enregistrer sous…") }
            Text(ExportMesures.MENTION_SOURCE + ". Diffusion à des tiers : accord écrit préalable du SPW requis.", style = MaterialTheme.typography.labelSmall)
        }

        CarteSection("Sauvegarde complète") {
            Text("Mesures, photos, zéros et corrections, journal, anomalies, réglages et (option) valeurs des stations. Fichier ZIP avec empreintes SHA-256 vérifiées à la restauration.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(valeurs, { valeurs = it }); Text("  Inclure les valeurs des stations (volumineux)")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.partagerSauvegarde(valeurs) }, enabled = e.enCours == null) { Text("Partager…") }
                OutlinedButton(
                    onClick = { if (telechargementsDirect) vm.sauvegardeTelechargements(valeurs) else creerZip.launch(vm.nomSauvegarde()) },
                    enabled = e.enCours == null,
                ) { Text("Dans Téléchargements") }
            }
            TextButton(onClick = { creerZip.launch(vm.nomSauvegarde()) }, enabled = e.enCours == null) { Text("Enregistrer sous…") }
        }

        CarteSection("Restauration") {
            Text("Remplace toutes les données de l'application par celles de la sauvegarde. Une sauvegarde de sécurité de l'état actuel est faite automatiquement avant.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { ouvrirZip.launch(arrayOf(Fichiers.MIME_ZIP, "application/octet-stream", "application/x-zip-compressed")) }, enabled = e.enCours == null) {
                Text("Restaurer depuis un fichier…")
            }
        }

        CarteSection("Démonstration") {
            Text("Mesures FICTIVES, marquées « EXEMPLE », exclues de l'aide à la décision, des notifications et de la couverture.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::creerExemples, enabled = e.enCours == null) { Text("Créer des exemples") }
                if (nbExemples > 0) TextButton(onClick = { confirmerSuppression = true }) { Text("Supprimer les $nbExemples exemple(s)", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    e.apercu?.let { a ->
        val m = a.manifeste
        DialogueConfirmation(
            titre = "Restaurer cette sauvegarde ?",
            texte = "Sauvegarde du ${Temps.dateHeure(m.creeLe)} (application ${m.versionApp}) :\n" +
                m.resume.entries.joinToString("\n") { "• ${it.key.replace('_', ' ')} : ${it.value}" } +
                "\n\nToutes les données actuelles seront remplacées (une sauvegarde de sécurité est faite avant).",
            libelleConfirmer = "Restaurer",
            onConfirmer = vm::restaurer,
            onAnnuler = vm::annulerRestauration,
            destructif = true,
        )
    }
    if (confirmerSuppression) {
        DialogueConfirmation(
            "Supprimer les exemples ?", "Les $nbExemples mesure(s) d'exemple seront supprimées. Les mesures réelles ne sont pas touchées.",
            "Supprimer", { confirmerSuppression = false; vm.supprimerExemples() }, { confirmerSuppression = false }, destructif = true,
        )
    }
}
