package be.noulez.body.ui.format

import androidx.annotation.StringRes
import be.noulez.body.R
import be.noulez.body.domain.calc.BmiCategory
import be.noulez.body.domain.calc.RecordType
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.Sex
import be.noulez.body.domain.model.ThemeMode

@get:StringRes
val MuscleGroup.labelRes: Int
    get() = when (this) {
        MuscleGroup.CHEST -> R.string.muscle_chest
        MuscleGroup.BACK -> R.string.muscle_back
        MuscleGroup.SHOULDERS -> R.string.muscle_shoulders
        MuscleGroup.BICEPS -> R.string.muscle_biceps
        MuscleGroup.TRICEPS -> R.string.muscle_triceps
        MuscleGroup.FOREARMS -> R.string.muscle_forearms
        MuscleGroup.ABS -> R.string.muscle_abs
        MuscleGroup.QUADRICEPS -> R.string.muscle_quadriceps
        MuscleGroup.HAMSTRINGS -> R.string.muscle_hamstrings
        MuscleGroup.GLUTES -> R.string.muscle_glutes
        MuscleGroup.CALVES -> R.string.muscle_calves
        MuscleGroup.CARDIO -> R.string.muscle_cardio
        MuscleGroup.FULL_BODY -> R.string.muscle_full_body
        MuscleGroup.OTHER -> R.string.muscle_other
    }

@get:StringRes
val Equipment.labelRes: Int
    get() = when (this) {
        Equipment.BARBELL -> R.string.equipment_barbell
        Equipment.DUMBBELL -> R.string.equipment_dumbbell
        Equipment.MACHINE -> R.string.equipment_machine
        Equipment.CABLE -> R.string.equipment_cable
        Equipment.BODYWEIGHT -> R.string.equipment_bodyweight
        Equipment.KETTLEBELL -> R.string.equipment_kettlebell
        Equipment.BAND -> R.string.equipment_band
        Equipment.OTHER -> R.string.equipment_other
    }

@get:StringRes
val MeasureType.labelRes: Int
    get() = when (this) {
        MeasureType.REPS -> R.string.measure_reps
        MeasureType.DURATION -> R.string.measure_duration
    }

@get:StringRes
val Sex.labelRes: Int
    get() = when (this) {
        Sex.MALE -> R.string.sex_male
        Sex.FEMALE -> R.string.sex_female
        Sex.OTHER -> R.string.sex_other
    }

@get:StringRes
val BmiCategory.labelRes: Int
    get() = when (this) {
        BmiCategory.UNDERWEIGHT -> R.string.bmi_underweight
        BmiCategory.NORMAL -> R.string.bmi_normal
        BmiCategory.OVERWEIGHT -> R.string.bmi_overweight
        BmiCategory.OBESE -> R.string.bmi_obese
    }

@get:StringRes
val RecordType.labelRes: Int
    get() = when (this) {
        RecordType.MAX_WEIGHT -> R.string.record_max_weight
        RecordType.ESTIMATED_1RM -> R.string.record_1rm
        RecordType.SET_VOLUME -> R.string.record_set_volume
        RecordType.DURATION -> R.string.record_duration
    }

@get:StringRes
val ThemeMode.labelRes: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
    }
