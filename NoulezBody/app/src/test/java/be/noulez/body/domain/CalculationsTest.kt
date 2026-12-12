package be.noulez.body.domain

import be.noulez.body.domain.calc.AgeCalculator
import be.noulez.body.domain.calc.BmiCalculator
import be.noulez.body.domain.calc.BmiCategory
import be.noulez.body.domain.calc.DoneSet
import be.noulez.body.domain.calc.ExerciseSession
import be.noulez.body.domain.calc.OneRepMax
import be.noulez.body.domain.calc.RecordType
import be.noulez.body.domain.calc.RecordsCalculator
import be.noulez.body.domain.calc.TrainingStats
import be.noulez.body.domain.calc.VolumeCalculator
import be.noulez.body.domain.calc.WeightDeltaCalculator
import be.noulez.body.domain.calc.WeightPoint
import be.noulez.body.domain.progression.ProgressionReason
import be.noulez.body.domain.progression.ReasonCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class BmiTest {
    @Test fun `imc arrondi a une decimale`() {
        assertEquals(22.9, BmiCalculator.bmi(70.0, 175.0)!!, 1e-9) // 70 / 1,75² = 22,857
        assertEquals(24.7, BmiCalculator.bmi(80.0, 180.0)!!, 1e-9) // 24,691
    }

    @Test fun `imc indisponible sans taille`() {
        assertNull(BmiCalculator.bmi(70.0, null))
        assertNull(BmiCalculator.bmi(70.0, 0.0))
        assertNull(BmiCalculator.bmi(null, 175.0))
    }

    @Test fun `categories OMS aux bornes`() {
        assertEquals(BmiCategory.UNDERWEIGHT, BmiCalculator.category(18.4))
        assertEquals(BmiCategory.NORMAL, BmiCalculator.category(18.5))
        assertEquals(BmiCategory.NORMAL, BmiCalculator.category(24.9))
        assertEquals(BmiCategory.OVERWEIGHT, BmiCalculator.category(25.0))
        assertEquals(BmiCategory.OVERWEIGHT, BmiCalculator.category(29.9))
        assertEquals(BmiCategory.OBESE, BmiCalculator.category(30.0))
    }

    @Test fun `age calcule`() {
        assertEquals(35, AgeCalculator.age(LocalDate.of(1990, 12, 13), LocalDate.of(2026, 12, 12)))
        assertEquals(36, AgeCalculator.age(LocalDate.of(1990, 12, 12), LocalDate.of(2026, 12, 12)))
        assertNull(AgeCalculator.age(null, LocalDate.of(2026, 1, 1)))
    }
}

class WeightDeltaTest {
    private val d = LocalDate.of(2026, 12, 12)

    @Test fun `ecarts depuis la derniere mesure et la premiere`() {
        val points = listOf(WeightPoint(d.minusDays(40), 82.0), WeightPoint(d.minusDays(7), 80.4), WeightPoint(d, 79.9))
        val r = WeightDeltaCalculator.compute(points, 180.0)
        assertEquals(-0.5, r.deltaSincePreviousKg!!, 1e-9)
        assertEquals(-2.1, r.deltaSinceFirstKg!!, 1e-9)
        assertEquals(-2.1, r.delta30DaysKg!!, 1e-9) // référence : mesure d'il y a 40 jours
        assertEquals(24.7, r.bmiLatest!!, 1e-9)
        assertEquals(-0.1, r.deltaBmiSincePrevious!!, 1e-9) // 24,8 → 24,7
    }

    @Test fun `ecart 30 jours sans mesure ancienne utilise la plus ancienne de la fenetre`() {
        val points = listOf(WeightPoint(d.minusDays(20), 81.0), WeightPoint(d.minusDays(10), 80.0), WeightPoint(d, 79.0))
        assertEquals(-2.0, WeightDeltaCalculator.compute(points, null).delta30DaysKg!!, 1e-9)
    }

    @Test fun `une seule mesure - pas d ecart`() {
        val r = WeightDeltaCalculator.compute(listOf(WeightPoint(d, 80.0)), null)
        assertNull(r.deltaSincePreviousKg)
        assertNull(r.deltaSinceFirstKg)
        assertNull(r.delta30DaysKg)
        assertNull(r.bmiLatest)
    }

    @Test fun `ordre d entree indifferent`() {
        val r = WeightDeltaCalculator.compute(listOf(WeightPoint(d, 79.0), WeightPoint(d.minusDays(1), 80.0)), null)
        assertEquals(-1.0, r.deltaSincePreviousKg!!, 1e-9)
    }

    @Test fun `moyenne mobile sur 7 mesures`() {
        val values = (1..9).map { it.toDouble() }
        val ma = WeightDeltaCalculator.movingAverage(values, 7)
        assertEquals(1.0, ma[0], 1e-9)
        assertEquals(4.0, ma[6], 1e-9)
        assertEquals(6.0, ma[8], 1e-9)
    }
}

class TrainingCalculationsTest {
    @Test fun `1RM Epley`() {
        assertEquals(133.3, OneRepMax.epley(100.0, 10)!!, 1e-9)
        assertEquals(103.3, OneRepMax.epley(100.0, 1)!!, 1e-9)
        assertEquals(140.0, OneRepMax.epley(100.0, 12)!!, 1e-9)
        assertNull(OneRepMax.epley(100.0, 13))
        assertNull(OneRepMax.epley(100.0, 0))
        assertNull(OneRepMax.epley(0.0, 5))
        assertNull(OneRepMax.epley(null, 5))
    }

    private fun s(w: Double?, r: Int?, done: Boolean = true, warm: Boolean = false, rest: Int? = null) =
        DoneSet(w, r, null, done, warm, rest)

    @Test fun `volume hors echauffement et series non realisees`() {
        val sets = listOf(s(20.0, 10, warm = true), s(60.0, 10), s(60.0, 8), s(60.0, 10, done = false), s(null, 12))
        assertEquals(1080.0, VolumeCalculator.volume(sets), 1e-9)
        assertEquals(60.0, VolumeCalculator.maxWeight(sets)!!, 1e-9)
        assertEquals(80.0, VolumeCalculator.bestEstimated1Rm(sets)!!, 1e-9)
        assertEquals(600.0, VolumeCalculator.bestSetVolume(sets)!!, 1e-9)
    }

    @Test fun `repos moyen`() {
        assertEquals(75.0, VolumeCalculator.averageRest(listOf(s(1.0, 1, rest = 60), s(1.0, 1, rest = 90), s(1.0, 1)))!!, 1e-9)
        assertNull(VolumeCalculator.averageRest(listOf(s(1.0, 1))))
    }

    @Test fun `seances par mois et par semaine`() {
        val dates = listOf(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 10))
        val perMonth = TrainingStats.countPerMonth(dates)
        assertEquals(1, perMonth[YearMonth.of(2026, 11)])
        assertEquals(3, perMonth[YearMonth.of(2026, 12)])
        val perWeek = TrainingStats.countPerWeek(dates)
        assertEquals(3, perWeek[LocalDate.of(2026, 11, 30)]) // lundi 30/11
        assertEquals(1, perWeek[LocalDate.of(2026, 12, 7)])
        assertEquals(3, TrainingStats.countInMonth(dates, YearMonth.of(2026, 12)))
    }

    @Test fun `serie de semaines consecutives`() {
        val today = LocalDate.of(2026, 12, 12) // samedi
        val dates = listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 2), LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 3))
        assertEquals(3, TrainingStats.weekStreak(dates, today))
        // Semaine courante vide : la série reste vivante depuis la semaine précédente.
        assertEquals(2, TrainingStats.weekStreak(listOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 11, 24)), today))
        assertEquals(0, TrainingStats.weekStreak(listOf(LocalDate.of(2026, 11, 1)), today))
    }

    @Test fun `records detectes chronologiquement`() {
        val d = LocalDate.of(2026, 12, 1)
        val sessions = listOf(
            ExerciseSession(1, d, 7, "Squat", listOf(s(100.0, 5))),
            ExerciseSession(2, d.plusDays(3), 7, "Squat", listOf(s(100.0, 8))),
            ExerciseSession(3, d.plusDays(6), 7, "Squat", listOf(s(105.0, 3))),
        )
        val events = RecordsCalculator.recordEvents(sessions)
        assertEquals(listOf(RecordType.MAX_WEIGHT), events.filter { it.workoutId == 3L }.map { it.type })
        assertEquals(listOf(RecordType.ESTIMATED_1RM), events.filter { it.workoutId == 2L }.map { it.type })
        assertEquals(0, events.count { it.workoutId == 1L })
        val pr = RecordsCalculator.records(sessions)
        assertEquals(105.0, pr.maxWeightKg!!, 1e-9)
        assertEquals(126.7, pr.best1RmKg!!, 1e-9)
        assertEquals(800.0, pr.bestSessionVolume!!, 1e-9)
    }

    @Test fun `codec de justification aller-retour`() {
        listOf(
            ProgressionReason.FirstTime, ProgressionReason.PlanChanged, ProgressionReason.Consolidate(2),
            ProgressionReason.AddRep(3), ProgressionReason.AddLoad(2.5, 8), ProgressionReason.ReduceRest(55),
            ProgressionReason.AtMaximum, ProgressionReason.Deload(2.0), ProgressionReason.AddDuration(1, 5),
            ProgressionReason.AddLoadDuration(1.0, 30),
        ).forEach {
            val e = ReasonCodec.encode(it)
            assertEquals(it, ReasonCodec.decode(e.code, e.setNumber, e.value))
        }
    }
}
