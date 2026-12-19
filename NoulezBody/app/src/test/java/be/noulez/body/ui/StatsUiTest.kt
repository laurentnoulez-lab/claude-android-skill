package be.noulez.body.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.WorkoutLogEntity
import be.noulez.body.domain.model.WorkoutStatus
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * Statistiques : passage « Par semaine » → « Par mois » (et inverse) sur toutes les périodes,
 * qui faisait planter l'application (corrigé en 1.6.0).
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatsUiTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase

    @Before fun setUp() {
        hilt.inject()
        // Séances terminées réparties sur environ 14 mois (2 par semaine une semaine sur deux).
        runBlocking {
            val today = LocalDate.now()
            for (week in 0 until 60 step 2) {
                repeat(2) { d ->
                    val day = today.minusWeeks(week.toLong()).minusDays(d * 2L)
                    val start = day.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                    db.workoutDao().insertWorkout(
                        WorkoutLogEntity(
                            programId = null, sessionId = null, programNameSnapshot = "", sessionNameSnapshot = "S$week-$d",
                            startedAt = start, endedAt = start + 3_600_000, status = WorkoutStatus.COMPLETED,
                        ),
                    )
                }
            }
        }
    }

    private fun str(id: Int) = compose.activity.getString(id)
    private fun label(text: String) = hasText(text) or hasContentDescription(text)
    private fun click(text: String) {
        val node = compose.onAllNodes(label(text) and hasClickAction()).onFirst()
        try { node.performScrollTo() } catch (_: AssertionError) { }
        node.performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun semaineMoisSansPlantage() {
        compose.waitUntilAtLeastOneExists(label(str(R.string.nav_stats)), 10_000)
        click(str(R.string.nav_stats))
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_per_week)), 10_000)
        val periods = listOf(R.string.period_3m, R.string.period_1m, R.string.period_6m, R.string.period_1y, R.string.period_all)
        for (p in periods) {
            click(str(p))
            click(str(R.string.stats_per_week))
            screenshot("stats-semaine")
            click(str(R.string.stats_per_month))
            click(str(R.string.stats_per_week))
            click(str(R.string.stats_per_month))
        }
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_per_month)), 5_000)
        screenshot("33-stats-par-mois")
    }
}
