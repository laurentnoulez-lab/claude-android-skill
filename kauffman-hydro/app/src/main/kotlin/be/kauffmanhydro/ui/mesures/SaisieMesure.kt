package be.kauffmanhydro.ui.mesures

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.ModeMesure
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.Zeros
import be.kauffmanhydro.data.DepotMesures
import be.kauffmanhydro.data.Reglages
import be.kauffmanhydro.data.SaisieMesure
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.versionZero
import be.kauffmanhydro.ui.commun.CarteSection
import be.kauffmanhydro.ui.commun.ChampMetres
import be.kauffmanhydro.ui.commun.ChoixDateHeure
import be.kauffmanhydro.ui.commun.DialogueConfirmation
import be.kauffmanhydro.ui.commun.LigneInfo
import be.kauffmanhydro.ui.commun.chargerMiniature
import be.kauffmanhydro.ui.commun.lireChamp
import be.kauffmanhydro.ui.commun.vueModele
import be.kauffmanhydro.ui.theme.CouleursHydro
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import java.util.concurrent.Executors

data class FormMesure(
    val id: String? = null,
    val date: LocalDate = LocalDate.now(Temps.ZONE),
    val heure: LocalTime = LocalTime.now(Temps.ZONE).withSecond(0).withNano(0),
    /** Heure ambiguë (passage à l'heure d'hiver) : seconde occurrence choisie. */
    val secondeOccurrence: Boolean = false,
    val mode: ModeMesure = ModeMesure.RELATIF,
    val altitude: String = "",
    val lecture: String = "",
    val negative: Boolean = false,
    val zeroVersionId: Long? = null,
    val zeroManuel: Boolean = false,
    val precision: String = "",
    val operateur: String = "",
    val remarque: String = "",
    val photo: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val precisionPosition: Float? = null,
    val exemple: Boolean = false,
) {
    val conversion: Temps.Conversion get() = Temps.versUtc(date, heure)
    val instant: Long get() = conversion.let { if (it.ambigu && secondeOccurrence) it.alternativeMs!! else it.ms }
}

data class EtatSaisie(
    val chargee: Boolean = false,
    val form: FormMesure = FormMesure(),
    val versions: List<RegleZeroEntite> = emptyList(),
    val reglages: Reglages = Reglages(),
    val erreurs: Map<String, String> = emptyMap(),
    val aConfirmer: Int? = null,
    val enCours: Boolean = false,
    val enregistreeId: String? = null,
    val message: String? = null,
    val positionEnCours: Boolean = false,
) {
    val libelles: Map<Long, String> get() = DepotMesures.libellesVersions(versions.map { it.id to it.valideDepuis })
    val versionValide: RegleZeroEntite? get() = Zeros.versionValideA(versions.map { it.versionZero() }, form.instant)?.let { v -> versions.first { it.id == v.id } }
    val versionUtilisee: RegleZeroEntite? get() = if (form.zeroManuel) versions.firstOrNull { it.id == form.zeroVersionId } else versionValide
    val lectureMm: Int? get() = lireChamp(form.lecture, 2, false).first?.let { if (form.negative) -kotlin.math.abs(it) else it }
    val apercuMm: Int? get() = when (form.mode) {
        ModeMesure.ABSOLU -> lireChamp(form.altitude, 2, false).first
        ModeMesure.RELATIF -> lectureMm?.let { l -> versionUtilisee?.let { it.valeurMm + l } }
    }
}

class SaisieVM(private val c: Conteneur, private val idMesure: String?) : ViewModel() {
    private val _etat = MutableStateFlow(EtatSaisie())
    val etat: StateFlow<EtatSaisie> = _etat.asStateFlow()
    val dossierPhotos: File get() = c.mesures.dossierPhotos
    private val photosPrises = mutableListOf<String>()

    init {
        viewModelScope.launch {
            val r = c.reglages.actuels()
            val versions = c.mesures.zerosRegleActuels()
            val m = idMesure?.let { c.mesures.mesure(it) }
            val form = if (m == null) {
                val l = Temps.local(c.horloge())
                FormMesure(
                    date = l.toLocalDate(), heure = l.toLocalTime().withSecond(0).withNano(0),
                    operateur = r.operateurParDefaut, mode = if (versions.isEmpty()) ModeMesure.ABSOLU else ModeMesure.RELATIF,
                )
            } else {
                val l = Temps.local(m.instant)
                val conv = Temps.versUtc(l.toLocalDate(), l.toLocalTime())
                FormMesure(
                    id = m.id, date = l.toLocalDate(), heure = l.toLocalTime(),
                    secondeOccurrence = conv.ambigu && conv.alternativeMs == m.instant,
                    mode = ModeMesure.valueOf(m.mode),
                    altitude = m.altitudeSaisieMm?.let { Longueurs.texte(it, 2) } ?: "",
                    lecture = m.lectureMm?.let { Longueurs.texte(kotlin.math.abs(it), 2) } ?: "",
                    negative = (m.lectureMm ?: 0) < 0,
                    zeroVersionId = m.zeroVersionId, zeroManuel = m.zeroVersionId != null,
                    precision = m.precisionMm?.let { Longueurs.texte(it, 3) } ?: "",
                    operateur = m.operateur, remarque = m.remarque, photo = m.photo,
                    latitude = m.latitude, longitude = m.longitude, precisionPosition = m.precisionPositionM, exemple = m.exemple,
                )
            }
            _etat.update { it.copy(chargee = true, form = form, versions = versions, reglages = r) }
            // Zéros de la règle observés : une version créée pendant la saisie (bouton « Créer le zéro de la règle ») est prise en compte au retour.
            c.mesures.zerosRegle.collect { l -> _etat.update { it.copy(versions = l) } }
        }
    }

    fun maj(f: (FormMesure) -> FormMesure) = _etat.update { it.copy(form = f(it.form), erreurs = emptyMap(), message = null) }

    fun nouvellePhoto(): String = "${UUID.randomUUID()}.jpg".also { photosPrises += it }
    fun photoPrise(nom: String?) {
        if (nom != null) maj { it.copy(photo = nom) }
    }
    fun retirerPhoto() = maj { it.copy(photo = null) }
    fun positionEnCours(b: Boolean) = _etat.update { it.copy(positionEnCours = b) }
    fun position(lat: Double?, lon: Double?, prec: Float?, message: String?) {
        _etat.update { it.copy(positionEnCours = false, message = message) }
        if (lat != null && lon != null) maj { it.copy(latitude = lat, longitude = lon, precisionPosition = prec) }
    }

    fun annulerConfirmation() = _etat.update { it.copy(aConfirmer = null) }

    fun enregistrer(confirme: Boolean = false) {
        val e = _etat.value
        val f = e.form
        val erreurs = mutableMapOf<String, String>()
        val altitude = if (f.mode == ModeMesure.ABSOLU) lireChamp(f.altitude, 2, true).also { (_, err) -> err?.let { erreurs["altitude"] = it } }.first else null
        val lecture = if (f.mode == ModeMesure.RELATIF) lireChamp(f.lecture, 2, true).also { (_, err) -> err?.let { erreurs["lecture"] = it } }.first?.let { if (f.negative) -kotlin.math.abs(it) else it } else null
        if (f.mode == ModeMesure.RELATIF && e.versionUtilisee == null) erreurs["zero"] = if (e.versions.isEmpty()) "Aucun zéro de règle : créez-le (bouton ci-dessus) ou passez en mode absolu."
            else "Aucun zéro de règle valable le ${Temps.dateHeure(f.instant)} : la première version ne s'applique qu'à partir du ${Temps.dateHeure(e.versions.minOf { it.valideDepuis })}. Choisissez la version avec « Changer », ou supprimez-la et recréez-la avec la bonne date (menu Zéros) si aucune mesure n'y est liée."
        val precision = lireChamp(f.precision, 3, false).also { (_, err) -> err?.let { erreurs["precision"] = it } }.first
        if (f.instant > c.horloge() + 5 * Temps.MINUTE) erreurs["date"] = "La date de mesure est dans le futur."
        if (erreurs.isNotEmpty()) { _etat.update { it.copy(erreurs = erreurs) }; return }
        val site = e.apercuMm
        if (!confirme && site != null && (site < e.reglages.plageMinMm || site > e.reglages.plageMaxMm)) {
            _etat.update { it.copy(aConfirmer = site) }
            return
        }
        _etat.update { it.copy(enCours = true, aConfirmer = null) }
        viewModelScope.launch {
            try {
                val id = c.mesures.enregistrer(
                    SaisieMesure(
                        id = f.id, instant = f.instant, mode = f.mode, altitudeSaisieMm = altitude, lectureMm = lecture,
                        zeroVersionId = if (f.mode == ModeMesure.RELATIF) e.versionUtilisee?.id else null,
                        precisionMm = precision, operateur = f.operateur, remarque = f.remarque, photo = f.photo,
                        latitude = f.latitude, longitude = f.longitude, precisionPositionM = f.precisionPosition, exemple = f.exemple,
                    ),
                )
                c.reglages.enregistrer(c.reglages.actuels().copy(operateurParDefaut = f.operateur.trim()))
                photosPrises.remove(f.photo)
                _etat.update { it.copy(enCours = false, enregistreeId = id) }
                runCatching { be.kauffmanhydro.widget.WidgetHydro.majTous(c.app) }
            } catch (ex: Exception) {
                _etat.update { it.copy(enCours = false, message = ex.message ?: "Erreur") }
            }
        }
    }

    override fun onCleared() {
        // Photos prises mais non retenues : supprimées
        photosPrises.forEach { File(dossierPhotos, it).delete() }
    }
}

@Composable
fun RouteSaisie(idMesure: String?, onTermine: (String) -> Unit, onZeros: (instantMesure: Long) -> Unit) {
    val vm = vueModele(cle = "saisie-$idMesure") { SaisieVM(it, idMesure) }
    val etat by vm.etat.collectAsStateWithLifecycle()
    LaunchedEffect(etat.enregistreeId) { etat.enregistreeId?.let(onTermine) }
    val context = LocalContext.current
    var photoEnAttente by remember { mutableStateOf<String?>(null) }
    val appareil = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val nom = photoEnAttente
        if (ok && nom != null) vm.photoPrise(nom) else nom?.let { File(vm.dossierPhotos, it).delete() }
        photoEnAttente = null
    }
    val permissionsPosition = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) lirePosition(context, vm) else vm.position(null, null, null, "Position non autorisée.")
    }
    EcranSaisie(
        etat = etat,
        onMaj = vm::maj,
        onEnregistrer = { vm.enregistrer() },
        onConfirmer = { vm.enregistrer(confirme = true) },
        onAnnulerConfirmation = vm::annulerConfirmation,
        onPhoto = {
            val nom = vm.nouvellePhoto()
            val f = File(vm.dossierPhotos, nom)
            photoEnAttente = nom
            appareil.launch(FileProvider.getUriForFile(context, "${context.packageName}.fichiers", f))
        },
        onRetirerPhoto = vm::retirerPhoto,
        onPosition = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            ) lirePosition(context, vm)
            else permissionsPosition.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        },
        dossierPhotos = vm.dossierPhotos,
        onZeros = { onZeros(etat.form.instant) },
    )
}

@SuppressLint("MissingPermission")
private fun lirePosition(context: Context, vm: SaisieVM) {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val fournisseur = when {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        else -> null
    }
    if (fournisseur == null) { vm.position(null, null, null, "Localisation désactivée sur le téléphone."); return }
    vm.positionEnCours(true)
    try {
        LocationManagerCompat.getCurrentLocation(lm, fournisseur, null as android.os.CancellationSignal?, Executors.newSingleThreadExecutor()) { loc: android.location.Location? ->
            if (loc == null) vm.position(null, null, null, "Position indisponible (essayez à l'extérieur).")
            else vm.position(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null, null)
        }
    } catch (e: SecurityException) {
        vm.position(null, null, null, "Position non autorisée.")
    }
}

@Composable
fun EcranSaisie(
    etat: EtatSaisie,
    onMaj: ((FormMesure) -> FormMesure) -> Unit,
    onEnregistrer: () -> Unit,
    onConfirmer: () -> Unit,
    onAnnulerConfirmation: () -> Unit,
    onPhoto: () -> Unit,
    onRetirerPhoto: () -> Unit,
    onPosition: () -> Unit,
    dossierPhotos: File,
    onZeros: () -> Unit,
) {
    if (!etat.chargee) return
    val f = etat.form
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CarteSection("Date et heure de la mesure (heure belge)") {
            ChoixDateHeure(f.date, f.heure, { d, h -> onMaj { it.copy(date = d, heure = h, secondeOccurrence = false) } })
            val conv = f.conversion
            if (conv.ambigu) {
                Text("Cette heure existe deux fois (passage à l'heure d'hiver). Laquelle ?", color = CouleursHydro.alerte)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !f.secondeOccurrence, onClick = { onMaj { it.copy(secondeOccurrence = false) } })
                    Text("1re (heure d'été, UTC+2)")
                    RadioButton(selected = f.secondeOccurrence, onClick = { onMaj { it.copy(secondeOccurrence = true) } })
                    Text("2e (heure d'hiver, UTC+1)")
                }
            }
            if (conv.inexistant) Text("Cette heure n'existe pas (passage à l'heure d'été) : retenue ${Temps.heure(conv.ms)}.", color = CouleursHydro.alerte)
            etat.erreurs["date"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        CarteSection("Mesure") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ModeMesure.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = f.mode == m, onClick = { onMaj { it.copy(mode = m) } },
                        shape = SegmentedButtonDefaults.itemShape(i, ModeMesure.entries.size),
                    ) { Text(m.libelle) }
                }
            }
            when (f.mode) {
                ModeMesure.ABSOLU -> ChampMetres(
                    f.altitude, { v -> onMaj { it.copy(altitude = v) } }, "Altitude du plan d'eau (DNG)",
                    aide = "GPS de géomètre, au cm près", erreur = etat.erreurs["altitude"],
                )
                ModeMesure.RELATIF -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChampMetres(
                            f.lecture, { v -> onMaj { it.copy(lecture = v) } }, "Lecture de la règle",
                            modifier = Modifier.weight(1f), aide = "Au cm près", erreur = etat.erreurs["lecture"],
                        )
                        FilterChip(selected = f.negative, onClick = { onMaj { it.copy(negative = !it.negative) } }, label = { Text("− sous le zéro") }, modifier = Modifier.padding(start = 8.dp))
                    }
                    ChoixVersion(etat, onMaj, onZeros)
                }
            }
            etat.apercuMm?.let {
                val hors = it < etat.reglages.plageMinMm || it > etat.reglages.plageMaxMm
                Text(
                    "Altitude au site : ${Longueurs.texte(it, 2)} m" + if (hors) " (hors plage habituelle)" else "",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = if (hors) CouleursHydro.aMesurer else MaterialTheme.colorScheme.primary,
                )
            }
        }

        CarteSection("Compléments (facultatifs)") {
            ChampMetres(f.precision, { v -> onMaj { it.copy(precision = v) } }, "Précision estimée", erreur = etat.erreurs["precision"], aide = "ex. 0,02")
            OutlinedTextField(f.operateur, { v -> onMaj { it.copy(operateur = v) } }, label = { Text("Opérateur") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(f.remarque, { v -> onMaj { it.copy(remarque = v) } }, label = { Text("Remarque") }, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onPhoto) { Text(if (f.photo == null) "Prendre une photo" else "Reprendre la photo") }
                if (f.photo != null) TextButton(onClick = onRetirerPhoto) { Text("Retirer") }
            }
            f.photo?.let { nom ->
                val bmp = remember(nom) { chargerMiniature(File(dossierPhotos, nom), 800) }
                bmp?.let { Image(it.asImageBitmap(), "Photo de la mesure", Modifier.fillMaxWidth().heightIn(max = 220.dp), contentScale = ContentScale.Fit) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onPosition, enabled = !etat.positionEnCours) { Text(if (etat.positionEnCours) "Localisation…" else "Joindre ma position") }
                if (f.latitude != null) TextButton(onClick = { onMaj { it.copy(latitude = null, longitude = null, precisionPosition = null) } }) { Text("Retirer") }
            }
            if (f.latitude != null && f.longitude != null) {
                LigneInfo("Position", "%.6f, %.6f".format(java.util.Locale.ROOT, f.latitude, f.longitude) + (f.precisionPosition?.let { " (± %.0f m)".format(it) } ?: ""))
            }
            if (f.exemple) Text("Mesure d'EXEMPLE (fictive)", color = CouleursHydro.aMesurer)
        }

        etat.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = onEnregistrer, enabled = !etat.enCours, modifier = Modifier.fillMaxWidth()) { Text(if (f.id == null) "Enregistrer la mesure" else "Enregistrer les modifications") }
        Text(
            "Hors ligne : la mesure est enregistrée sur le téléphone et complétée avec les données des stations à la prochaine collecte.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    etat.aConfirmer?.let { mm ->
        DialogueConfirmation(
            titre = "Valeur inhabituelle",
            texte = "L'altitude au site (${Longueurs.texte(mm, 2)} m) est hors de la plage de vraisemblance " +
                "${Longueurs.texte(etat.reglages.plageMinMm, 2)} – ${Longueurs.texte(etat.reglages.plageMaxMm, 2)} m. Vérifiez la saisie. Enregistrer quand même ?",
            libelleConfirmer = "Enregistrer quand même",
            onConfirmer = onConfirmer,
            onAnnuler = onAnnulerConfirmation,
        )
    }
}

@Composable
private fun ChoixVersion(etat: EtatSaisie, onMaj: ((FormMesure) -> FormMesure) -> Unit, onZeros: () -> Unit) {
    val lib = etat.libelles
    val u = etat.versionUtilisee
    val valide = etat.versionValide
    var ouvert by remember { mutableStateOf(false) }
    if (etat.versions.isEmpty()) {
        Text("Aucun zéro de règle défini.", color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onZeros) { Text("Créer le zéro de la règle") }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Zéro utilisé : " + (u?.let { "${lib[it.id]} = ${Longueurs.texte(it.valeurMm, 3)} m (depuis le ${Temps.dateHeure(it.valideDepuis)})" } ?: "aucun valable à cette date"),
            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = { ouvert = true }) { Text("Changer") }
        DropdownMenu(expanded = ouvert, onDismissRequest = { ouvert = false }) {
            DropdownMenuItem(text = { Text("Version valable à la date (automatique)") }, onClick = { onMaj { it.copy(zeroManuel = false, zeroVersionId = null) }; ouvert = false })
            etat.versions.forEach { v ->
                DropdownMenuItem(
                    text = { Text("${lib[v.id]} : ${Longueurs.texte(v.valeurMm, 3)} m depuis le ${Temps.dateHeure(v.valideDepuis)}") },
                    onClick = { onMaj { it.copy(zeroManuel = true, zeroVersionId = v.id) }; ouvert = false },
                )
            }
        }
    }
    etat.erreurs["zero"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (u != null && valide != null && u.id != valide.id) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = false, onCheckedChange = { onMaj { it.copy(zeroManuel = false, zeroVersionId = null) } })
            Text("Attention : la version valable à cette date est ${lib[valide.id]}. Cocher pour l'utiliser.", color = CouleursHydro.alerte, style = MaterialTheme.typography.bodySmall)
        }
    }
}
