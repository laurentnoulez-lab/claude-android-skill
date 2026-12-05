package be.kauffmanhydro

import android.app.Application
import be.kauffmanhydro.travail.Planification
import kotlinx.coroutines.launch

open class HydroApp : Application() {
    lateinit var conteneur: Conteneur
        private set

    override fun onCreate() {
        super.onCreate()
        conteneur = creerConteneur()
        demarrer()
    }

    protected open fun creerConteneur(): Conteneur = Conteneur(this)

    /** Canal de notification et collecte périodique (conservée si déjà planifiée). */
    protected open fun demarrer() {
        conteneur.notificateur.creerCanaux()
        conteneur.portee.launch {
            runCatching {
                val r = conteneur.reglages.actuels()
                Planification.planifier(this@HydroApp, r.periodeCollecteMin, remplacer = false)
            }
        }
    }
}
