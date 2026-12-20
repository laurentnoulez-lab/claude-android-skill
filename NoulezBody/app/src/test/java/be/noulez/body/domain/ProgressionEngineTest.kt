package be.noulez.body.domain

import be.noulez.body.domain.model.MeasureType
import be.noulez.body.domain.progression.ExerciseParams
import be.noulez.body.domain.progression.Performance
import be.noulez.body.domain.progression.PerformedSet
import be.noulez.body.domain.progression.ProgressionConfig
import be.noulez.body.domain.progression.ProgressionEngine
import be.noulez.body.domain.progression.ProgressionReason
import be.noulez.body.domain.progression.ProgressionResult
import be.noulez.body.domain.progression.SetTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionEngineTest {

    private val reps = ExerciseParams(MeasureType.REPS, incrementKg = 2.5, allowsAddedLoad = true, repRange = 8..12)
    private val duration = ExerciseParams(
        MeasureType.DURATION, incrementKg = 2.5, allowsAddedLoad = true, durationRange = 30..60,
    )
    private val engine = ProgressionEngine()

    private fun t(w: Double?, r: Int?, rest: Int = 60, warm: Boolean = false, d: Int? = null) = SetTarget(w, r, d, rest, warm)

    /** Série réalisée exactement à la cible (ou avec les valeurs effectives fournies). */
    private fun done(target: SetTarget, reps: Int? = target.reps, weight: Double? = target.weightKg, dur: Int? = target.durationSec, completed: Boolean = true) =
        PerformedSet(target, weight, reps, dur, completed)

    private fun perf(date: Long, vararg sets: PerformedSet) = Performance(date, sets.toList())

    private fun assertOneVariable(result: ProgressionResult) {
        val changed = mutableSetOf<String>()
        result.base.zip(result.targets).forEach { (b, n) ->
            if (b.weightKg != n.weightKg) changed += "weight"
            if (b.reps != n.reps && !(changed.contains("weight"))) changed += "reps"
            if (b.restSec != n.restSec) changed += "rest"
            if (b.durationSec != n.durationSec && !(changed.contains("weight"))) changed += "duration"
        }
        assertTrue("Plusieurs variables modifiées : $changed", changed.size <= 1)
    }

    @Test
    fun `sans historique les cibles planifiees sont reprises`() {
        val planned = listOf(t(60.0, 10), t(60.0, 10))
        val r = engine.suggest(planned, emptyList(), reps)
        assertEquals(planned, r.targets)
        assertEquals(ProgressionReason.FirstTime, r.reason)
        assertTrue(r.changedIndices.isEmpty())
    }

    @Test
    fun `plan modifie apres la derniere realisation prime sur l historique`() {
        val planned = listOf(t(80.0, 8))
        val history = listOf(perf(1_000, done(t(60.0, 10))))
        val r = engine.suggest(planned, history, reps, planUpdatedAt = 2_000)
        assertEquals(planned, r.targets)
        assertEquals(ProgressionReason.PlanChanged, r.reason)
    }

    @Test
    fun `toutes les series reussies sous le max - plus une rep sur la premiere serie seulement`() {
        val planned = listOf(t(60.0, 10), t(60.0, 10), t(60.0, 10))
        val history = listOf(perf(1, done(t(60.0, 10)), done(t(60.0, 10)), done(t(60.0, 10))))
        val r = engine.suggest(planned, history, reps)
        assertEquals(listOf(11, 10, 10), r.targets.map { it.reps })
        assertEquals(listOf(60.0, 60.0, 60.0), r.targets.map { it.weightKg })
        assertEquals(ProgressionReason.AddRep(1), r.reason)
        assertEquals(setOf(0), r.changedIndices)
        assertOneVariable(r)
    }

    @Test
    fun `la rep est ajoutee a la premiere serie qui n est pas au maximum`() {
        val history = listOf(perf(1, done(t(60.0, 12)), done(t(60.0, 11)), done(t(60.0, 10))))
        val r = engine.suggest(listOf(t(60.0, 10), t(60.0, 10), t(60.0, 10)), history, reps)
        assertEquals(listOf(12, 12, 10), r.targets.map { it.reps })
        assertEquals(ProgressionReason.AddRep(2), r.reason)
    }

    @Test
    fun `toutes les series au max - un increment de charge et reps a effort equivalent`() {
        // 1.6.4 : 60 × 12 (1RM estimé 84 kg) → 62,5 kg × 10, et non plus × 8 (minimum de la fourchette).
        val history = listOf(perf(1, done(t(60.0, 12)), done(t(60.0, 12))))
        val r = engine.suggest(listOf(t(60.0, 10), t(60.0, 10)), history, reps)
        assertEquals(listOf(62.5, 62.5), r.targets.map { it.weightKg })
        assertEquals(listOf(10, 10), r.targets.map { it.reps })
        assertEquals(ProgressionReason.AddLoad(2.5, 10), r.reason)
    }

    @Test
    fun `cas signale - 120 kg x 15 donne 122,5 kg x 14 et non x 8`() {
        val params = reps.copy(repRange = 8..15)
        val history = listOf(perf(1, done(t(120.0, 15)), done(t(120.0, 15)), done(t(120.0, 15))))
        val r = engine.suggest(List(3) { t(120.0, 15) }, history, params)
        assertEquals(List(3) { 122.5 }, r.targets.map { it.weightKg })
        assertEquals(List(3) { 14 }, r.targets.map { it.reps })
        assertOneVariable(r)
    }

    @Test
    fun `repetitions apres hausse de charge - bornes`() {
        fun f(w: Double, r: Int, n: Double, range: IntRange) = ProgressionEngine.repsAfterLoadIncrease(w, r, n, range)
        assertEquals(9, f(40.0, 12, 42.5, 8..12))
        assertEquals(8, f(10.0, 12, 11.0, 8..12))   // +10 % : 8,2 → 8
        assertEquals(8, f(20.0, 12, 22.0, 8..12))   // jamais sous le minimum de la fourchette
        assertEquals(8, f(0.0, 12, 2.5, 8..12))     // premier lest : minimum
        assertEquals(5, f(100.0, 6, 102.5, 4..6))   // toujours moins de reps qu'avant
    }

    @Test
    fun `poids du corps sans charge au max - ajout d un lest`() {
        val history = listOf(perf(1, done(t(null, 12)), done(t(null, 12))))
        val r = engine.suggest(listOf(t(null, 10), t(null, 10)), history, reps)
        assertEquals(listOf(2.5, 2.5), r.targets.map { it.weightKg })
    }

    @Test
    fun `une serie echouee - cibles inchangees`() {
        val history = listOf(perf(1, done(t(60.0, 10)), done(t(60.0, 10), reps = 8)))
        val r = engine.suggest(listOf(t(60.0, 10), t(60.0, 10)), history, reps)
        assertEquals(listOf(t(60.0, 10), t(60.0, 10)), r.targets)
        assertEquals(ProgressionReason.Consolidate(1), r.reason)
        assertTrue(r.changedIndices.isEmpty())
    }

    @Test
    fun `une serie non cochee compte comme un echec`() {
        val history = listOf(perf(1, done(t(60.0, 10)), done(t(60.0, 10), completed = false)))
        val r = engine.suggest(listOf(t(60.0, 10), t(60.0, 10)), history, reps)
        assertEquals(ProgressionReason.Consolidate(1), r.reason)
    }

    @Test
    fun `charge effective inferieure a la cible compte comme un echec`() {
        val history = listOf(perf(1, done(t(60.0, 10), weight = 57.5)))
        val r = engine.suggest(listOf(t(60.0, 10)), history, reps)
        assertEquals(ProgressionReason.Consolidate(1), r.reason)
    }

    @Test
    fun `deux echecs consecutifs au meme niveau - decharge d un increment`() {
        val history = listOf(
            perf(2, done(t(100.0, 8), reps = 6)),
            perf(1, done(t(100.0, 8), reps = 7)),
        )
        val r = engine.suggest(listOf(t(100.0, 8)), history, reps)
        assertEquals(97.5, r.targets[0].weightKg!!, 1e-9)
        assertEquals(8, r.targets[0].reps)
        assertEquals(ProgressionReason.Deload(2.5), r.reason)
        assertOneVariable(r)
    }

    @Test
    fun `la decharge ne depasse jamais 10 pourcents`() {
        val history = listOf(perf(2, done(t(20.0, 8), reps = 5)), perf(1, done(t(20.0, 8), reps = 6)))
        val r = engine.suggest(listOf(t(20.0, 8)), history, reps)
        assertEquals(18.0, r.targets[0].weightKg!!, 1e-9)
        assertEquals(ProgressionReason.Deload(2.0), r.reason)
        assertEquals(2.0, ProgressionEngine.deloadAmount(20.0, 2.5, 0.10), 1e-9)
        assertEquals(1.75, ProgressionEngine.deloadAmount(17.5, 2.5, 0.10), 1e-9)
    }

    @Test
    fun `deux echecs a des niveaux differents - pas de decharge`() {
        val history = listOf(perf(2, done(t(102.5, 8), reps = 6)), perf(1, done(t(100.0, 8), reps = 7)))
        val r = engine.suggest(listOf(t(100.0, 8)), history, reps)
        assertEquals(ProgressionReason.Consolidate(1), r.reason)
        assertEquals(102.5, r.targets[0].weightKg!!, 1e-9)
    }

    @Test
    fun `decharge desactivee - consolidation`() {
        val e = ProgressionEngine(ProgressionConfig(deloadEnabled = false))
        val history = listOf(perf(2, done(t(100.0, 8), reps = 6)), perf(1, done(t(100.0, 8), reps = 7)))
        assertEquals(ProgressionReason.Consolidate(1), e.suggest(listOf(t(100.0, 8)), history, reps).reason)
    }

    @Test
    fun `les series d echauffement sont ignorees`() {
        val planned = listOf(t(20.0, 10, warm = true), t(60.0, 10), t(60.0, 10))
        val history = listOf(
            perf(1, done(t(20.0, 10, warm = true), reps = 3, completed = false), done(t(60.0, 10)), done(t(60.0, 10))),
        )
        val r = engine.suggest(planned, history, reps)
        assertEquals(t(20.0, 10, warm = true), r.targets[0])
        assertEquals(listOf(10, 11, 10), r.targets.map { it.reps })
        assertEquals(ProgressionReason.AddRep(2), r.reason)
    }

    @Test
    fun `historique compose uniquement d echauffements - cibles planifiees`() {
        val history = listOf(perf(1, done(t(20.0, 10, warm = true))))
        val r = engine.suggest(listOf(t(60.0, 10)), history, reps)
        assertEquals(ProgressionReason.FirstTime, r.reason)
    }

    @Test
    fun `charge maximale atteinte avec option repos - moins 5 secondes de repos`() {
        val e = ProgressionEngine(ProgressionConfig(restReductionEnabled = true, restFloorSec = 30))
        val params = reps.copy(maxWeightKg = 60.0)
        val history = listOf(perf(1, done(t(60.0, 12, rest = 90)), done(t(60.0, 12, rest = 90))))
        val r = e.suggest(listOf(t(60.0, 10), t(60.0, 10)), history, params)
        assertEquals(listOf(85, 85), r.targets.map { it.restSec })
        assertEquals(listOf(60.0, 60.0), r.targets.map { it.weightKg })
        assertEquals(listOf(12, 12), r.targets.map { it.reps })
        assertEquals(ProgressionReason.ReduceRest(85), r.reason)
        assertOneVariable(r)
    }

    @Test
    fun `repos au plancher - maintien`() {
        val e = ProgressionEngine(ProgressionConfig(restReductionEnabled = true, restFloorSec = 30))
        val history = listOf(perf(1, done(t(60.0, 12, rest = 30))))
        val r = e.suggest(listOf(t(60.0, 10)), history, reps.copy(maxWeightKg = 61.0))
        assertEquals(ProgressionReason.AtMaximum, r.reason)
        assertEquals(30, r.targets[0].restSec)
    }

    @Test
    fun `repos jamais sous le plancher`() {
        val e = ProgressionEngine(ProgressionConfig(restReductionEnabled = true, restFloorSec = 30))
        val history = listOf(perf(1, done(t(60.0, 12, rest = 33))))
        val r = e.suggest(listOf(t(60.0, 10)), history, reps.copy(maxWeightKg = 60.0))
        assertEquals(30, r.targets[0].restSec)
    }

    @Test
    fun `charge maximale atteinte sans option repos - maintien`() {
        val history = listOf(perf(1, done(t(60.0, 12))))
        val r = engine.suggest(listOf(t(60.0, 10)), history, reps.copy(maxWeightKg = 60.0))
        assertEquals(ProgressionReason.AtMaximum, r.reason)
        assertEquals(listOf(t(60.0, 12)), r.targets)
    }

    @Test
    fun `duree - plus 5 secondes sur une seule serie`() {
        val history = listOf(perf(1, done(t(null, null, d = 30)), done(t(null, null, d = 30))))
        val r = engine.suggest(listOf(t(null, null, d = 30), t(null, null, d = 30)), history, duration)
        assertEquals(listOf(35, 30), r.targets.map { it.durationSec })
        assertEquals(ProgressionReason.AddDuration(1, 5), r.reason)
        assertOneVariable(r)
    }

    @Test
    fun `duree plafonnee au maximum de la fourchette`() {
        val history = listOf(perf(1, done(t(null, null, d = 58))))
        val r = engine.suggest(listOf(t(null, null, d = 30)), history, duration)
        assertEquals(60, r.targets[0].durationSec)
        assertEquals(ProgressionReason.AddDuration(1, 2), r.reason)
    }

    @Test
    fun `duree echouee - consolidation`() {
        val history = listOf(perf(1, done(t(null, null, d = 45), dur = 40)))
        val r = engine.suggest(listOf(t(null, null, d = 30)), history, duration)
        assertEquals(ProgressionReason.Consolidate(1), r.reason)
        assertEquals(45, r.targets[0].durationSec)
    }

    @Test
    fun `duree au maximum partout - ajout de lest et duree au minimum`() {
        val history = listOf(perf(1, done(t(null, null, d = 60)), done(t(null, null, d = 60))))
        val r = engine.suggest(listOf(t(null, null, d = 30), t(null, null, d = 30)), history, duration)
        assertEquals(listOf(2.5, 2.5), r.targets.map { it.weightKg })
        assertEquals(listOf(30, 30), r.targets.map { it.durationSec })
        assertEquals(ProgressionReason.AddLoadDuration(2.5, 30), r.reason)
    }

    @Test
    fun `duree au maximum lest desactive - la duree continue de progresser`() {
        val e = ProgressionEngine(ProgressionConfig(durationAddLoadEnabled = false))
        val history = listOf(perf(1, done(t(null, null, d = 60)), done(t(null, null, d = 60))))
        val r = e.suggest(listOf(t(null, null, d = 30), t(null, null, d = 30)), history, duration)
        assertEquals(listOf(65, 60), r.targets.map { it.durationSec })
        assertEquals(listOf(null, null), r.targets.map { it.weightKg })
    }

    @Test
    fun `duree au maximum exercice sans lest possible - la duree continue`() {
        val history = listOf(perf(1, done(t(null, null, d = 60))))
        val r = engine.suggest(listOf(t(null, null, d = 30)), history, duration.copy(allowsAddedLoad = false))
        assertEquals(65, r.targets[0].durationSec)
    }

    @Test
    fun `plus de series planifiees que realisees - la derniere est recopiee`() {
        val history = listOf(perf(1, done(t(60.0, 10)), done(t(57.5, 9))))
        val r = engine.suggest(listOf(t(60.0, 10), t(60.0, 10), t(60.0, 10)), history, reps)
        assertEquals(listOf(60.0, 57.5, 57.5), r.base.map { it.weightKg })
        assertEquals(listOf(11, 9, 9), r.targets.map { it.reps })
    }

    @Test
    fun `la reference est la realisation la plus recente`() {
        val history = listOf(perf(2, done(t(62.5, 8))), perf(1, done(t(60.0, 12))))
        val r = engine.suggest(listOf(t(60.0, 10)), history, reps)
        assertEquals(62.5, r.targets[0].weightKg!!, 1e-9)
        assertEquals(9, r.targets[0].reps)
    }

    @Test
    fun `progression continue sur plusieurs seances une variable a la fois`() {
        var targets = listOf(t(60.0, 8), t(60.0, 8))
        val params = reps.copy(repRange = 8..10)
        val history = mutableListOf<Performance>()
        val seen = mutableListOf<ProgressionReason>()
        repeat(6) { i ->
            val r = engine.suggest(listOf(t(60.0, 8), t(60.0, 8)), history, params)
            assertOneVariable(r)
            seen += r.reason
            targets = r.targets
            history.add(0, perf(i.toLong() + 1, *targets.map { done(it) }.toTypedArray()))
        }
        // 8/8 → 9/8 → 9/9 → 10/9 → 10/10 → charge +2,5 (8/8)
        assertEquals(ProgressionReason.AddLoad(2.5, 8), seen[5])
        assertEquals(listOf(62.5, 62.5), targets.map { it.weightKg })
    }
}
