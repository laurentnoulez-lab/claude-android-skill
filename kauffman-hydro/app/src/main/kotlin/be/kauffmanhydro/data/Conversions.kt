package be.kauffmanhydro.data

import be.kauffmanhydro.core.Point
import be.kauffmanhydro.core.VersionZero
import be.kauffmanhydro.data.db.RegleZeroEntite
import be.kauffmanhydro.data.db.StationValeurEntite
import be.kauffmanhydro.data.db.StationZeroEntite

fun StationZeroEntite.versionZero() = VersionZero(id, valeurMm, valideDepuis, source)
fun RegleZeroEntite.versionZero() = VersionZero(id, valeurMm, valideDepuis, motif)

/** Valeur de station → point de calcul : hauteurs en mm, débits en m³/s. Les valeurs absentes sont ignorées. */
fun StationValeurEntite.point(hauteur: Boolean): Point? = valeur?.let { Point(t, if (hauteur) it * 1000.0 else it, qualite) }

fun List<StationValeurEntite>.points(hauteur: Boolean): List<Point> = mapNotNull { it.point(hauteur) }
