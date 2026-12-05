package be.kauffmanhydro.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface StationDao {
    @Query("SELECT * FROM station ORDER BY role DESC")
    fun observer(): Flow<List<StationEntite>>

    @Query("SELECT * FROM station")
    suspend fun toutes(): List<StationEntite>

    @Query("SELECT * FROM station WHERE role = :role LIMIT 1")
    suspend fun parRole(role: String): StationEntite?

    @Query("SELECT * FROM station WHERE code = :code")
    suspend fun parCode(code: String): StationEntite?

    @Upsert
    suspend fun enregistrer(s: StationEntite)

    @Query("DELETE FROM station WHERE code = :code")
    suspend fun supprimer(code: String)

    // ----- zéros des stations
    @Query("SELECT * FROM station_zero ORDER BY station, valideDepuis")
    fun observerZeros(): Flow<List<StationZeroEntite>>

    @Query("SELECT * FROM station_zero WHERE station = :station ORDER BY valideDepuis")
    suspend fun zeros(station: String): List<StationZeroEntite>

    @Query("SELECT * FROM station_zero ORDER BY station, valideDepuis")
    suspend fun tousZeros(): List<StationZeroEntite>

    @Query("SELECT * FROM station_zero WHERE id = :id")
    suspend fun zero(id: Long): StationZeroEntite?

    @Insert
    suspend fun insererZero(z: StationZeroEntite): Long

    @Update
    suspend fun majZero(z: StationZeroEntite)
}

@Dao
interface ValeurDao {
    @Upsert
    suspend fun enregistrer(v: List<StationValeurEntite>)

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND t >= :de AND t <= :a ORDER BY t")
    suspend fun entre(serie: String, de: Long, a: Long): List<StationValeurEntite>

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND t < :t ORDER BY t DESC LIMIT 1")
    suspend fun avant(serie: String, t: Long): StationValeurEntite?

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND t > :t ORDER BY t LIMIT 1")
    suspend fun apres(serie: String, t: Long): StationValeurEntite?

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND valeur IS NOT NULL ORDER BY t DESC LIMIT 1")
    suspend fun derniere(serie: String): StationValeurEntite?

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND valeur IS NOT NULL AND t <= :t ORDER BY t DESC LIMIT 1")
    suspend fun avantValide(serie: String, t: Long): StationValeurEntite?

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND valeur IS NOT NULL AND t >= :t ORDER BY t LIMIT 1")
    suspend fun apresValide(serie: String, t: Long): StationValeurEntite?

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND valeur IS NOT NULL ORDER BY t DESC LIMIT 1")
    fun observerDerniere(serie: String): Flow<StationValeurEntite?>

    @Query("SELECT MAX(t) FROM station_valeur WHERE serie = :serie")
    suspend fun dernierInstant(serie: String): Long?

    @Query("SELECT MIN(t) FROM station_valeur WHERE serie = :serie")
    suspend fun premierInstant(serie: String): Long?

    @Query("SELECT COUNT(*) FROM station_valeur WHERE serie = :serie")
    suspend fun nombre(serie: String): Int

    @Query("SELECT COUNT(*) FROM station_valeur")
    suspend fun nombreTotal(): Int

    @Query("SELECT * FROM station_valeur WHERE serie = :serie AND t >= :de AND valeur IS NOT NULL ORDER BY t")
    fun observerDepuis(serie: String, de: Long): Flow<List<StationValeurEntite>>

    /**
     * Temps passé (s) par tranche de cote pour une hauteur, sur une période où le zéro est constant :
     * tranche = floor((hauteur_mm + zéro_mm) / largeur_mm).
     */
    @Query(
        "SELECT (CAST(ROUND(valeur * 1000) AS INTEGER) + :zeroMm) / :largeurMm AS k, SUM(pasS) AS duree " +
            "FROM station_valeur WHERE serie = :serie AND valeur IS NOT NULL AND t >= :de AND t < :a GROUP BY k",
    )
    suspend fun dureeParTranche(serie: String, zeroMm: Int, largeurMm: Int, de: Long, a: Long): List<DureeTranche>

    @Query("SELECT MIN(valeur) FROM station_valeur WHERE serie = :serie AND t >= :de AND t < :a")
    suspend fun minimum(serie: String, de: Long, a: Long): Double?

    @Query("SELECT MAX(valeur) FROM station_valeur WHERE serie = :serie AND t >= :de AND t < :a")
    suspend fun maximum(serie: String, de: Long, a: Long): Double?

    /** Supprime les valeurs anciennes d'une série, sauf autour des mesures (± marge). */
    @Query(
        "DELETE FROM station_valeur WHERE serie = :serie AND t < :avant AND NOT EXISTS " +
            "(SELECT 1 FROM mesure m WHERE station_valeur.t BETWEEN m.instant - :marge AND m.instant + :marge)",
    )
    suspend fun purger(serie: String, avant: Long, marge: Long): Int

    @Query("DELETE FROM station_valeur WHERE serie = :serie")
    suspend fun supprimerSerie(serie: String)

    @Query("SELECT * FROM station_valeur ORDER BY serie, t LIMIT :limite OFFSET :decalage")
    suspend fun page(limite: Int, decalage: Int): List<StationValeurEntite>

    @Query("DELETE FROM station_valeur")
    suspend fun toutSupprimer()
}

@Dao
interface AnomalieDao {
    @Insert
    suspend fun inserer(a: AnomalieEntite): Long

    @Query("SELECT * FROM anomalie WHERE statut = 'OUVERTE' ORDER BY debut DESC")
    fun observerOuvertes(): Flow<List<AnomalieEntite>>

    @Query("SELECT * FROM anomalie ORDER BY debut DESC LIMIT :n")
    fun observerRecentes(n: Int): Flow<List<AnomalieEntite>>

    @Query("SELECT * FROM anomalie")
    suspend fun toutes(): List<AnomalieEntite>

    @Query("SELECT COUNT(*) FROM anomalie WHERE serie IS :serie AND type = :type AND debut = :debut AND fin = :fin")
    suspend fun existe(serie: String?, type: String, debut: Long, fin: Long): Int

    @Query("SELECT * FROM anomalie WHERE type = :type AND serie IS :serie AND statut = 'OUVERTE' ORDER BY fin DESC LIMIT 1")
    suspend fun derniereOuverte(type: String, serie: String?): AnomalieEntite?

    /** Anomalie de même type et même série qui chevauche (ou touche, à [marge] près) la période donnée. */
    @Query(
        "SELECT * FROM anomalie WHERE type = :type AND serie IS :serie AND fin >= :debut - :marge AND debut <= :fin + :marge " +
            "ORDER BY fin DESC LIMIT 1",
    )
    suspend fun chevauchante(serie: String?, type: String, debut: Long, fin: Long, marge: Long): AnomalieEntite?

    @Query("SELECT COUNT(*) FROM anomalie WHERE statut = 'OUVERTE'")
    fun observerNombreOuvertes(): Flow<Int>

    @Update
    suspend fun maj(a: AnomalieEntite)

    @Query("UPDATE anomalie SET statut = 'ACQUITTEE' WHERE id = :id")
    suspend fun acquitter(id: Long)

    @Query("UPDATE anomalie SET statut = 'ACQUITTEE' WHERE statut = 'OUVERTE'")
    suspend fun toutAcquitter()

    @Insert
    suspend fun insererTout(a: List<AnomalieEntite>)

    @Query("DELETE FROM anomalie")
    suspend fun toutSupprimer()
}

@Dao
interface CollecteDao {
    @Insert
    suspend fun inserer(c: CollecteEntite): Long

    @Query("SELECT * FROM collecte ORDER BY debut DESC LIMIT :n")
    fun observerRecentes(n: Int): Flow<List<CollecteEntite>>

    @Query("SELECT MAX(fin) FROM collecte WHERE succes = 1")
    fun observerDerniereReussie(): Flow<Long?>

    @Query("SELECT MAX(fin) FROM collecte WHERE succes = 1")
    suspend fun derniereReussie(): Long?

    @Query("SELECT * FROM collecte")
    suspend fun toutes(): List<CollecteEntite>

    @Query("DELETE FROM collecte WHERE debut < :avant")
    suspend fun purger(avant: Long)

    @Insert
    suspend fun insererTout(c: List<CollecteEntite>)

    @Query("DELETE FROM collecte")
    suspend fun toutSupprimer()
}

@Dao
interface MesureDao {
    @Query("SELECT * FROM mesure ORDER BY instant DESC")
    fun observer(): Flow<List<MesureEntite>>

    @Query("SELECT * FROM mesure ORDER BY instant")
    suspend fun toutes(): List<MesureEntite>

    @Query("SELECT * FROM mesure WHERE id = :id")
    suspend fun parId(id: String): MesureEntite?

    @Upsert
    suspend fun enregistrer(m: MesureEntite)

    @Query("DELETE FROM mesure WHERE id = :id")
    suspend fun supprimer(id: String)

    @Query("SELECT * FROM mesure WHERE exemple = 1")
    suspend fun exemples(): List<MesureEntite>

    // ----- associations
    @Query("SELECT * FROM mesure_station")
    fun observerAssociations(): Flow<List<AssociationEntite>>

    @Query("SELECT * FROM mesure_station")
    suspend fun associations(): List<AssociationEntite>

    @Query("SELECT * FROM mesure_station WHERE mesureId = :id")
    suspend fun association(id: String): AssociationEntite?

    @Upsert
    suspend fun enregistrerAssociation(a: AssociationEntite)

    @Query("DELETE FROM mesure_station WHERE mesureId = :id")
    suspend fun supprimerAssociation(id: String)

    // ----- zéros de la règle
    @Query("SELECT * FROM regle_zero ORDER BY valideDepuis")
    fun observerZeros(): Flow<List<RegleZeroEntite>>

    @Query("SELECT * FROM regle_zero ORDER BY valideDepuis")
    suspend fun zeros(): List<RegleZeroEntite>

    @Query("SELECT * FROM regle_zero WHERE id = :id")
    suspend fun zero(id: Long): RegleZeroEntite?

    @Insert
    suspend fun insererZero(z: RegleZeroEntite): Long

    @Update
    suspend fun majZero(z: RegleZeroEntite)

    @Query("DELETE FROM regle_zero WHERE id = :id")
    suspend fun supprimerZero(id: Long)

    // ----- corrections
    @Query("SELECT * FROM zero_correction ORDER BY corrigeeLe")
    fun observerCorrections(): Flow<List<ZeroCorrectionEntite>>

    @Query("SELECT * FROM zero_correction ORDER BY corrigeeLe")
    suspend fun corrections(): List<ZeroCorrectionEntite>

    @Insert
    suspend fun insererCorrection(c: ZeroCorrectionEntite): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insererImpacts(i: List<CorrectionImpactEntite>)

    @Query("SELECT * FROM correction_impact")
    suspend fun impacts(): List<CorrectionImpactEntite>

    @Query("SELECT * FROM correction_impact WHERE correctionId = :id")
    suspend fun impactsDe(id: Long): List<CorrectionImpactEntite>
}

@Dao
interface JournalDao {
    @Insert
    suspend fun inserer(j: JournalEntite): Long

    @Query("SELECT * FROM journal ORDER BY instant DESC LIMIT :n")
    fun observer(n: Int): Flow<List<JournalEntite>>

    @Query("SELECT * FROM journal ORDER BY instant")
    suspend fun tout(): List<JournalEntite>

    @Insert
    suspend fun insererTout(j: List<JournalEntite>)
}

/** Accès globaux pour la sauvegarde et la restauration. */
@Dao
interface SauvegardeDao {
    @Query("SELECT * FROM station_valeur WHERE serie > :serie OR (serie = :serie AND t > :t) ORDER BY serie, t LIMIT :n")
    suspend fun valeursApres(serie: String, t: Long, n: Int): List<StationValeurEntite>

    @Query("SELECT * FROM zero_correction") suspend fun corrections(): List<ZeroCorrectionEntite>
    @Query("SELECT * FROM correction_impact") suspend fun impacts(): List<CorrectionImpactEntite>
    @Query("SELECT * FROM mesure_station") suspend fun associations(): List<AssociationEntite>
    @Query("SELECT * FROM regle_zero") suspend fun zerosRegle(): List<RegleZeroEntite>
    @Query("SELECT * FROM station_zero") suspend fun zerosStation(): List<StationZeroEntite>

    @Query("DELETE FROM station") suspend fun viderStations()
    @Query("DELETE FROM station_zero") suspend fun viderZerosStation()
    @Query("DELETE FROM station_valeur") suspend fun viderValeurs()
    @Query("DELETE FROM anomalie") suspend fun viderAnomalies()
    @Query("DELETE FROM collecte") suspend fun viderCollectes()
    @Query("DELETE FROM regle_zero") suspend fun viderZerosRegle()
    @Query("DELETE FROM zero_correction") suspend fun viderCorrections()
    @Query("DELETE FROM correction_impact") suspend fun viderImpacts()
    @Query("DELETE FROM mesure") suspend fun viderMesures()
    @Query("DELETE FROM mesure_station") suspend fun viderAssociations()
    @Query("DELETE FROM journal") suspend fun viderJournal()

    @Insert suspend fun stations(l: List<StationEntite>)
    @Insert suspend fun zerosStation(l: List<StationZeroEntite>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun valeurs(l: List<StationValeurEntite>)
    @Insert suspend fun anomalies(l: List<AnomalieEntite>)
    @Insert suspend fun collectes(l: List<CollecteEntite>)
    @Insert suspend fun zerosRegle(l: List<RegleZeroEntite>)
    @Insert suspend fun corrections(l: List<ZeroCorrectionEntite>)
    @Insert suspend fun impacts(l: List<CorrectionImpactEntite>)
    @Insert suspend fun mesures(l: List<MesureEntite>)
    @Insert suspend fun associations(l: List<AssociationEntite>)
    @Insert suspend fun journal(l: List<JournalEntite>)
}
