package be.noulez.body.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MonitorWeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import be.noulez.body.R
import be.noulez.body.ui.about.AboutScreen
import be.noulez.body.ui.about.ChangelogScreen
import be.noulez.body.ui.body.BodyScreen
import be.noulez.body.ui.components.LocalSnackbarHostState
import be.noulez.body.ui.exercises.ExerciseDetailScreen
import be.noulez.body.ui.exercises.ExerciseListScreen
import be.noulez.body.ui.history.HistoryScreen
import be.noulez.body.ui.history.WorkoutLogDetailScreen
import be.noulez.body.ui.home.HomeScreen
import be.noulez.body.ui.programs.ProgramDetailScreen
import be.noulez.body.ui.programs.ProgramListScreen
import be.noulez.body.ui.programs.SessionEditorScreen
import be.noulez.body.ui.settings.SettingsScreen
import be.noulez.body.ui.stats.StatsScreen
import be.noulez.body.ui.workout.ActiveWorkoutScreen
import be.noulez.body.ui.workout.WorkoutSummaryScreen
import kotlin.reflect.KClass

private data class TopLevel(val route: Any, val routeClass: KClass<*>, @param:StringRes val label: Int, val icon: ImageVector)

private val topLevels = listOf(
    TopLevel(HomeRoute, HomeRoute::class, R.string.nav_home, Icons.Filled.Home),
    TopLevel(ProgramsRoute, ProgramsRoute::class, R.string.nav_programs, Icons.Filled.EventNote),
    TopLevel(ExercisesRoute, ExercisesRoute::class, R.string.nav_exercises, Icons.Filled.FitnessCenter),
    TopLevel(BodyRoute, BodyRoute::class, R.string.nav_body, Icons.Filled.MonitorWeight),
    TopLevel(StatsRoute, StatsRoute::class, R.string.nav_stats, Icons.Filled.Insights),
)

/** Navigation vers un onglet : une seule instance par onglet, état conservé. */
private fun NavHostController.navigateTopLevel(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun NoulezApp(
    hasIncomingFile: Boolean = false,
    openWorkoutId: Long? = null,
    onWorkoutOpened: () -> Unit = {},
    openStats: Boolean = false,
    onStatsOpened: () -> Unit = {},
) {
    val nav = rememberNavController()
    // Notification du minuteur : retour direct sur la séance en cours (sur l'exercice courant).
    LaunchedEffect(openWorkoutId) {
        if (openWorkoutId != null) {
            nav.navigate(ActiveWorkoutRoute(openWorkoutId)) { launchSingleTop = true }
            onWorkoutOpened()
        }
    }
    // Widget Statistiques : ouverture de l'onglet.
    LaunchedEffect(openStats) {
        if (openStats) {
            nav.navigateTopLevel(StatsRoute)
            onStatsOpened()
        }
    }
    // Fichier d'entraînement reçu : l'écran des entraînements le lit et propose l'import.
    LaunchedEffect(hasIncomingFile) { if (hasIncomingFile) nav.navigateTopLevel(ProgramsRoute) }
    val snackbar = remember { SnackbarHostState() }
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBottomBar = topLevels.any { t -> destination?.hierarchy?.any { it.hasRoute(t.routeClass) } == true }

    CompositionLocalProvider(LocalSnackbarHostState provides snackbar) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar {
                        topLevels.forEach { t ->
                            val selected = destination?.hierarchy?.any { it.hasRoute(t.routeClass) } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { nav.navigateTopLevel(t.route) },
                                icon = { Icon(t.icon, null) },
                                label = {
                                    // Taille ajustée automatiquement : « Entraînements » reste lisible en entier sur écran étroit.
                                    BasicText(
                                        stringResource(t.label), maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium.copy(color = LocalContentColor.current, letterSpacing = 0.sp),
                                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 12.sp, stepSize = 0.25.sp),
                                    )
                                },
                            )
                        }
                    }
                }
            },
        ) { inner ->
            // Seul le retrait du bas est appliqué ici : chaque écran gère sa barre supérieure.
            val bottom = PaddingValues(bottom = inner.calculateBottomPadding())
            NavHost(
                navController = nav,
                startDestination = HomeRoute,
                modifier = Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom),
            ) {
                composable<HomeRoute> {
                    HomeScreen(
                        onOpenWorkout = { nav.navigate(ActiveWorkoutRoute(it)) { launchSingleTop = true } },
                        onOpenPrograms = { nav.navigateTopLevel(ProgramsRoute) },
                        onOpenHistory = { nav.navigate(HistoryRoute) },
                        onOpenWorkoutDetail = { nav.navigate(WorkoutLogDetailRoute(it)) },
                        onOpenBody = { nav.navigateTopLevel(BodyRoute) },
                        onSettings = { nav.navigate(SettingsRoute) },
                        onAbout = { nav.navigate(AboutRoute) },
                    )
                }
                composable<ProgramsRoute> {
                    ProgramListScreen(onOpen = { nav.navigate(ProgramDetailRoute(it)) }, onHistory = { nav.navigate(HistoryRoute) })
                }
                composable<ExercisesRoute> { ExerciseListScreen(onOpen = { nav.navigate(ExerciseDetailRoute(it)) }) }
                composable<BodyRoute> { BodyScreen() }
                composable<StatsRoute> { StatsScreen(onOpenExercise = { nav.navigate(ExerciseDetailRoute(it)) }) }

                composable<ProgramDetailRoute> {
                    ProgramDetailScreen(
                        onBack = { nav.popBackStack() },
                        onEditSession = { nav.navigate(SessionEditorRoute(it)) },
                        onOpenWorkout = { nav.navigate(ActiveWorkoutRoute(it)) { launchSingleTop = true } },
                    )
                }
                composable<SessionEditorRoute> {
                    SessionEditorScreen(
                        onBack = { nav.popBackStack() },
                        onOpenWorkout = { nav.navigate(ActiveWorkoutRoute(it)) { launchSingleTop = true } },
                        onOpenExercise = { nav.navigate(ExerciseDetailRoute(it)) },
                    )
                }
                composable<ExerciseDetailRoute> { ExerciseDetailScreen(onBack = { nav.popBackStack() }) }
                composable<ActiveWorkoutRoute> { entry ->
                    ActiveWorkoutScreen(
                        // Retire cet écran précisément (et non « le dernier écran ») : un double appel,
                        // p. ex. séance libre vide supprimée, ne peut pas fermer l'accueil.
                        onBack = { nav.popBackStack(entry.destination.id, inclusive = true) },
                        onFinished = { id ->
                            nav.navigate(WorkoutSummaryRoute(id)) { popUpTo(entry.destination.id) { inclusive = true } }
                        },
                        onAbandoned = { nav.popBackStack(entry.destination.id, inclusive = true) },
                    )
                }
                composable<WorkoutSummaryRoute> {
                    WorkoutSummaryScreen(
                        onHome = { nav.navigate(HomeRoute) { popUpTo(HomeRoute) { inclusive = false }; launchSingleTop = true } },
                        onDetail = { nav.navigate(WorkoutLogDetailRoute(it)) },
                    )
                }
                composable<HistoryRoute> {
                    HistoryScreen(onBack = { nav.popBackStack() }, onOpen = { nav.navigate(WorkoutLogDetailRoute(it)) })
                }
                composable<WorkoutLogDetailRoute> { WorkoutLogDetailScreen(onBack = { nav.popBackStack() }) }
                composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }) }
                composable<AboutRoute> { AboutScreen(onBack = { nav.popBackStack() }, onChangelog = { nav.navigate(ChangelogRoute) }) }
                composable<ChangelogRoute> { ChangelogScreen(onBack = { nav.popBackStack() }) }
            }
        }
    }
}
