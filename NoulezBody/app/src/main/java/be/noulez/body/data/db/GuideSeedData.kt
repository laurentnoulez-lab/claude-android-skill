package be.noulez.body.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import be.noulez.body.domain.model.Equipment
import be.noulez.body.domain.model.Equipment.BARBELL
import be.noulez.body.domain.model.Equipment.BODYWEIGHT
import be.noulez.body.domain.model.Equipment.CABLE
import be.noulez.body.domain.model.Equipment.DUMBBELL
import be.noulez.body.domain.model.Equipment.MACHINE
import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.model.MeasureType.DURATION
import be.noulez.body.domain.model.MeasureType.REPS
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
import be.noulez.body.domain.model.MuscleGroup.OTHER
import be.noulez.body.domain.model.MuscleGroup.QUADRICEPS
import be.noulez.body.domain.model.MuscleGroup.SHOULDERS
import be.noulez.body.domain.model.MuscleGroup.TRICEPS
import java.util.Locale

/**
 * Exercices correspondant aux 84 fiches (`assets/guides/exercices.json`, mêmes identifiants) et
 * association des exercices existants. Fiches 1 à 77 : générées depuis le paquet de fiches (1.3.0) ;
 * fiches 78 à 84 : exercices du jeu initial qui n'avaient pas de fiche (1.7.0), voir [ADDED_IN_V4].
 * La cohérence avec le JSON est vérifiée par `ExerciseGuideTest`.
 *
 * Groupe, équipement, mesure et incrément sont une interprétation de chaque fiche (modifiables par
 * l'utilisateur) : voir PROGRESS.md, évolution 1.3.0.
 */
object GuideSeedData {
    data class G(
        val id: String,
        val name: String,
        val muscle: MuscleGroup,
        val equipment: Equipment,
        val measure: MeasureType,
        val bodyweight: Boolean,
        val increment: Double,
    )

    val guides: List<G> = listOf(
        G("01-footing", "Footing", CARDIO, BODYWEIGHT, DURATION, false, 2.5),
        G("02-saut-a-la-corde", "Saut à la corde", CARDIO, Equipment.OTHER, DURATION, false, 2.5),
        G("03-velo", "Vélo", CARDIO, MACHINE, DURATION, false, 2.5),
        G("04-rameur", "Rameur", CARDIO, MACHINE, DURATION, false, 2.5),
        G("05-etirement-du-psoas-et-des-ischio-jambiers", "Étirement du psoas et des ischio-jambiers", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("06-etirement-des-adducteurs-en-fente-laterale", "Étirement des adducteurs en fente latérale", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("07-etirement-des-fessiers-cheville-sur-le-genou", "Étirement des fessiers, cheville sur le genou", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("08-etirement-des-abdominaux", "Étirement des abdominaux", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("09-etirement-de-la-hanche-et-du-bas-du-dos", "Étirement de la hanche et du bas du dos", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("10-etirement-du-quadriceps", "Étirement du quadriceps", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("11-etirement-de-la-bandelette-ilio-tibiale", "Étirement de la bandelette ilio-tibiale", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("12-etirement-du-dos-et-de-l-epaule", "Étirement du dos et de l'épaule", OTHER, BODYWEIGHT, DURATION, false, 2.5),
        G("13-etirement-actif-des-ischio-jambiers", "Étirement actif des ischio-jambiers", OTHER, BODYWEIGHT, REPS, false, 2.5),
        G("14-squat-classique", "Squat classique", QUADRICEPS, BARBELL, REPS, false, 2.5),
        G("15-squat-barre-devant", "Squat barre devant", QUADRICEPS, BARBELL, REPS, false, 2.5),
        G("16-fente-avant", "Fente avant", QUADRICEPS, BODYWEIGHT, REPS, true, 2.5),
        G("17-fente-laterale", "Fente latérale", QUADRICEPS, BODYWEIGHT, REPS, true, 2.5),
        G("18-montee-sur-banc", "Montée sur banc", QUADRICEPS, BODYWEIGHT, REPS, true, 2.5),
        G("19-squat-sur-une-jambe", "Squat sur une jambe", QUADRICEPS, BODYWEIGHT, REPS, true, 2.5),
        G("20-extension-des-pieds", "Extension des pieds", CALVES, BODYWEIGHT, REPS, true, 2.5),
        G("21-abduction-de-la-hanche-a-la-poulie-basse", "Abduction de la hanche à la poulie basse", GLUTES, CABLE, REPS, false, 2.5),
        G("22-elevation-laterale-de-la-cuisse-au-sol", "Élévation latérale de la cuisse au sol", GLUTES, BODYWEIGHT, REPS, false, 2.5),
        G("23-souleve-de-terre-sur-une-jambe", "Soulevé de terre sur une jambe", HAMSTRINGS, DUMBBELL, REPS, false, 1.0),
        G("24-developpe-des-jambes-pointes-exterieures", "Développé des jambes pointes extérieures", QUADRICEPS, MACHINE, REPS, false, 2.5),
        G("25-extension-des-jambes", "Extension des jambes", QUADRICEPS, MACHINE, REPS, false, 2.5),
        G("26-flexion-des-jambes-a-la-machine", "Flexion des jambes à la machine", HAMSTRINGS, MACHINE, REPS, false, 2.5),
        G("27-chaise", "Chaise", QUADRICEPS, BODYWEIGHT, DURATION, true, 2.5),
        G("28-pas-de-patineur", "Pas de patineur", GLUTES, CABLE, REPS, false, 2.5),
        G("29-flexion-des-hanches-sur-un-ballon", "Flexion des hanches sur un ballon", ABS, BODYWEIGHT, REPS, false, 2.5),
        G("30-extension-du-buste", "Extension du buste", BACK, BODYWEIGHT, REPS, true, 2.5),
        G("31-souleve-de-terre-roumain", "Soulevé de terre roumain", HAMSTRINGS, BARBELL, REPS, false, 2.5),
        G("32-tirage-horizontal-avec-haltere", "Tirage horizontal avec haltère", BACK, DUMBBELL, REPS, false, 1.0),
        G("33-tirage-horizontal-a-la-barre", "Tirage horizontal à la barre", BACK, BARBELL, REPS, false, 2.5),
        G("34-souleve-de-terre", "Soulevé de terre", BACK, BARBELL, REPS, false, 2.5),
        G("35-traction-a-la-barre-fixe", "Traction à la barre fixe", BACK, BODYWEIGHT, REPS, true, 2.5),
        G("36-traction-couche", "Traction couché", BACK, BODYWEIGHT, REPS, true, 2.5),
        G("37-pull-over", "Pull-over", BACK, DUMBBELL, REPS, false, 1.0),
        G("38-tirage-poitrine-a-la-poulie-haute", "Tirage-poitrine à la poulie haute", BACK, CABLE, REPS, false, 2.5),
        G("39-tirage-a-la-poulie-basse", "Tirage à la poulie basse", BACK, CABLE, REPS, false, 2.5),
        G("40-tirage-bras-tendus-a-la-poulie-haute", "Tirage bras tendus à la poulie haute", BACK, CABLE, REPS, false, 2.5),
        G("41-abduction-des-bras-a-la-poulie-haute", "Abduction des bras à la poulie haute", BACK, CABLE, REPS, false, 2.5),
        G("42-pompes", "Pompes", CHEST, BODYWEIGHT, REPS, true, 2.5),
        G("43-ecarte-en-appui-sur-les-bras", "Écarté en appui sur les bras", CHEST, BODYWEIGHT, REPS, true, 2.5),
        G("44-ecarte-incline", "Écarté incliné", CHEST, DUMBBELL, REPS, false, 1.0),
        G("45-developpe-couche", "Développé couché", CHEST, BARBELL, REPS, false, 2.5),
        G("46-developpe-incline", "Développé incliné", CHEST, BARBELL, REPS, false, 2.5),
        G("47-repulsion-a-la-machine", "Répulsion à la machine", CHEST, BODYWEIGHT, REPS, true, 2.5),
        G("48-developpe-a-la-machine-specifique", "Développé à la machine spécifique", CHEST, MACHINE, REPS, false, 2.5),
        G("49-rotation-laterale-du-bras", "Rotation latérale du bras", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("50-elevation-laterale-buste-penche-en-avant", "Élévation latérale buste penché en avant", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("51-tirage-vertical-avec-halteres", "Tirage vertical avec haltères", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("52-haussement-d-epaules-avec-halteres", "Haussement d'épaules avec haltères", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("53-developpe-assis-avec-halteres", "Développé assis avec haltères", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("54-elevation-frontale-avec-halteres", "Élévation frontale avec haltères", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("55-elevation-antero-laterale-pouce-vers-le-bas", "Élévation antéro-latérale pouce vers le bas", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("56-elevation-laterale", "Élévation latérale", SHOULDERS, DUMBBELL, REPS, false, 1.0),
        G("57-extension-triceps-couche-a-la-barre", "Extension triceps couché à la barre", TRICEPS, BARBELL, REPS, false, 2.5),
        G("58-repulsion-en-appui-sur-un-banc", "Répulsion en appui sur un banc", TRICEPS, BODYWEIGHT, REPS, true, 2.5),
        G("59-biceps-avec-halteres", "Biceps avec haltères", BICEPS, DUMBBELL, REPS, false, 1.0),
        G("60-biceps-prise-marteau", "Biceps « prise marteau »", BICEPS, DUMBBELL, REPS, false, 1.0),
        G("61-flexion-des-poignets-a-la-barre", "Flexion des poignets à la barre", FOREARMS, BARBELL, REPS, false, 2.5),
        G("62-triceps-buste-penche-en-avant", "Triceps buste penché en avant", TRICEPS, DUMBBELL, REPS, false, 1.0),
        G("63-triceps-a-la-poulie-haute", "Triceps à la poulie haute", TRICEPS, CABLE, REPS, false, 2.5),
        G("64-biceps-a-la-barre", "Biceps à la barre", BICEPS, BARBELL, REPS, false, 2.5),
        G("65-transverses-de-l-abdomen", "Transverses de l'abdomen", ABS, BODYWEIGHT, REPS, false, 2.5),
        G("66-enroulement-vertebral", "Enroulement vertébral", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("67-obliques-en-rotation", "Obliques en rotation", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("68-flexion-laterale-du-buste-sur-ballon", "Flexion latérale du buste sur ballon", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("69-abdominaux-a-la-roue", "Abdominaux à la roue", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("70-releve-de-jambes-suspendu", "Relevé de jambes suspendu", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("71-releve-de-bassin", "Relevé de bassin", ABS, BODYWEIGHT, REPS, true, 2.5),
        G("72-extension-jambe-et-bras-opposes", "Extension jambe et bras opposés", BACK, BODYWEIGHT, REPS, false, 2.5),
        G("73-planche", "Planche", ABS, BODYWEIGHT, DURATION, true, 2.5),
        G("74-planche-laterale", "Planche latérale", ABS, BODYWEIGHT, DURATION, true, 2.5),
        G("75-planche-laterale-bras-tendus-avec-halteres", "Planche latérale bras tendus avec haltères", ABS, DUMBBELL, REPS, false, 1.0),
        G("76-elevation-proprioceptive", "Élévation proprioceptive", ABS, Equipment.OTHER, REPS, false, 1.0),
        G("77-bucheron-a-la-poulie-haute", "Bûcheron à la poulie haute", ABS, CABLE, REPS, false, 2.5),
        // 1.7.0 : même nom et mêmes réglages que l'exercice du jeu initial ([SeedData]).
        G("78-presse-a-cuisses", "Presse à cuisses", QUADRICEPS, MACHINE, REPS, false, 2.5),
        G("79-hip-thrust", "Hip thrust", GLUTES, BARBELL, REPS, false, 2.5),
        G("80-developpe-militaire", "Développé militaire", SHOULDERS, BARBELL, REPS, false, 2.5),
        G("81-face-pull", "Face pull", SHOULDERS, CABLE, REPS, false, 2.5),
        G("82-ecarte-a-la-poulie", "Écarté à la poulie", CHEST, CABLE, REPS, false, 2.5),
        G("83-mollets-assis", "Mollets assis", CALVES, MACHINE, REPS, false, 2.5),
        G("84-marche-du-fermier", "Marche du fermier", FOREARMS, DUMBBELL, DURATION, false, 1.0),
    )

    /**
     * Fiches ajoutées en 1.7.0 (base v4) pour les exercices du jeu initial qui n'en avaient pas.
     * Elles sont seulement associées à l'exercice du même nom : elles ne créent jamais d'exercice
     * (un exercice supprimé ou renommé par l'utilisateur n'est pas recréé).
     */
    val ADDED_IN_V4: Set<String> = setOf(
        "78-presse-a-cuisses", "79-hip-thrust", "80-developpe-militaire", "81-face-pull",
        "82-ecarte-a-la-poulie", "83-mollets-assis", "84-marche-du-fermier",
    )

    /**
     * Exercices du jeu initial (1.0) dont le nom diffère de la fiche mais qui désignent le même
     * mouvement. Les sept autres (« Presse à cuisses », « Hip thrust », « Développé militaire »,
     * « Face pull », « Écarté à la poulie », « Mollets assis », « Marche du fermier ») ont depuis
     * 1.7.0 une fiche du même nom ([ADDED_IN_V4]) : l'association se fait par le nom.
     */
    val seedAliases: Map<String, String> = linkedMapOf(
        "Développé couché" to "45-developpe-couche",
        "Développé incliné aux haltères" to "46-developpe-incline",
        "Pompes" to "42-pompes",
        "Dips" to "47-repulsion-a-la-machine",
        "Squat" to "14-squat-classique",
        "Fentes aux haltères" to "16-fente-avant",
        "Leg extension" to "25-extension-des-jambes",
        "Leg curl" to "26-flexion-des-jambes-a-la-machine",
        "Soulevé de terre" to "34-souleve-de-terre",
        "Soulevé de terre roumain" to "31-souleve-de-terre-roumain",
        "Mollets debout" to "20-extension-des-pieds",
        "Rowing barre" to "33-tirage-horizontal-a-la-barre",
        "Rowing haltère unilatéral" to "32-tirage-horizontal-avec-haltere",
        "Tractions" to "35-traction-a-la-barre-fixe",
        "Tirage vertical à la poulie" to "38-tirage-poitrine-a-la-poulie-haute",
        "Tirage horizontal à la poulie" to "39-tirage-a-la-poulie-basse",
        "Développé épaules aux haltères" to "53-developpe-assis-avec-halteres",
        "Élévations latérales" to "56-elevation-laterale",
        "Curl biceps à la barre" to "64-biceps-a-la-barre",
        "Curl biceps aux haltères" to "59-biceps-avec-halteres",
        "Curl marteau" to "60-biceps-prise-marteau",
        "Extension triceps à la poulie" to "63-triceps-a-la-poulie-haute",
        "Barre au front" to "57-extension-triceps-couche-a-la-barre",
        "Crunch" to "66-enroulement-vertebral",
        "Relevés de jambes suspendu" to "70-releve-de-jambes-suspendu",
        "Gainage (planche)" to "73-planche",
        "Gainage latéral" to "74-planche-laterale",
        "Rameur" to "04-rameur",
    )

    private const val LINK_SQL = "UPDATE exercises SET guideId = ? WHERE guideId IS NULL AND name = ? COLLATE NOCASE"

    /**
     * Mise à jour vers la base v4 (1.7.0) : associe les fiches [ADDED_IN_V4] aux exercices de même
     * nom qui n'ont encore aucune fiche. Rien n'est créé, supprimé ou modifié d'autre ; une fiche
     * choisie (ou retirée) par l'utilisateur sur un autre exercice n'est pas touchée.
     */
    fun linkAddedInV4(db: SupportSQLiteDatabase) {
        guides.filter { it.id in ADDED_IN_V4 }.forEach { g -> db.execSQL(LINK_SQL, arrayOf<Any>(g.id, g.name)) }
    }

    private val byId: Map<String, G> by lazy { guides.associateBy { it.id } }

    fun isKnown(id: String?): Boolean = id != null && id in byId

    /** Fiche dont le nom (ou l'exercice initial correspondant) est exactement [name], sinon null. */
    fun guideIdForName(name: String): String? {
        val key = name.trim().lowercase(Locale.ROOT)
        return guides.firstOrNull { it.name.lowercase(Locale.ROOT) == key }?.id
            ?: seedAliases.entries.firstOrNull { it.key.lowercase(Locale.ROOT) == key }?.value
    }

    /**
     * Associe les fiches aux exercices existants puis complète la liste. Rien n'est supprimé ni
     * renommé ; seuls les exercices sans fiche peuvent recevoir un lien.
     * 1. un exercice dont le nom est exactement celui d'une fiche reçoit cette fiche ;
     * 2. un exercice du jeu initial reçoit la fiche du même mouvement ([seedAliases]) ;
     * 3. chaque fiche encore associée à aucun exercice devient un nouvel exercice (sauf si son nom
     *    est déjà pris), hormis les fiches [ADDED_IN_V4], qui ne font qu'associer.
     */
    fun apply(db: SupportSQLiteDatabase, now: Long = System.currentTimeMillis()) {
        guides.forEach { g -> db.execSQL(LINK_SQL, arrayOf<Any>(g.id, g.name)) }
        seedAliases.forEach { (name, id) -> db.execSQL(LINK_SQL, arrayOf<Any>(id, name)) }
        guides.filter { it.id !in ADDED_IN_V4 }.forEach { g ->
            db.execSQL(
                """
                INSERT OR IGNORE INTO exercises (name, muscleGroup, equipment, measureType, weightIncrementKg,
                  isBodyweight, maxWeightKg, notes, archived, createdAt, guideId)
                SELECT ?, ?, ?, ?, ?, ?, NULL, '', 0, ?, ?
                WHERE NOT EXISTS (SELECT 1 FROM exercises WHERE guideId = ?)
                """.trimIndent(),
                arrayOf<Any>(
                    g.name, g.muscle.name, g.equipment.name, g.measure.name, g.increment,
                    if (g.bodyweight) 1 else 0, now, g.id, g.id,
                ),
            )
        }
    }
}
