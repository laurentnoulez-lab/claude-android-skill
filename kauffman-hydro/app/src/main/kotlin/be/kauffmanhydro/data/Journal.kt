package be.kauffmanhydro.data

import be.kauffmanhydro.data.db.JournalDao
import be.kauffmanhydro.data.db.JournalEntite

/** Types d'événements tracés (journal consultable dans l'application et exporté avec les sauvegardes). */
object TypeJournal {
    const val MESURE = "Mesure"
    const val ZERO_REGLE = "Zéro règle"
    const val ZERO_STATION = "Zéro station"
    const val CORRECTION = "Correction de zéro"
    const val STATION = "Station"
    const val RELECTURE = "Relecture SPW"
    const val RATTRAPAGE = "Rattrapage"
    const val EXPORT = "Export"
    const val SAUVEGARDE = "Sauvegarde"
    const val REGLAGES = "Réglages"
}

class Journal(private val dao: JournalDao, private val horloge: () -> Long = System::currentTimeMillis) {
    suspend fun ecrire(type: String, objet: String, detail: String) {
        dao.inserer(JournalEntite(instant = horloge(), type = type, objet = objet, detail = detail))
    }
}
