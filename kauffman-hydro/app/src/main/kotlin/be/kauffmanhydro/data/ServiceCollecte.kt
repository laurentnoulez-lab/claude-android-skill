package be.kauffmanhydro.data

import be.kauffmanhydro.core.DecisionNotification
import be.kauffmanhydro.core.Fenetre
import be.kauffmanhydro.core.Silence
import be.kauffmanhydro.core.Temps

/** Ce qui suit chaque collecte : associations, notification « allez mesurer », widget. */
class ServiceCollecte(
    private val stations: DepotStations,
    private val mesures: DepotMesures,
    private val reglages: DepotReglages,
    private val notifier: suspend (Situation, Boolean) -> Unit,
    private val notificationsAutorisees: () -> Boolean,
    private val majWidget: suspend () -> Unit,
    private val horloge: () -> Long = System::currentTimeMillis,
) {
    suspend fun executer(type: TypeCollecte, maxBlocs: Int, budgetMs: Long): BilanCollecte {
        val bilan = stations.collecter(type, maxBlocs, budgetMs)
        if (bilan.succes || bilan.nbValeurs > 0) {
            val r = reglages.actuels()
            mesures.completerAssociations(depuis = if (bilan.relectureFaite) horloge() - r.relectureJours * Temps.JOUR else null)
            runCatching { evaluerNotification() }
        }
        runCatching { majWidget() }
        return bilan
    }

    /**
     * Notification si aucune mesure n'existe dans la fenêtre, hors heures de silence,
     * une seule fois par tranche (réarmée après l'absence paramétrée).
     */
    suspend fun evaluerNotification() {
        val r = reglages.actuels()
        val s = mesures.situationActuelle()
        val cote = s.niveau?.coteMm ?: return
        if (s.fenetre == null || s.donneeAncienne) return
        val now = horloge()
        val tranche = Fenetre.tranche(cote, r.largeurFenetreMm)
        val enSilence = Silence.actif(Temps.minutesDuJour(now), r.silenceDebutMin, r.silenceFinMin)
        val aMesurer = s.aMesurer && r.notifications && notificationsAutorisees()
        val res = DecisionNotification.evaluer(reglages.etatActuel().notifications, now, tranche, aMesurer, enSilence, r.rearmementH * Temps.HEURE)
        reglages.majEtat { it.copy(notifications = res.etat) }
        if (res.notifier) {
            val rare = runCatching { mesures.couverture().tranches.firstOrNull { it.index == tranche }?.rare }.getOrNull() ?: false
            notifier(s, rare)
        }
    }
}
