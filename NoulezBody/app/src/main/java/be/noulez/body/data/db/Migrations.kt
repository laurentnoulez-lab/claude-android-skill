package be.noulez.body.data.db

import androidx.room.migration.Migration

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
    val ALL: Array<Migration> = emptyArray()
}
