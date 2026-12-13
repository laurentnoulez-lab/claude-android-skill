package be.noulez.body.ui.format

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import be.noulez.body.R
import be.noulez.body.core.toLocalDate
import be.noulez.body.domain.progression.ProgressionReason
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Locale des formats : belge francophone (virgule décimale, jj/mm/aaaa). */
val AppLocale: Locale = Locale.forLanguageTag("fr-BE")

/** Parse un nombre saisi avec virgule ou point. */
fun parseDecimal(text: String): Double? = text.trim().replace(',', '.').replace(" ", "").toDoubleOrNull()

/** Formatage centralisé (dates jj/mm/aaaa, virgule décimale, unités issues des ressources). */
class Formatter(private val res: Resources) {
    private val symbols = DecimalFormatSymbols(AppLocale)
    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy", AppLocale)
    private val shortDateFormat = DateTimeFormatter.ofPattern("dd/MM", AppLocale)
    private val longDayFormat = DateTimeFormatter.ofPattern("EEEE dd/MM/yyyy", AppLocale)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", AppLocale)
    private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", AppLocale)
    private val shortMonthFormat = DateTimeFormatter.ofPattern("MMM yy", AppLocale)

    fun number(value: Double, maxDecimals: Int = 2): String {
        val pattern = if (maxDecimals <= 0) "#,##0" else "#,##0." + "#".repeat(maxDecimals)
        return DecimalFormat(pattern, symbols).format(value)
    }

    fun fixed1(value: Double): String = DecimalFormat("#,##0.0", symbols).format(value)

    fun kg(value: Double?): String = value?.let { res.getString(R.string.value_kg, number(it)) } ?: res.getString(R.string.dash)

    /** Charge d'une série : « 60 kg », « PDC » (poids du corps) ou « PDC + 10 kg ». */
    fun load(weight: Double?, bodyweight: Boolean): String = when {
        bodyweight && (weight == null || weight == 0.0) -> res.getString(R.string.value_bodyweight)
        bodyweight -> res.getString(R.string.value_bodyweight_plus, kg(weight))
        weight == null -> res.getString(R.string.dash)
        else -> kg(weight)
    }

    fun setText(weight: Double?, reps: Int?, duration: Int?, bodyweight: Boolean): String = when {
        duration != null -> res.getString(R.string.value_weight_x_duration, load(weight, bodyweight), duration)
        else -> res.getString(R.string.value_weight_x_reps, load(weight, bodyweight), reps ?: 0)
    }

    /** Série réalisée, sans connaître l'exercice : « 60 kg × 10 », « 10 reps » ou « 45 s ». */
    fun performed(weight: Double?, reps: Int?, duration: Int?): String = when {
        weight != null && weight > 0 -> setText(weight, reps, duration, false)
        duration != null -> seconds(duration)
        else -> (reps ?: 0).let { res.getQuantityString(R.plurals.value_reps, it, it) }
    }

    fun signed(value: Double, decimals: Int = 1): String {
        val formatted = if (decimals == 1) fixed1(abs(value)) else number(abs(value), decimals)
        return when {
            value > 0.0 -> "+$formatted"
            value < 0.0 -> "-$formatted"
            else -> formatted
        }
    }

    fun signedKg(value: Double): String = res.getString(R.string.value_kg, signed(value))

    fun date(date: LocalDate): String = date.format(dateFormat)
    fun date(millis: Long): String = date(millis.toLocalDate())
    fun shortDate(date: LocalDate): String = date.format(shortDateFormat)
    fun time(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(timeFormat)
    fun dayLong(date: LocalDate): String = date.format(longDayFormat).replaceFirstChar { it.titlecase(AppLocale) }
    fun month(date: LocalDate): String = date.format(monthFormat).replaceFirstChar { it.titlecase(AppLocale) }
    fun shortMonth(date: LocalDate): String = date.format(shortMonthFormat)

    fun seconds(sec: Int): String = res.getString(R.string.value_sec, sec)

    /** Durée de repos : « 45 s », « 1 min 30 s ». */
    fun rest(sec: Int): String = if (sec < 60) seconds(sec) else res.getString(R.string.value_min_sec, sec / 60, sec % 60)

    /** Durée de séance : « 52 min », « 1 h 05 min ». */
    fun workoutDuration(ms: Long): String {
        val totalMin = (ms / 60_000).toInt()
        return if (totalMin < 60) res.getString(R.string.value_min, totalMin) else res.getString(R.string.value_h_min, totalMin / 60, totalMin % 60)
    }

    /** Chrono de séance : « 12:05 », « 1:02:05 ». */
    fun elapsed(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val sec = total % 60
        return if (h > 0) "%d:%02d:%02d".format(AppLocale, h, m, sec) else "%d:%02d".format(AppLocale, m, sec)
    }

    /** Minuteur : « 1:05 ». */
    fun clock(sec: Int): String {
        val s = abs(sec)
        return (if (sec < 0) "-" else "") + "%d:%02d".format(AppLocale, s / 60, s % 60)
    }

    fun volume(value: Double): String = res.getString(R.string.value_kg, number(value, 0))

    fun reason(reason: ProgressionReason): String = when (reason) {
        ProgressionReason.FirstTime -> res.getString(R.string.reason_first_time)
        ProgressionReason.PlanChanged -> res.getString(R.string.reason_plan_changed)
        is ProgressionReason.Consolidate -> res.getString(R.string.reason_consolidate, reason.failedSets)
        is ProgressionReason.AddRep -> res.getString(R.string.reason_add_rep, reason.setNumber)
        is ProgressionReason.AddLoad -> res.getString(R.string.reason_add_load, kg(reason.incrementKg), reason.reps)
        is ProgressionReason.ReduceRest -> res.getString(R.string.reason_reduce_rest, reason.restSec)
        ProgressionReason.AtMaximum -> res.getString(R.string.reason_at_maximum)
        is ProgressionReason.Deload -> res.getString(R.string.reason_deload, kg(reason.amountKg))
        is ProgressionReason.AddDuration -> res.getString(R.string.reason_add_duration, reason.setNumber, reason.seconds)
        is ProgressionReason.AddLoadDuration -> res.getString(R.string.reason_add_load_duration, kg(reason.incrementKg), reason.durationSec)
    }
}

@Composable
fun rememberFormatter(): Formatter {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    return remember(resources, configuration) { Formatter(resources) }
}
