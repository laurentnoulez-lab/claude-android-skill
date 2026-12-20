package be.noulez.body.domain.model

/** Réglages utilisateur (persistés via DataStore). */
data class AppSettings(
    val defaultRestBetweenSetsSec: Int = 60,
    val defaultRestBetweenExercisesSec: Int = 60,
    val incrementBarbellKg: Double = 2.5,
    val incrementDumbbellKg: Double = 1.0,
    val incrementMachineKg: Double = 2.5,
    val suggestionMode: SuggestionMode = SuggestionMode.AUTO_APPLY,
    val restReductionEnabled: Boolean = false,
    val restFloorSec: Int = 30,
    val durationAddLoadEnabled: Boolean = true,
    val deloadEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val timerSound: Boolean = true,
    val timerVibration: Boolean = true,
    val keepScreenOn: Boolean = true,
    val activeProgramId: Long? = null,
    /** Date de la dernière sauvegarde complète enregistrée ou envoyée (rappel dans les réglages). */
    val lastBackupAt: Long? = null,
)
