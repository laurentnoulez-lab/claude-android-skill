package be.kauffmanhydro.data

import be.kauffmanhydro.BuildConfig
import be.kauffmanhydro.core.Longueurs
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.core.xlsx.ExportMesures
import be.kauffmanhydro.core.xlsx.InfosExport
import be.kauffmanhydro.core.xlsx.LigneCorrectionExport
import be.kauffmanhydro.core.xlsx.LigneMesureExport
import be.kauffmanhydro.core.xlsx.LigneZeroExport
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.db.StatutZeroStation
import java.io.OutputStream

/** Export Excel : mesures, graphique natif (nuage + tendance linéaire, équation, R²), zéros et corrections. */
class ServiceExport(
    private val base: BaseHydro,
    private val mesures: DepotMesures,
    private val reglages: DepotReglages,
    private val journal: Journal,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    fun nomFichier(): String = "Kauffman_mesures_${Temps.local(horloge()).toLocalDate()}.xlsx"

    suspend fun ecrire(out: OutputStream, inclureExemples: Boolean): Int {
        val r = reglages.actuels()
        val sv = base.sauvegarde()
        val vues = mesures.vuesActuelles().filter { inclureExemples || !it.exemple }
        val lignes = vues.map { v ->
            val a = v.association
            LigneMesureExport(
                instant = v.instant,
                mode = v.mode.libelle,
                lectureMm = v.mesure.lectureMm,
                versionZero = v.libelleVersion?.let { lib -> v.versionRegle?.let { "$lib (depuis le ${Temps.dateHeure(it.valideDepuis)})" } ?: lib },
                zeroMm = v.versionRegle?.valeurMm,
                altitudeSiteMm = v.altitudeSiteMm,
                coteStationMm = v.coteStationMm,
                hauteurStationMm = a?.hauteurMm,
                ecartInterpolationMin = a?.ecartMs?.let { (it / Temps.MINUTE).toInt() },
                avertissementEcart = a?.avertissementEcart ?: false,
                hauteurAvalMm = a?.hauteurAvalMm,
                debitAval = a?.debitAval,
                tendance = v.tendance,
                variationMmParHeure = a?.variationMmH,
                precisionMm = v.mesure.precisionMm,
                operateur = v.mesure.operateur,
                remarque = v.mesure.remarque,
                statutStation = v.statut?.libelle ?: "Non associée",
                exemple = v.exemple,
            )
        }
        val regle = sv.zerosRegle().sortedBy { it.valideDepuis }
        val libRegle = DepotMesures.libellesVersions(regle.map { it.id to it.valideDepuis })
        val stZeros = sv.zerosStation().sortedWith(compareBy({ it.station }, { it.valideDepuis }))
        val libStation = stZeros.groupBy { it.station }.flatMap { (_, l) -> DepotMesures.libellesVersions(l.map { it.id to it.valideDepuis }).toList() }.toMap()
        val toutes = mesures.vuesActuelles()
        val zeros = regle.map { z ->
            LigneZeroExport(
                objet = "Règle du site", version = libRegle[z.id] ?: "?", valideDepuis = z.valideDepuis, valeurMm = z.valeurMm,
                valeurOrigineMm = z.valeurOrigineMm, motif = z.motif + if (z.remarque.isNotBlank()) " – ${z.remarque}" else "",
                source = "Saisie utilisateur", nbMesures = toutes.count { it.mesure.zeroVersionId == z.id },
            )
        } + stZeros.map { z ->
            LigneZeroExport(
                objet = "Station ${z.station}", version = libStation[z.id] ?: "?", valideDepuis = z.valideDepuis, valeurMm = z.valeurMm,
                valeurOrigineMm = z.valeurOrigineMm,
                motif = (if (z.statut == StatutZeroStation.CONFIRME) "Confirmé" else "À confirmer (DNG)") + if (z.remarque.isNotBlank()) " – ${z.remarque}" else "",
                source = z.source,
                nbMesures = toutes.count { it.association?.zeroStationId == z.id || it.association?.zeroAvalId == z.id },
            )
        }
        val impacts = sv.impacts().groupBy { it.correctionId }
        val instants = toutes.associate { it.id to it.instant }
        val corrections = sv.corrections().sortedBy { it.corrigeeLe }.map { c ->
            val regleCible = c.cible == CibleZero.CIBLE_REGLE
            LigneCorrectionExport(
                objet = if (regleCible) "Règle du site" else "Station ${c.cible}",
                version = (if (regleCible) libRegle[c.versionId] else libStation[c.versionId]) ?: "?",
                date = c.corrigeeLe, ancienneMm = c.ancienneMm, nouvelleMm = c.nouvelleMm, motif = c.motif,
                mesuresImpactees = impacts[c.id].orEmpty().joinToString("; ") { i ->
                    "${instants[i.mesureId]?.let { Temps.dateHeure(it) } ?: "mesure supprimée"} : ${Longueurs.texte(i.avantMm, 3)} → ${Longueurs.texte(i.apresMm, 3)} m"
                }.ifEmpty { "aucune" },
            )
        }
        val sp = base.stations().parCode(r.stationPrincipale)
        val sa = base.stations().parCode(r.stationAval)
        val infos = InfosExport(
            dateExport = horloge(),
            stationPrincipale = sp?.let { "${it.code} ${it.nom}" + if (it.riviere.isNotBlank()) " (${it.riviere})" else "" } ?: r.stationPrincipale,
            stationAval = sa?.let { "${it.code} ${it.nom}" + if (it.riviere.isNotBlank()) " (${it.riviere})" else "" } ?: r.stationAval,
            reglages = r.resume(),
            versionApp = BuildConfig.VERSION_NAME,
        )
        ExportMesures.ecrire(lignes, zeros, corrections, infos, out)
        journal.ecrire(TypeJournal.EXPORT, "Excel", "Export de ${lignes.size} mesure(s)" + if (lignes.any { it.exemple }) " (dont exemples)" else "")
        return lignes.size
    }
}
