package be.noulez.body.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import be.noulez.body.domain.model.AppSettings
import be.noulez.body.domain.model.SuggestionMode
import be.noulez.body.domain.model.ThemeMode
import be.noulez.body.domain.progression.ProgressionConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val restSets = intPreferencesKey("rest_between_sets_sec")
        val restExercises = intPreferencesKey("rest_between_exercises_sec")
        val incBarbell = doublePreferencesKey("increment_barbell_kg")
        val incDumbbell = doublePreferencesKey("increment_dumbbell_kg")
        val incMachine = doublePreferencesKey("increment_machine_kg")
        val suggestionMode = stringPreferencesKey("suggestion_mode")
        val restReduction = booleanPreferencesKey("rest_reduction_enabled")
        val restFloor = intPreferencesKey("rest_floor_sec")
        val durationAddLoad = booleanPreferencesKey("duration_add_load")
        val deload = booleanPreferencesKey("deload_enabled")
        val theme = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val timerSound = booleanPreferencesKey("timer_sound")
        val timerVibration = booleanPreferencesKey("timer_vibration")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val activeProgram = longPreferencesKey("active_program_id")
        val lastBackup = longPreferencesKey("last_backup_at")
    }

    val settings: Flow<AppSettings> = dataStore.data.map { it.toSettings() }

    private fun Preferences.toSettings(): AppSettings {
        val p = this
        val d = AppSettings()
        return AppSettings(
            defaultRestBetweenSetsSec = p[Keys.restSets] ?: d.defaultRestBetweenSetsSec,
            defaultRestBetweenExercisesSec = p[Keys.restExercises] ?: d.defaultRestBetweenExercisesSec,
            incrementBarbellKg = p[Keys.incBarbell] ?: d.incrementBarbellKg,
            incrementDumbbellKg = p[Keys.incDumbbell] ?: d.incrementDumbbellKg,
            incrementMachineKg = p[Keys.incMachine] ?: d.incrementMachineKg,
            suggestionMode = p[Keys.suggestionMode]?.let { runCatching { SuggestionMode.valueOf(it) }.getOrNull() } ?: d.suggestionMode,
            restReductionEnabled = p[Keys.restReduction] ?: d.restReductionEnabled,
            restFloorSec = p[Keys.restFloor] ?: d.restFloorSec,
            durationAddLoadEnabled = p[Keys.durationAddLoad] ?: d.durationAddLoadEnabled,
            deloadEnabled = p[Keys.deload] ?: d.deloadEnabled,
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = p[Keys.dynamicColor] ?: d.dynamicColor,
            timerSound = p[Keys.timerSound] ?: d.timerSound,
            timerVibration = p[Keys.timerVibration] ?: d.timerVibration,
            keepScreenOn = p[Keys.keepScreenOn] ?: d.keepScreenOn,
            activeProgramId = p[Keys.activeProgram],
            lastBackupAt = p[Keys.lastBackup],
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { p ->
            val current = p.toSettings()
            val n = transform(current)
            p[Keys.restSets] = n.defaultRestBetweenSetsSec
            p[Keys.restExercises] = n.defaultRestBetweenExercisesSec
            p[Keys.incBarbell] = n.incrementBarbellKg
            p[Keys.incDumbbell] = n.incrementDumbbellKg
            p[Keys.incMachine] = n.incrementMachineKg
            p[Keys.suggestionMode] = n.suggestionMode.name
            p[Keys.restReduction] = n.restReductionEnabled
            p[Keys.restFloor] = n.restFloorSec
            p[Keys.durationAddLoad] = n.durationAddLoadEnabled
            p[Keys.deload] = n.deloadEnabled
            p[Keys.theme] = n.themeMode.name
            p[Keys.dynamicColor] = n.dynamicColor
            p[Keys.timerSound] = n.timerSound
            p[Keys.timerVibration] = n.timerVibration
            p[Keys.keepScreenOn] = n.keepScreenOn
            val active = n.activeProgramId
            if (active == null) p.remove(Keys.activeProgram) else p[Keys.activeProgram] = active
            val backup = n.lastBackupAt
            if (backup == null) p.remove(Keys.lastBackup) else p[Keys.lastBackup] = backup
        }
    }
}

fun AppSettings.toProgressionConfig() = ProgressionConfig(
    restReductionEnabled = restReductionEnabled,
    restFloorSec = restFloorSec,
    durationAddLoadEnabled = durationAddLoadEnabled,
    deloadEnabled = deloadEnabled,
)
