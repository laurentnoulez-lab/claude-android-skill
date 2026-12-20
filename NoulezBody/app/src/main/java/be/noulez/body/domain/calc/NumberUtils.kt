package be.noulez.body.domain.calc

import kotlin.math.round

/** Arrondi « métier » à n décimales (évite les artefacts de virgule flottante). */
fun Double.roundTo(decimals: Int): Double {
    var factor = 1.0
    repeat(decimals) { factor *= 10 }
    return round(this * factor) / factor
}

const val EPSILON = 1e-6
