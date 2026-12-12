package be.noulez.body.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.Equipment.BARBELL
import be.noulez.body.domain.model.Equipment.BODYWEIGHT
import be.noulez.body.domain.model.Equipment.CABLE
import be.noulez.body.domain.model.Equipment.DUMBBELL
import be.noulez.body.domain.model.Equipment.MACHINE
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MuscleGroup
import be.noulez.body.domain.model.MuscleGroup.ABS
import be.noulez.body.domain.model.MuscleGroup.BACK
import be.noulez.body.domain.model.MuscleGroup.BICEPS
import be.noulez.body.domain.model.MuscleGroup.CALVES
import be.noulez.body.domain.model.MuscleGroup.CARDIO
import be.noulez.body.domain.model.MuscleGroup.CHEST
import be.noulez.body.domain.model.MuscleGroup.FOREARMS
import be.noulez.body.domain.model.MuscleGroup.GLUTES
import be.noulez.body.domain.model.MuscleGroup.HAMSTRINGS
import be.noulez.body.domain.model.MuscleGroup.QUADRICEPS
import be.noulez.body.domain.model.MuscleGroup.SHOULDERS
import be.noulez.body.domain.model.MuscleGroup.TRICEPS

/** Jeu initial d'exercices courants (modifiables et supprimables tant qu'ils n'ont pas d'historique). */
object SeedData {
    data class SeedExercise(
        val name: String,
        val muscle: MuscleGroup,
        val equipment: Equipment,
        val increment: Double,
        val bodyweight: Boolean = false,
        val measure: MeasureType = MeasureType.REPS,
    )

    val exercises: List<SeedExercise> = listOf(
        SeedExercise("Développé couché", CHEST, BARBELL, 2.5),
        SeedExercise("Développé incliné aux haltères", CHEST, DUMBBELL, 1.0),
        SeedExercise("Écarté à la poulie", CHEST, CABLE, 2.5),
        SeedExercise("Pompes", CHEST, BODYWEIGHT, 2.5, bodyweight = true),
        SeedExercise("Dips", TRICEPS, BODYWEIGHT, 2.5, bodyweight = true),
        SeedExercise("Squat", QUADRICEPS, BARBELL, 2.5),
        SeedExercise("Presse à cuisses", QUADRICEPS, MACHINE, 2.5),
        SeedExercise("Fentes aux haltères", QUADRICEPS, DUMBBELL, 1.0),
        SeedExercise("Leg extension", QUADRICEPS, MACHINE, 2.5),
        SeedExercise("Leg curl", HAMSTRINGS, MACHINE, 2.5),
        SeedExercise("Soulevé de terre", BACK, BARBELL, 2.5),
        SeedExercise("Soulevé de terre roumain", HAMSTRINGS, BARBELL, 2.5),
        SeedExercise("Hip thrust", GLUTES, BARBELL, 2.5),
        SeedExercise("Mollets debout", CALVES, MACHINE, 2.5),
        SeedExercise("Mollets assis", CALVES, MACHINE, 2.5),
        SeedExercise("Rowing barre", BACK, BARBELL, 2.5),
        SeedExercise("Rowing haltère unilatéral", BACK, DUMBBELL, 1.0),
        SeedExercise("Tractions", BACK, BODYWEIGHT, 2.5, bodyweight = true),
        SeedExercise("Tirage vertical à la poulie", BACK, CABLE, 2.5),
        SeedExercise("Tirage horizontal à la poulie", BACK, CABLE, 2.5),
        SeedExercise("Développé militaire", SHOULDERS, BARBELL, 2.5),
        SeedExercise("Développé épaules aux haltères", SHOULDERS, DUMBBELL, 1.0),
        SeedExercise("Élévations latérales", SHOULDERS, DUMBBELL, 1.0),
        SeedExercise("Face pull", SHOULDERS, CABLE, 2.5),
        SeedExercise("Curl biceps à la barre", BICEPS, BARBELL, 2.5),
        SeedExercise("Curl biceps aux haltères", BICEPS, DUMBBELL, 1.0),
        SeedExercise("Curl marteau", FOREARMS, DUMBBELL, 1.0),
        SeedExercise("Extension triceps à la poulie", TRICEPS, CABLE, 2.5),
        SeedExercise("Barre au front", TRICEPS, BARBELL, 2.5),
        SeedExercise("Crunch", ABS, BODYWEIGHT, 2.5, bodyweight = true),
        SeedExercise("Relevés de jambes suspendu", ABS, BODYWEIGHT, 2.5, bodyweight = true),
        SeedExercise("Gainage (planche)", ABS, BODYWEIGHT, 2.5, bodyweight = true, measure = MeasureType.DURATION),
        SeedExercise("Gainage latéral", ABS, BODYWEIGHT, 2.5, bodyweight = true, measure = MeasureType.DURATION),
        SeedExercise("Marche du fermier", FOREARMS, DUMBBELL, 1.0, measure = MeasureType.DURATION),
        SeedExercise("Rameur", CARDIO, MACHINE, 2.5, measure = MeasureType.DURATION),
    )

    /** Insertion SQL brute, appelée une seule fois à la création de la base. */
    fun insertInto(db: SupportSQLiteDatabase, now: Long = System.currentTimeMillis()) {
        exercises.forEach { e ->
            db.execSQL(
                """
                INSERT INTO exercises (name, muscleGroup, equipment, measureType, weightIncrementKg,
                  isBodyweight, maxWeightKg, notes, archived, createdAt)
                VALUES (?, ?, ?, ?, ?, ?, NULL, '', 0, ?)
                """.trimIndent(),
                arrayOf<Any>(e.name, e.muscle.name, e.equipment.name, e.measure.name, e.increment, if (e.bodyweight) 1 else 0, now),
            )
        }
    }
}
