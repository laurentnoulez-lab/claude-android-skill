package be.noulez.body.data.backup

import be.noulez.body.data.db.dao.BackupDao
import be.noulez.body.domain.calc.BmiCalculator
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * Export CSV pour tableur : séparateur « ; », virgule décimale, dates jj/mm/aaaa (formats belges).
 */
class CsvExporter @Inject constructor(private val backupDao: BackupDao) {

    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
    private val number = DecimalFormat("0.##", DecimalFormatSymbols(Locale.forLanguageTag("fr-BE")))

    private fun num(v: Double?) = v?.let { number.format(it) }.orEmpty()
    private fun text(v: String) = "\"" + v.replace("\"", "\"\"") + "\""

    suspend fun setsCsv(): String {
        val workouts = backupDao.workouts().associateBy { it.id }
        val exLogs = backupDao.exerciseLogs().associateBy { it.id }
        val sb = StringBuilder()
        sb.append("date;heure;statut;entrainement;seance;exercice;serie;echauffement;realisee;poids_kg;reps;duree_s;repos_pris_s;rpe\n")
        backupDao.setLogs()
            .mapNotNull { s -> exLogs[s.exerciseLogId]?.let { e -> workouts[e.workoutLogId]?.let { w -> Triple(w, e, s) } } }
            .sortedWith(compareBy({ it.first.startedAt }, { it.second.position }, { it.third.position }))
            .forEach { (w, e, s) ->
                val start = Instant.ofEpochMilli(w.startedAt).atZone(ZoneId.systemDefault())
                sb.append(listOf(
                    start.format(dateFormat), start.format(timeFormat), w.status.name,
                    text(w.programNameSnapshot), text(w.sessionNameSnapshot), text(e.exerciseNameSnapshot),
                    (s.position + 1).toString(), if (s.isWarmup) "oui" else "non", if (s.completed) "oui" else "non",
                    num(s.actualWeightKg), s.actualReps?.toString().orEmpty(), s.actualDurationSec?.toString().orEmpty(),
                    s.restTakenSec?.toString().orEmpty(), s.rpe?.toString().orEmpty(),
                ).joinToString(";")).append('\n')
            }
        return sb.toString()
    }

    suspend fun weightsCsv(): String {
        val height = backupDao.profiles().firstOrNull()?.heightCm
        val sb = StringBuilder("date;poids_kg;imc;note\n")
        backupDao.weights().sortedBy { it.date }.forEach { w ->
            sb.append(listOf(w.date.format(dateFormat), num(w.weightKg), num(BmiCalculator.bmi(w.weightKg, height)), text(w.note)).joinToString(";"))
                .append('\n')
        }
        return sb.toString()
    }
}
