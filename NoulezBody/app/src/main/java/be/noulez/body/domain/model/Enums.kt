package be.noulez.body.domain.model

/** Groupes musculaires du registre d'exercices. */
enum class MuscleGroup {
    CHEST, BACK, SHOULDERS, BICEPS, TRICEPS, FOREARMS, ABS,
    QUADRICEPS, HAMSTRINGS, GLUTES, CALVES, CARDIO, FULL_BODY, OTHER,
}

/** Équipement utilisé par un exercice. */
enum class Equipment { BARBELL, DUMBBELL, MACHINE, CABLE, BODYWEIGHT, KETTLEBELL, BAND, OTHER }

/** Mesure d'un exercice : répétitions ou durée (ex. gainage). */
enum class MeasureType { REPS, DURATION }

enum class WorkoutStatus { IN_PROGRESS, COMPLETED, ABANDONED }

enum class Sex { MALE, FEMALE, OTHER }

/** Comportement des suggestions de progression. */
enum class SuggestionMode { AUTO_APPLY, DISPLAY_ONLY }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Une série de travail peut recevoir un lest si l'exercice le permet. */
fun allowsAddedLoad(isBodyweight: Boolean, equipment: Equipment, muscleGroup: MuscleGroup): Boolean =
    muscleGroup != MuscleGroup.CARDIO && (isBodyweight || equipment != Equipment.BODYWEIGHT)

/** Incrément de charge par défaut selon l'équipement (modifiable par exercice). */
fun defaultIncrementFor(
    equipment: Equipment,
    barbellKg: Double,
    dumbbellKg: Double,
    machineKg: Double,
): Double = when (equipment) {
    Equipment.BARBELL -> barbellKg
    Equipment.DUMBBELL -> dumbbellKg
    Equipment.MACHINE, Equipment.CABLE -> machineKg
    Equipment.KETTLEBELL -> 4.0
    Equipment.BAND -> 1.0
    Equipment.BODYWEIGHT, Equipment.OTHER -> 2.5
}
