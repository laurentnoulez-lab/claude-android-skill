package be.kauffmanhydro

import android.app.Application
import be.kauffmanhydro.travail.Planification
import kotlinx.coroutines.launch

class HydroApp : Application() {
    lateinit var conteneur: Conteneur
        private set

    override fun onCreate() {
        super.onCreate()
        conteneur = Conteneur(this)
        conteneur.notificateur.creerCanaux()
        conteneur.portee.launch {
            val r = conteneur.reglages.actuels()
            Planification.planifier(this@HydroApp, r.periodeCollecteMin, remplacer = false)
        }
    }
}
