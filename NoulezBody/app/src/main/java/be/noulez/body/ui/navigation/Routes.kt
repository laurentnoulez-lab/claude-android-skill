package be.noulez.body.ui.navigation

import kotlinx.serialization.Serializable

// Destinations de premier niveau (barre inférieure)
@Serializable data object HomeRoute
@Serializable data object ProgramsRoute
@Serializable data object ExercisesRoute
@Serializable data object BodyRoute
@Serializable data object StatsRoute

// Destinations secondaires
@Serializable data class ProgramDetailRoute(val programId: Long)
@Serializable data class SessionEditorRoute(val sessionId: Long)
@Serializable data class ExerciseDetailRoute(val exerciseId: Long)
@Serializable data class ActiveWorkoutRoute(val workoutId: Long)
@Serializable data class WorkoutSummaryRoute(val workoutId: Long)
@Serializable data object HistoryRoute
@Serializable data class WorkoutLogDetailRoute(val workoutId: Long)
@Serializable data object SettingsRoute
@Serializable data object AboutRoute
@Serializable data object ChangelogRoute
