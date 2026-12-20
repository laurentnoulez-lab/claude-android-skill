package be.noulez.body.domain.progression

/**
 * Encodage compact de [ProgressionReason] pour stockage dans `exercise_logs`
 * (colonnes `suggestionCode`, `suggestionSetNumber`, `suggestionValue`).
 */
data class EncodedReason(val code: String, val setNumber: Int?, val value: Double?)

object ReasonCodec {
    fun encode(reason: ProgressionReason): EncodedReason = when (reason) {
        ProgressionReason.FirstTime -> EncodedReason("FIRST_TIME", null, null)
        ProgressionReason.PlanChanged -> EncodedReason("PLAN_CHANGED", null, null)
        is ProgressionReason.Consolidate -> EncodedReason("CONSOLIDATE", null, reason.failedSets.toDouble())
        is ProgressionReason.AddRep -> EncodedReason("ADD_REP", reason.setNumber, null)
        is ProgressionReason.AddLoad -> EncodedReason("ADD_LOAD", reason.reps, reason.incrementKg)
        is ProgressionReason.ReduceRest -> EncodedReason("REDUCE_REST", null, reason.restSec.toDouble())
        ProgressionReason.AtMaximum -> EncodedReason("AT_MAXIMUM", null, null)
        is ProgressionReason.Deload -> EncodedReason("DELOAD", null, reason.amountKg)
        is ProgressionReason.AddDuration -> EncodedReason("ADD_DURATION", reason.setNumber, reason.seconds.toDouble())
        is ProgressionReason.AddLoadDuration -> EncodedReason("ADD_LOAD_DURATION", reason.durationSec, reason.incrementKg)
    }

    fun decode(code: String?, setNumber: Int?, value: Double?): ProgressionReason? = when (code) {
        "FIRST_TIME" -> ProgressionReason.FirstTime
        "PLAN_CHANGED" -> ProgressionReason.PlanChanged
        "CONSOLIDATE" -> ProgressionReason.Consolidate(value?.toInt() ?: 0)
        "ADD_REP" -> ProgressionReason.AddRep(setNumber ?: 1)
        "ADD_LOAD" -> ProgressionReason.AddLoad(value ?: 0.0, setNumber ?: 0)
        "REDUCE_REST" -> ProgressionReason.ReduceRest(value?.toInt() ?: 0)
        "AT_MAXIMUM" -> ProgressionReason.AtMaximum
        "DELOAD" -> ProgressionReason.Deload(value ?: 0.0)
        "ADD_DURATION" -> ProgressionReason.AddDuration(setNumber ?: 1, value?.toInt() ?: 0)
        "ADD_LOAD_DURATION" -> ProgressionReason.AddLoadDuration(value ?: 0.0, setNumber ?: 0)
        else -> null
    }
}
