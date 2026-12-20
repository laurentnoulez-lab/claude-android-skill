package be.noulez.body.core

import java.text.Normalizer
import java.util.Locale

private val MARKS = Regex("\\p{Mn}+")

/** Clé de recherche : sans accents ni majuscules (« Élévation » est trouvé par « elevation »). */
fun String.searchKey(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

/** Vrai si [query] (vide = tout) apparaît dans l'un des [texts], accents et casse ignorés. */
fun matchesSearch(query: String, vararg texts: String?): Boolean {
    val q = query.trim().searchKey()
    return q.isEmpty() || texts.any { it != null && it.searchKey().contains(q) }
}
