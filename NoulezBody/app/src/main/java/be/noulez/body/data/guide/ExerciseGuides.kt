package be.noulez.body.data.guide

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/**
 * Fiches d'exercices fournies avec l'application (`assets/guides`) : contenu en lecture seule,
 * format du paquet d'origine (`exercices.json`, version 1.0). Les exercices de l'utilisateur y
 * renvoient par [be.noulez.body.data.db.entity.ExerciseEntity.guideId].
 */
@Serializable
data class GuideLabel(val id: String, val libelle: String)

@Serializable
data class GuideExplanation(
    @SerialName("position_depart") val startPosition: String = "",
    @SerialName("execution") val execution: String = "",
    @SerialName("points_cles") val keyPoints: List<String> = emptyList(),
)

@Serializable
data class GuideBookReference(
    @SerialName("page_livre") val bookPage: Int? = null,
    @SerialName("page_pdf") val pdfPage: Int? = null,
)

@Serializable
data class ExerciseGuide(
    val id: String,
    @SerialName("ordre") val order: Int,
    @SerialName("nom") val name: String,
    @SerialName("categorie") val category: GuideLabel,
    @SerialName("groupe_musculaire_principal") val mainGroup: String,
    @SerialName("muscles_principaux") val primaryMuscles: List<GuideLabel> = emptyList(),
    @SerialName("muscles_secondaires") val secondaryMuscles: List<GuideLabel> = emptyList(),
    @SerialName("materiel") val equipment: List<String> = emptyList(),
    @SerialName("explicatif") val explanation: GuideExplanation = GuideExplanation(),
    @SerialName("reference_livre") val reference: GuideBookReference? = null,
) {
    /** Schéma (carte musculaire face / dos) dans les assets. */
    val schemaAsset: String get() = "${ExerciseGuides.DIR}/schemas/$id.webp"
}

/**
 * Vidéo de démonstration d'une fiche (`assets/guides/videos.json`) : lien YouTube ouvert hors de
 * l'application (pas de lecteur intégré, pas d'accès Internet demandé par l'application).
 * [match] : « exacte » si le titre nomme le même exercice, « proche » pour une variante.
 */
@Serializable
data class GuideVideo(
    val id: String,
    val url: String,
    @SerialName("titre") val title: String = "",
    @SerialName("chaine") val channel: String = "",
    @SerialName("langue") val language: String = "fr",
    @SerialName("correspondance") val match: String = "exacte",
) {
    val isFrench: Boolean get() = language == "fr"
    val isExactMatch: Boolean get() = match == "exacte"
}

@Serializable
data class GuideVideoList(
    @SerialName("verifie_le") val checkedOn: String = "",
    val videos: List<GuideVideo> = emptyList(),
)

@Serializable
data class GuideCatalog(
    val version: String = "",
    @SerialName("source_reference") val sourceReference: String = "",
    @SerialName("categories") val categories: List<GuideLabel> = emptyList(),
    @SerialName("exercices") val guides: List<ExerciseGuide> = emptyList(),
    /** Vidéos par id de fiche (fichier séparé, fusionné au chargement). */
    @Transient val videos: Map<String, GuideVideo> = emptyMap(),
) {
    private val byId: Map<String, ExerciseGuide> by lazy { guides.associateBy { it.id } }
    operator fun get(id: String?): ExerciseGuide? = id?.let { byId[it] }

    /** Vidéo de démonstration de la fiche [id], s'il y en a une. */
    fun video(id: String?): GuideVideo? = id?.let { videos[it] }

    /** Fiches regroupées par catégorie, dans l'ordre du paquet. */
    fun byCategory(): List<Pair<GuideLabel, List<ExerciseGuide>>> =
        categories.map { c -> c to guides.filter { it.category.id == c.id }.sortedBy { it.order } }.filter { it.second.isNotEmpty() }
}

/** Chargement unique (et en arrière-plan) du catalogue et des schémas. */
object ExerciseGuides {
    const val DIR = "guides"
    private const val CATALOG = "$DIR/exercices.json"
    private const val VIDEOS = "$DIR/videos.json"

    /** Seuls les liens de lecture YouTube sont acceptés (identifiant de 11 caractères). */
    private val YOUTUBE_WATCH = Regex("^https://www\\.youtube\\.com/watch\\?v=[A-Za-z0-9_-]{11}$")
    private const val MAX_CACHED_SCHEMAS = 8

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    @Volatile private var catalog: GuideCatalog? = null
    private val schemas = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX_CACHED_SCHEMAS
    }

    fun parse(text: String): GuideCatalog = json.decodeFromString(GuideCatalog.serializer(), text)

    /** Vidéos valides (lien YouTube attendu) indexées par id de fiche. */
    fun parseVideos(text: String): Map<String, GuideVideo> =
        json.decodeFromString(GuideVideoList.serializer(), text).videos
            .filter { YOUTUBE_WATCH.matches(it.url) }
            .associateBy { it.id }

    fun isYoutubeWatchUrl(url: String): Boolean = YOUTUBE_WATCH.matches(url)

    /** Catalogue déjà chargé, sinon null (pour un affichage immédiat). */
    fun cached(): GuideCatalog? = catalog

    suspend fun catalog(context: Context): GuideCatalog = catalog ?: mutex.withLock {
        catalog ?: withContext(Dispatchers.IO) {
            val assets = context.applicationContext.assets
            val guides = assets.open(CATALOG).bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
            // Fichier des vidéos facultatif : en cas d'absence ou d'erreur, fiches sans vidéo.
            val videos = runCatching {
                assets.open(VIDEOS).bufferedReader(Charsets.UTF_8).use { parseVideos(it.readText()) }
            }.getOrDefault(emptyMap())
            guides.copy(videos = videos.filterKeys { guides[it] != null })
        }.also { catalog = it }
    }

    /** Schéma décodé (null si absent ou illisible). [sampleSize] > 1 pour une vignette. */
    suspend fun schema(context: Context, guide: ExerciseGuide, sampleSize: Int = 1): ImageBitmap? {
        val key = "${guide.id}@$sampleSize"
        synchronized(schemas) { schemas[key] }?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.applicationContext.assets.open(guide.schemaAsset).use { input ->
                    BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply { inSampleSize = sampleSize })
                }
            }.getOrNull()
        }?.asImageBitmap() ?: return null
        synchronized(schemas) { schemas[key] = bitmap }
        return bitmap
    }
}
