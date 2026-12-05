package be.kauffmanhydro.data

import androidx.room.withTransaction
import be.kauffmanhydro.BuildConfig
import be.kauffmanhydro.core.ArchiveSauvegarde
import be.kauffmanhydro.core.CsvValeurs
import be.kauffmanhydro.core.Manifeste
import be.kauffmanhydro.core.SauvegardeInvalide
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.db.AnomalieEntite
import be.kauffmanhydro.data.db.AssociationEntite
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.db.CollecteEntite
import be.kauffmanhydro.data.db.CorrectionImpactEntite
import be.kauffmanhydro.data.db.JournalEntite
import be.kauffmanhydro.data.db.MesureEntite
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.StationEntite
import be.kauffmanhydro.data.db.StationValeurEntite
import be.kauffmanhydro.data.db.StationZeroEntite
import be.kauffmanhydro.data.db.ZeroCorrectionEntite
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class DonneesSauvegarde(
    val stations: List<StationEntite>,
    val zerosStation: List<StationZeroEntite>,
    val zerosRegle: List<RegleZeroEntite>,
    val corrections: List<ZeroCorrectionEntite>,
    val impacts: List<CorrectionImpactEntite>,
    val mesures: List<MesureEntite>,
    val associations: List<AssociationEntite>,
    val anomalies: List<AnomalieEntite>,
    val collectes: List<CollecteEntite>,
    val journal: List<JournalEntite>,
    val reglages: Map<String, String>,
)

/** Aperçu d'une sauvegarde vérifiée, présenté avant confirmation de la restauration. */
data class ApercuRestauration(val manifeste: Manifeste, val dossier: File)

/**
 * Sauvegarde complète dans un fichier ZIP (manifeste avec empreintes SHA-256) :
 * données (JSON), valeurs des stations (CSV), photos. Restauration après vérification complète,
 * précédée d'une sauvegarde de sécurité de l'état actuel.
 */
class ServiceSauvegarde(
    private val base: BaseHydro,
    private val reglages: DepotReglages,
    private val journal: Journal,
    private val dossierPhotos: File,
    private val dossierTravail: File,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sv = base.sauvegarde()

    fun nomFichier(): String {
        val l = Temps.local(horloge())
        return "Kauffman_sauvegarde_${l.toLocalDate()}_%02dh%02d.zip".format(l.hour, l.minute)
    }

    suspend fun ecrire(out: OutputStream, inclureValeurs: Boolean): Map<String, Int> {
        val d = DonneesSauvegarde(
            stations = base.stations().toutes(),
            zerosStation = sv.zerosStation(),
            zerosRegle = sv.zerosRegle(),
            corrections = sv.corrections(),
            impacts = sv.impacts(),
            mesures = base.mesures().toutes(),
            associations = sv.associations(),
            anomalies = base.anomalies().toutes(),
            collectes = base.collectes().toutes(),
            journal = base.journal().tout(),
            reglages = reglages.exporter(),
        )
        val photos = dossierPhotos.listFiles()?.filter { it.isFile }.orEmpty()
        // Les valeurs sont lues par pages avant l'écriture (accès base hors du bloc d'écriture, non suspendu).
        val fichierValeurs = File(dossierTravail, "valeurs.csv.tmp")
        var nbValeurs = 0
        if (inclureValeurs) {
            fichierValeurs.bufferedWriter().use { w ->
                var serie = ""
                var t = Long.MIN_VALUE
                w.write(CsvValeurs.ENTETE); w.write("\n")
                while (true) {
                    val page = sv.valeursApres(serie, t, 20_000)
                    if (page.isEmpty()) break
                    for (v in page) {
                        w.write(v.serie); w.write(";"); w.write(v.t.toString()); w.write(";")
                        w.write(v.valeur?.toString() ?: ""); w.write(";"); w.write(v.qualite?.toString() ?: ""); w.write(";")
                        w.write(v.pasS.toString()); w.write("\n")
                    }
                    nbValeurs += page.size
                    serie = page.last().serie; t = page.last().t
                }
            }
        }
        val resume = mapOf(
            "mesures" to d.mesures.size, "zeros_regle" to d.zerosRegle.size, "zeros_station" to d.zerosStation.size,
            "corrections" to d.corrections.size, "photos" to photos.size, "valeurs_station" to nbValeurs,
        )
        try {
            ArchiveSauvegarde.ecrire(out, BuildConfig.VERSION_NAME, horloge(), resume) {
                fichier(DONNEES) { it.write(json.encodeToString(DonneesSauvegarde.serializer(), d).toByteArray(Charsets.UTF_8)) }
                if (inclureValeurs) fichier(VALEURS) { os -> fichierValeurs.inputStream().use { it.copyTo(os) } }
                photos.forEach { p -> fichier("photos/${p.name}") { os -> p.inputStream().use { it.copyTo(os) } } }
            }
        } finally {
            fichierValeurs.delete()
        }
        journal.ecrire(TypeJournal.SAUVEGARDE, "Création", resume.entries.joinToString(", ") { "${it.key} : ${it.value}" })
        return resume
    }

    /** Étape 1 : extraction et vérification complète (rien n'est modifié). */
    fun verifier(input: InputStream): ApercuRestauration {
        val dossier = File(dossierTravail, "restauration").apply { deleteRecursively(); mkdirs() }
        val m = ArchiveSauvegarde.lireEtVerifier(input, dossier)
        val d = File(dossier, DONNEES)
        if (!d.exists()) throw SauvegardeInvalide("Fichier de données absent de la sauvegarde")
        runCatching { json.decodeFromString(DonneesSauvegarde.serializer(), d.readText()) }
            .getOrElse { throw SauvegardeInvalide("Données illisibles : ${it.message}") }
        return ApercuRestauration(m, dossier)
    }

    /**
     * Étape 2 (après confirmation) : sauvegarde de sécurité de l'état actuel, puis remplacement complet.
     * @return chemin de la sauvegarde de sécurité.
     */
    suspend fun restaurer(apercu: ApercuRestauration): File {
        val d = json.decodeFromString(DonneesSauvegarde.serializer(), File(apercu.dossier, DONNEES).readText())
        val securite = File(dossierTravail.parentFile, "securite").apply { mkdirs() }
        securite.listFiles()?.forEach { it.delete() }
        val fichierSecurite = File(securite, "avant_restauration_${nomFichier()}")
        FileOutputStream(fichierSecurite).use { ecrire(it, inclureValeurs = true) }

        base.withTransaction {
            sv.viderAssociations(); sv.viderImpacts(); sv.viderCorrections(); sv.viderMesures(); sv.viderZerosRegle()
            sv.viderZerosStation(); sv.viderStations(); sv.viderAnomalies(); sv.viderCollectes(); sv.viderJournal()
            sv.stations(d.stations); sv.zerosStation(d.zerosStation); sv.zerosRegle(d.zerosRegle)
            sv.mesures(d.mesures); sv.associations(d.associations); sv.corrections(d.corrections); sv.impacts(d.impacts)
            sv.anomalies(d.anomalies); sv.collectes(d.collectes); sv.journal(d.journal)
        }
        val valeurs = File(apercu.dossier, VALEURS)
        if (valeurs.exists()) {
            sv.viderValeurs()
            val lot = ArrayList<StationValeurEntite>(5_000)
            valeurs.bufferedReader().use { r ->
                for (l in CsvValeurs.sequence(r)) {
                    lot += StationValeurEntite(l.serie, l.t, l.valeur, l.qualite, l.pasS)
                    if (lot.size >= 5_000) { sv.valeurs(lot.toList()); lot.clear() }
                }
            }
            if (lot.isNotEmpty()) sv.valeurs(lot.toList())
        }
        dossierPhotos.listFiles()?.forEach { it.delete() }
        File(apercu.dossier, "photos").listFiles()?.forEach { it.copyTo(File(dossierPhotos, it.name), overwrite = true) }
        reglages.importer(d.reglages)
        apercu.dossier.deleteRecursively()
        journal.ecrire(
            TypeJournal.SAUVEGARDE, "Restauration",
            "Sauvegarde du ${Temps.dateHeure(apercu.manifeste.creeLe)} restaurée (${apercu.manifeste.resume.entries.joinToString(", ") { "${it.key} : ${it.value}" }}). " +
                "État précédent conservé : ${fichierSecurite.name}",
        )
        return fichierSecurite
    }

    companion object {
        const val DONNEES = "donnees.json"
        const val VALEURS = "valeurs_stations.csv"
    }
}
