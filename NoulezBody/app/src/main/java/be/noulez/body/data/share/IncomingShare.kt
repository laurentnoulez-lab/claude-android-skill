package be.noulez.body.data.share

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Relais du fichier d'entraînement reçu d'une autre application (« Ouvrir avec », « Partager vers »)
 * jusqu'à l'écran des entraînements, qui le lit puis le consomme.
 */
@Singleton
class IncomingShare @Inject constructor() {
    private val _uri = MutableStateFlow<Uri?>(null)
    val uri: StateFlow<Uri?> = _uri

    fun offer(uri: Uri) { _uri.value = uri }

    fun consume(): Uri? = _uri.getAndUpdate { null }
}
