package be.kauffmanhydro

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import be.kauffmanhydro.data.dataStoreReglages
import be.kauffmanhydro.core.Temps
import be.kauffmanhydro.data.BilanCollecte
import be.kauffmanhydro.data.DepotMesures
import be.kauffmanhydro.data.DepotReglages
import be.kauffmanhydro.data.DepotStations
import be.kauffmanhydro.data.DepotZeros
import be.kauffmanhydro.data.Journal
import be.kauffmanhydro.data.ServiceCollecte
import be.kauffmanhydro.data.ServiceExport
import be.kauffmanhydro.data.ServiceSauvegarde
import be.kauffmanhydro.data.TypeCollecte
import be.kauffmanhydro.data.db.BaseHydro
import be.kauffmanhydro.data.reseau.ClientKiwis
import be.kauffmanhydro.data.reseau.SourceKiwis
import be.kauffmanhydro.notif.Notificateur
import be.kauffmanhydro.travail.Planification
import be.kauffmanhydro.widget.WidgetHydro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Injection de dépendances manuelle (une instance par processus).
 * Les paramètres facultatifs permettent aux tests de fournir une base en mémoire, une source KiWIS simulée et une horloge.
 */
class Conteneur(
    val app: Application,
    kiwisFourni: SourceKiwis? = null,
    baseFournie: BaseHydro? = null,
    dataStoreFourni: DataStore<Preferences>? = null,
    val horloge: () -> Long = System::currentTimeMillis,
) {
    val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val base: BaseHydro by lazy { baseFournie ?: BaseHydro.ouvrir(app) }
    val reglages by lazy { DepotReglages(dataStoreFourni ?: app.dataStoreReglages) }
    val journal by lazy { Journal(base.journal(), horloge) }
    val kiwis: SourceKiwis by lazy { kiwisFourni ?: ClientKiwis() }
    val stations by lazy { DepotStations(base, kiwis, reglages, journal, horloge) }
    val mesures by lazy { DepotMesures(app, base, reglages, journal, horloge) }
    val zeros by lazy { DepotZeros(base, mesures, journal, horloge) }
    val notificateur by lazy { Notificateur(app) }
    val export by lazy { ServiceExport(base, mesures, reglages, journal, horloge) }
    val sauvegarde by lazy {
        ServiceSauvegarde(base, reglages, journal, mesures.dossierPhotos, java.io.File(app.filesDir, "travail").apply { mkdirs() }, horloge)
    }
    val service by lazy {
        ServiceCollecte(
            stations, mesures, reglages,
            notifier = { s, rare -> notificateur.aMesurer(s, rare) },
            notificationsAutorisees = { notificateur.autorisees() },
            majWidget = { WidgetHydro.majTous(app) },
            horloge = horloge,
        )
    }

    private val _collecteManuelle = MutableStateFlow(false)
    val collecteManuelle: StateFlow<Boolean> = _collecteManuelle.asStateFlow()
    private val _dernierBilan = MutableStateFlow<BilanCollecte?>(null)
    val dernierBilan: StateFlow<BilanCollecte?> = _dernierBilan.asStateFlow()

    /** Collecte immédiate demandée depuis l'application (même verrou que la collecte en arrière-plan). */
    fun collecterMaintenant(type: TypeCollecte = TypeCollecte.MANUELLE) {
        if (_collecteManuelle.value) return
        _collecteManuelle.value = true
        portee.launch {
            try {
                val b = service.executer(type, maxBlocs = 8, budgetMs = 3 * Temps.MINUTE)
                _dernierBilan.value = b
                if (b.rattrapageRestant) Planification.rattrapage(app, enchainer = false)
            } finally {
                _collecteManuelle.value = false
            }
        }
    }
}
