package be.noulez.body.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migrations de schéma, versionnées. Procédure pour une évolution :
 * 1. modifier les entités et incrémenter [NoulezDatabase.VERSION] ;
 * 2. compiler : Room exporte le nouveau schéma dans `app/schemas/` (à committer) ;
 * 3. écrire ici `MIGRATION_n_n+1` (SQL explicite) et l'ajouter à [ALL] ;
 * 4. ajouter un test dans `MigrationTest` (données insérées en v n, relues en v n+1).
 *
 * La base est construite SANS `fallbackToDestructiveMigration` : une migration manquante fait
 * échouer l'ouverture plutôt que d'effacer les données.
 */
object Migrations {
    /**
     * v1 → v2 (1.2.0) : pause de séance, exercice courant, repos adapté en séance.
     * Ajouts de colonnes uniquement : aucune donnée existante n'est modifiée.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE workout_logs ADD COLUMN pausedAt INTEGER")
            db.execSQL("ALTER TABLE workout_logs ADD COLUMN pausedTotalMs INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE workout_logs ADD COLUMN currentExerciseLogId INTEGER")
            db.execSQL("ALTER TABLE set_logs ADD COLUMN restOverrideSec INTEGER")
        }
    }

    /**
     * v2 → v3 (1.3.0) : fiches d'exercices. Ajout de la colonne `guideId`, association des fiches
     * aux exercices existants et ajout des exercices manquants ([GuideSeedData.apply]). Aucun
     * exercice n'est supprimé, renommé ou modifié en dehors de son lien vers une fiche.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE exercises ADD COLUMN guideId TEXT")
            GuideSeedData.apply(db)
        }
    }

    /**
     * v3 → v4 (1.7.0) : fiches des sept exercices du jeu initial qui n'en avaient pas. Schéma
     * inchangé ; seul le lien de fiche d'un exercice sans fiche et de même nom est renseigné
     * ([GuideSeedData.linkAddedInV4]). Aucun exercice n'est créé, supprimé ou renommé.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            GuideSeedData.linkAddedInV4(db)
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
}
