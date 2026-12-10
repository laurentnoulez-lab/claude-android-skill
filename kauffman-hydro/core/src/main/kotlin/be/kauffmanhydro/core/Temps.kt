package be.kauffmanhydro.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Gestion du temps : stockage en UTC (millisecondes depuis 1970), affichage en heure belge
 * (Europe/Brussels, changements d'heure compris).
 */
object Temps {
    val ZONE: ZoneId = ZoneId.of("Europe/Brussels")
    const val MINUTE = 60_000L
    const val HEURE = 3_600_000L
    const val JOUR = 86_400_000L

    private val fDateHeure = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZONE)
    private val fDateHeureSec = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZONE)
    private val fDate = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZONE)
    private val fHeure = DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE)
    private val fJourHeure = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZONE)
    private val fIsoUtc = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC)

    fun dateHeure(ms: Long): String = fDateHeure.format(Instant.ofEpochMilli(ms))
    fun dateHeureSec(ms: Long): String = fDateHeureSec.format(Instant.ofEpochMilli(ms))
    fun date(ms: Long): String = fDate.format(Instant.ofEpochMilli(ms))
    fun heure(ms: Long): String = fHeure.format(Instant.ofEpochMilli(ms))
    fun jourHeure(ms: Long): String = fJourHeure.format(Instant.ofEpochMilli(ms))

    /** Format ISO 8601 UTC attendu par le service KiWIS (paramètres from/to). */
    fun isoUtc(ms: Long): String = fIsoUtc.format(Instant.ofEpochMilli(ms))

    /** Lit un horodatage ISO 8601 avec décalage (« …Z » ou « …+01:00 »). */
    fun lireIso(s: String): Long = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    fun local(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZONE)

    /** Minutes écoulées depuis minuit, heure belge. */
    fun minutesDuJour(ms: Long): Int { val l = local(ms); return l.hour * 60 + l.minute }

    /**
     * Résultat de la conversion d'une date/heure locale (heure belge) en UTC.
     * [ambigu] : l'heure existe deux fois (passage à l'heure d'hiver) ; [alternativeMs] donne
     * l'autre instant possible. [inexistant] : l'heure n'existe pas (passage à l'heure d'été),
     * l'instant retenu est décalé vers l'avant.
     */
    data class Conversion(val ms: Long, val ambigu: Boolean, val inexistant: Boolean, val alternativeMs: Long?)

    fun versUtc(date: LocalDate, heure: LocalTime): Conversion {
        val ldt = LocalDateTime.of(date, heure)
        val offsets = ZONE.rules.getValidOffsets(ldt)
        return when (offsets.size) {
            1 -> Conversion(ldt.atZone(ZONE).toInstant().toEpochMilli(), ambigu = false, inexistant = false, alternativeMs = null)
            2 -> {
                val tot = ZonedDateTime.ofLocal(ldt, ZONE, offsets[0]).withEarlierOffsetAtOverlap()
                val tard = tot.withLaterOffsetAtOverlap()
                Conversion(tot.toInstant().toEpochMilli(), ambigu = true, inexistant = false, alternativeMs = tard.toInstant().toEpochMilli())
            }
            else -> Conversion(ZonedDateTime.ofLocal(ldt, ZONE, null).toInstant().toEpochMilli(), ambigu = false, inexistant = true, alternativeMs = null)
        }
    }

    /**
     * Numéro de série Excel (jours depuis le 30/12/1899) de la date/heure **locale** belge,
     * pour que le fichier affiche l'heure belge.
     */
    fun serieExcel(ms: Long): Double {
        val l = local(ms)
        val base = LocalDateTime.of(1899, 12, 30, 0, 0)
        val d = Duration.between(base, l)
        return d.toMillis() / 86_400_000.0
    }

    /** Durée lisible, ex. « 2 h 05 min », « 35 min », « 3 j 4 h ». */
    fun duree(ms: Long): String {
        val totalMin = ms / MINUTE
        val j = totalMin / (24 * 60)
        val h = (totalMin % (24 * 60)) / 60
        val m = totalMin % 60
        return when {
            j > 0 -> "$j j ${h} h"
            h > 0 -> "$h h ${m.toString().padStart(2, '0')} min"
            else -> "$m min"
        }
    }
}
