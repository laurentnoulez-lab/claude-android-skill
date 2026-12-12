package be.noulez.body.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import be.noulez.body.MainActivity
import be.noulez.body.R
import be.noulez.body.data.db.NoulezDatabase
import be.noulez.body.data.db.entity.BodyWeightEntity
import be.noulez.body.data.db.entity.UserProfileEntity
import be.noulez.body.domain.model.Sex
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/**
 * Mise en page avec une grande police système (×1,3) sur un écran étroit (320 dp) : les libellés ne
 * doivent pas être écrasés (défaut constaté sur téléphone réel : « Date de naissance » affiché une
 * lettre par ligne dans la carte Profil). Captures dans app/build/screenshots/police-*.png.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeFontLayoutTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)

    /** Police agrandie avant le lancement de l'activité. */
    @get:Rule(order = 1) val fontScale = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(1.3f)
        override fun after() = RuntimeEnvironment.setFontScale(1.0f)
    }

    @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var db: NoulezDatabase

    @Before fun setUp() {
        hilt.inject()
        runBlocking {
            db.bodyDao().upsertProfile(UserProfileEntity(birthDate = LocalDate.of(1989, 10, 28), sex = Sex.MALE, heightCm = 181.0))
            db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.now().minusDays(20), weightKg = 87.4))
            db.bodyDao().insertWeight(BodyWeightEntity(date = LocalDate.now(), weightKg = 86.0))
        }
    }

    private fun str(id: Int) = compose.activity.getString(id)

    /** Onglet de la barre inférieure (un titre de section peut porter le même texte). */
    private fun tab(id: Int) = compose.onNode(hasText(str(id)) and hasClickAction()).performClick()

    private fun screenshot(name: String) {
        runCatching {
            compose.waitForIdle()
            val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screenshots").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun lineCount(text: String): Int {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.first().lineCount
    }

    @Test
    fun profileLabelsStayReadableWithLargeFont() {
        assertEquals(1.3f, compose.activity.resources.configuration.fontScale)
        screenshot("police-accueil")
        tab(R.string.nav_body)
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.body_birth_date)), 10_000)
        screenshot("police-corps")
        listOf(R.string.body_birth_date, R.string.body_sex, R.string.body_height).forEach {
            // Avant correction : une lettre par ligne (≈ 17 lignes). Deux lignes au plus sont admises.
            val lines = lineCount(str(it))
            assertTrue("« ${str(it)} » écrasé : $lines lignes", lines <= 2)
        }

        // Graphique du poids, titré, sur l'écran Corps.
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("chart")
        compose.onNode(hasText(str(R.string.stats_weight)) and hasAnyAncestor(hasScrollToIndexAction())).assertExists()
        screenshot("police-corps-graphique")

        tab(R.string.nav_stats)
        // Titre visible des graphiques (défaut corrigé : seul TalkBack le connaissait).
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_weight)), 10_000)
        compose.waitUntilAtLeastOneExists(hasText(str(R.string.stats_bmi)), 10_000)
        screenshot("police-statistiques")
        tab(R.string.nav_programs)
        screenshot("police-entrainements")
        tab(R.string.nav_exercises)
        screenshot("police-exercices")
    }
}
