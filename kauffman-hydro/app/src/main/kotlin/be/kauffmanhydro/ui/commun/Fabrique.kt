package be.kauffmanhydro.ui.commun

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import be.kauffmanhydro.Conteneur
import be.kauffmanhydro.HydroApp

@Composable
fun conteneur(): Conteneur = (LocalContext.current.applicationContext as HydroApp).conteneur

/** ViewModel construit avec le conteneur de dépendances. */
@Composable
inline fun <reified VM : ViewModel> vueModele(cle: String? = null, crossinline creer: (Conteneur) -> VM): VM {
    val c = conteneur()
    return viewModel(key = cle, factory = viewModelFactory { initializer { creer(c) } })
}
