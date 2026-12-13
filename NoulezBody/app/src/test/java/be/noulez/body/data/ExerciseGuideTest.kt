package be.noulez.body.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import be.noulez.body.core.matchesSearch
import be.noulez.body.data.db.GuideSeedData
import be.noulez.body.data.db.SeedData
import be.noulez.body.data.guide.ExerciseGuides
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Contenu des fiches embarquées et cohérence avec la table des exercices ([GuideSeedData]). */
@RunWith(RobolectricTestRunner::class)
class ExerciseGuideTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun `les 77 fiches sont completes et coherentes avec la table des exercices`() = runTest {
        val catalog = ExerciseGuides.catalog(context)
        assertEquals(77, catalog.guides.size)
        assertEquals(8, catalog.categories.size)
        assertEquals(77, catalog.guides.map { it.id }.toSet().size)
        assertEquals(77, catalog.guides.map { it.name.lowercase() }.toSet().size)
        // Même identifiant et même nom, dans le même ordre, que la table utilisée par la migration.
        assertEquals(catalog.guides.sortedBy { it.order }.map { it.id to it.name }, GuideSeedData.guides.map { it.id to it.name })
        assertEquals(77, catalog.byCategory().sumOf { it.second.size })
        catalog.guides.forEach { g ->
            assertTrue(g.id, g.explanation.startPosition.isNotBlank() && g.explanation.execution.isNotBlank())
            assertTrue(g.id, g.explanation.keyPoints.isNotEmpty() && g.primaryMuscles.isNotEmpty())
            assertTrue(g.id, g.category.id in catalog.categories.map { it.id })
            val bytes = context.assets.open(g.schemaAsset).use { it.readBytes() }
            assertEquals(g.id, "WEBP", String(bytes, 8, 4, Charsets.US_ASCII))
        }
    }

    @Test fun `correspondances du jeu initial`() {
        val seedNames = SeedData.exercises.map { it.name }.toSet()
        GuideSeedData.seedAliases.forEach { (name, id) ->
            assertTrue(name, name in seedNames)
            assertTrue(id, GuideSeedData.isKnown(id))
        }
        assertEquals(28, GuideSeedData.seedAliases.size)
        assertEquals("14-squat-classique", GuideSeedData.guideIdForName(" squat "))
        assertEquals("73-planche", GuideSeedData.guideIdForName("Planche"))
        assertEquals("73-planche", GuideSeedData.guideIdForName("Gainage (planche)"))
        assertNull(GuideSeedData.guideIdForName("Hip thrust"))
        assertFalse(GuideSeedData.isKnown("99-inconnu"))
        assertNotNull(GuideSeedData.guides.firstOrNull { it.id == "04-rameur" })
    }

    @Test fun `recherche sans accents ni majuscules`() {
        assertTrue(matchesSearch("elevation", "Élévation latérale"))
        assertTrue(matchesSearch("DEVELOPPE", "Développé couché"))
        assertTrue(matchesSearch("  ", "x"))
        assertTrue(matchesSearch("poitrine", "Pompes", null, "Poitrine"))
        assertFalse(matchesSearch("squat", "Pompes"))
    }
}
