package be.kauffmanhydro.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import be.kauffmanhydro.ui.accueil.RouteAccueil
import be.kauffmanhydro.ui.commun.IconesHydro
import be.kauffmanhydro.ui.couverture.RouteCouverture
import be.kauffmanhydro.ui.export.RouteExport
import be.kauffmanhydro.ui.graphique.RouteGraphique
import be.kauffmanhydro.ui.journal.RouteJournal
import be.kauffmanhydro.ui.mesures.RouteDetailMesure
import be.kauffmanhydro.ui.mesures.RouteListeMesures
import be.kauffmanhydro.ui.mesures.RouteSaisie
import be.kauffmanhydro.ui.reglages.RouteBatterie
import be.kauffmanhydro.ui.reglages.RouteReglages
import be.kauffmanhydro.ui.stations.RouteStations
import be.kauffmanhydro.ui.zeros.RouteZeros
import kotlinx.coroutines.flow.first

object Routes {
    const val ACCUEIL = "accueil"
    const val MESURES = "mesures"
    const val GRAPHIQUE = "graphique"
    const val COUVERTURE = "couverture"
    const val SAISIE = "saisie?id={id}"
    const val NOUVELLE = "saisie"
    const val DETAIL = "mesure/{id}"
    const val ZEROS = "zeros"
    /** Motif de la route Zéros : `nouveau=REGLE` ouvre directement la création, `depuis` pré-remplit la date de validité. */
    const val ZEROS_ARGS = "zeros?nouveau={nouveau}&depuis={depuis}"
    const val STATIONS = "stations"
    const val EXPORT = "export"
    const val JOURNAL = "journal"
    const val REGLAGES = "reglages"
    const val BATTERIE = "batterie"

    fun detail(id: String) = "mesure/$id"
    fun modifier(id: String) = "saisie?id=$id"
    fun nouveauZeroRegle(depuis: Long) = "zeros?nouveau=REGLE&depuis=$depuis"
}

private data class Onglet(val route: String, val libelle: String, val icone: ImageVector)

private val ONGLETS = listOf(
    Onglet(Routes.ACCUEIL, "Accueil", Icons.Filled.Home),
    Onglet(Routes.MESURES, "Mesures", Icons.AutoMirrored.Filled.List),
    Onglet(Routes.GRAPHIQUE, "Graphique", IconesHydro.Nuage),
    Onglet(Routes.COUVERTURE, "Couverture", IconesHydro.Barres),
)

private val MENU = listOf(
    Routes.ZEROS to "Zéros (règle et stations)",
    Routes.STATIONS to "Stations, collectes, anomalies",
    Routes.EXPORT to "Export Excel et sauvegarde",
    Routes.JOURNAL to "Journal",
    Routes.REGLAGES to "Réglages",
    Routes.BATTERIE to "Batterie et arrière-plan",
)

private fun titre(route: String?): String = when (route) {
    Routes.ACCUEIL, null -> "Hydro Kauffman"
    Routes.MESURES -> "Mesures de terrain"
    Routes.GRAPHIQUE -> "Loi de passage"
    Routes.COUVERTURE -> "Couverture des niveaux"
    Routes.SAISIE -> "Mesure"
    Routes.DETAIL -> "Détail de la mesure"
    Routes.ZEROS_ARGS -> "Zéros (règle et stations)"
    else -> MENU.firstOrNull { it.first == route }?.second ?: "Hydro Kauffman"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppHydro(destinationDemandee: String?, onDestinationTraitee: () -> Unit, nav: NavHostController = rememberNavController()) {
    LaunchedEffect(destinationDemandee) {
        destinationDemandee?.let {
            // Ouverture depuis le widget ou une notification : attendre que le graphe de navigation soit en place.
            nav.currentBackStackEntryFlow.first()
            nav.navigate(it) { launchSingleTop = true }
            onDestinationTraitee()
        }
    }
    val entree by nav.currentBackStackEntryAsState()
    val route = entree?.destination?.route
    val principale = ONGLETS.any { it.route == route } || route == null
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(titre(route)) },
                navigationIcon = {
                    if (!principale) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MENU.forEach { (r, l) ->
                            DropdownMenuItem(text = { Text(l) }, onClick = { menu = false; nav.navigate(r) { launchSingleTop = true } })
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (principale) NavigationBar {
                ONGLETS.forEach { o ->
                    NavigationBarItem(
                        selected = route == o.route,
                        onClick = {
                            nav.navigate(o.route) {
                                popUpTo(Routes.ACCUEIL) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(o.icone, null) },
                        label = { Text(o.libelle) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (route == Routes.MESURES) {
                ExtendedFloatingActionButton(onClick = { nav.navigate(Routes.NOUVELLE) }, icon = { Icon(Icons.Filled.Add, contentDescription = "Nouvelle mesure") }, text = { Text("Nouvelle mesure") })
            }
        },
    ) { marges ->
        NavHost(nav, startDestination = Routes.ACCUEIL, modifier = Modifier.padding(marges)) {
            composable(Routes.ACCUEIL) {
                RouteAccueil(
                    onNouvelleMesure = { nav.navigate(Routes.NOUVELLE) },
                    onStations = { nav.navigate(Routes.STATIONS) },
                    onBatterie = { nav.navigate(Routes.BATTERIE) },
                    onZeros = { nav.navigate(Routes.ZEROS) },
                )
            }
            composable(Routes.MESURES) { RouteListeMesures(onOuvrir = { nav.navigate(Routes.detail(it)) }) }
            composable(Routes.GRAPHIQUE) { RouteGraphique(onOuvrirMesure = { nav.navigate(Routes.detail(it)) }) }
            composable(Routes.COUVERTURE) { RouteCouverture() }
            composable(
                Routes.SAISIE,
                arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
            ) { e ->
                RouteSaisie(
                    idMesure = e.arguments?.getString("id"),
                    onTermine = { id -> nav.navigate(Routes.detail(id)) { popUpTo(Routes.SAISIE) { inclusive = true } } },
                    onZeros = { instant -> nav.navigate(Routes.nouveauZeroRegle(instant)) },
                )
            }
            composable(Routes.DETAIL, arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                val id = e.arguments?.getString("id") ?: return@composable
                RouteDetailMesure(id, onModifier = { nav.navigate(Routes.modifier(id)) }, onSupprimee = { nav.popBackStack() })
            }
            composable(
                Routes.ZEROS_ARGS,
                arguments = listOf(
                    navArgument("nouveau") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("depuis") { type = NavType.LongType; defaultValue = -1L },
                ),
            ) { e ->
                val depuis = e.arguments?.getLong("depuis")?.takeIf { it >= 0 }
                RouteZeros(
                    nouveauRegle = e.arguments?.getString("nouveau") == "REGLE",
                    depuis = depuis,
                    onCreeDepuisMesure = { nav.popBackStack() },
                )
            }
            composable(Routes.STATIONS) { RouteStations() }
            composable(Routes.EXPORT) { RouteExport() }
            composable(Routes.JOURNAL) { RouteJournal() }
            composable(Routes.REGLAGES) { RouteReglages(onBatterie = { nav.navigate(Routes.BATTERIE) }) }
            composable(Routes.BATTERIE) { RouteBatterie() }
        }
    }
}
