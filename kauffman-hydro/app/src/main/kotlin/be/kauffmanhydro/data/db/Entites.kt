package be.kauffmanhydro.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** Rôle d'une station dans l'application. */
object RoleStation {
    const val PRINCIPALE = "PRINCIPALE"
    const val AVAL = "AVAL"
    /** Station qui n'est plus utilisée (changement de réglage) : données conservées, plus collectée. */
    const val INACTIVE = "INACTIVE"
}

object StatutAnomalie {
    const val OUVERTE = "OUVERTE"
    const val ACQUITTEE = "ACQUITTEE"
}

object StatutZeroStation {
    const val A_CONFIRMER = "A_CONFIRMER"
    const val CONFIRME = "CONFIRME"
}

/** Identifiant d'une série : « code station:paramètre », ex. « 6651:H », « 6621:Q ». */
object Serie {
    fun hauteur(station: String) = "$station:H"
    fun debit(station: String) = "$station:Q"
    fun station(serie: String) = serie.substringBefore(':')
    fun estHauteur(serie: String) = serie.endsWith(":H")
}

@Serializable
@Entity(tableName = "station")
data class StationEntite(
    @PrimaryKey val code: String,
    val nom: String,
    val riviere: String,
    val role: String,
    val tsHauteur: String?,
    val tsDebit: String?,
    /** Dernier zéro publié par le SPW (contrôle), en mm, et sa date de début. */
    val zeroPublieMm: Int?,
    val zeroPublieDepuis: Long?,
    /** Début de la série de hauteurs publiée par le SPW (sert de point de départ au rattrapage). */
    val debutHauteur: Long?,
    val majLe: Long,
)

/** Versions du zéro d'échelle d'une station (paramétrable et versionné). */
@Serializable
@Entity(tableName = "station_zero", indices = [Index("station")])
data class StationZeroEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val station: String,
    val valeurMm: Int,
    val valeurOrigineMm: Int,
    val valideDepuis: Long,
    val source: String,
    /** « A_CONFIRMER » ou « CONFIRME » (rattachement DNG confirmé par le gestionnaire). */
    val statut: String,
    val remarque: String,
    val creeLe: Long,
)

/** Valeur d'une série de station, telle que publiée par le SPW (jamais corrigée par l'application). */
@Entity(tableName = "station_valeur", primaryKeys = ["serie", "t"])
data class StationValeurEntite(
    val serie: String,
    val t: Long,
    /** Unité native : m pour une hauteur, m³/s pour un débit. */
    val valeur: Double?,
    val qualite: Int?,
    /** Durée (s) depuis la valeur précédente, plafonnée à 3600 : sert au calcul du temps passé par tranche. */
    val pasS: Int,
)

@Serializable
@Entity(tableName = "anomalie", indices = [Index("statut"), Index("serie")])
data class AnomalieEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serie: String?,
    val type: String,
    val debut: Long,
    val fin: Long,
    val detail: String,
    val detecteeLe: Long,
    /** « OUVERTE » ou « ACQUITTEE ». */
    val statut: String,
)

@Serializable
@Entity(tableName = "collecte", indices = [Index("debut")])
data class CollecteEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val debut: Long,
    val fin: Long,
    val type: String,
    val succes: Boolean,
    val nbValeurs: Int,
    val message: String,
)

/** Versions du zéro de la règle graduée au site. */
@Serializable
@Entity(tableName = "regle_zero")
data class RegleZeroEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val valeurMm: Int,
    val valeurOrigineMm: Int,
    val valideDepuis: Long,
    val motif: String,
    val remarque: String,
    val creeLe: Long,
)

/** Correction d'une version de zéro erronée (règle : cible = « REGLE » ; station : cible = code station). */
@Serializable
@Entity(tableName = "zero_correction")
data class ZeroCorrectionEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cible: String,
    val versionId: Long,
    val ancienneMm: Int,
    val nouvelleMm: Int,
    val motif: String,
    val corrigeeLe: Long,
)

@Serializable
@Entity(tableName = "correction_impact", primaryKeys = ["correctionId", "mesureId"])
data class CorrectionImpactEntite(
    val correctionId: Long,
    val mesureId: String,
    val avantMm: Int,
    val apresMm: Int,
)

@Serializable
@Entity(tableName = "mesure", indices = [Index("instant")])
data class MesureEntite(
    @PrimaryKey val id: String,
    val instant: Long,
    val encodeeLe: Long,
    val modifieeLe: Long,
    /** « ABSOLU » ou « RELATIF ». */
    val mode: String,
    val altitudeSaisieMm: Int?,
    val lectureMm: Int?,
    /** Version du zéro de la règle figée à l'encodage (mode relatif). */
    val zeroVersionId: Long?,
    val precisionMm: Int?,
    val operateur: String,
    val remarque: String,
    val photo: String?,
    val latitude: Double?,
    val longitude: Double?,
    val precisionPositionM: Float?,
    val exemple: Boolean,
)

/** Association calculée mesure ↔ stations (hauteurs stockées, cotes recalculées avec la version du zéro). */
@Serializable
@Entity(tableName = "mesure_station")
data class AssociationEntite(
    @PrimaryKey val mesureId: String,
    val statut: String,
    val hauteurMm: Int?,
    val zeroStationId: Long?,
    val tAvant: Long?,
    val tApres: Long?,
    val ecartMs: Long?,
    val avertissementEcart: Boolean,
    val tendance: String,
    val variationMmH: Double?,
    val hauteurAvalMm: Int?,
    val zeroAvalId: Long?,
    val debitAval: Double?,
    val valide: Boolean,
    val calculeeLe: Long,
)

@Serializable
@Entity(tableName = "journal", indices = [Index("instant")])
data class JournalEntite(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val instant: Long,
    val type: String,
    val objet: String,
    val detail: String,
)

/** Résultat d'agrégation pour l'écran de couverture. */
data class DureeTranche(val k: Long, val duree: Long)
