package be.noulez.body.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import be.noulez.body.R
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Chaîne complète d'un widget posé sur l'écran d'accueil (1.6.1) : récepteur → session Glance
 * exécutée par WorkManager → vues distantes publiées. Garde-fou contre le widget qui reste sur
 * « Chargement… ».
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class WidgetPipelineTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var nextId = 1

    @Before fun setUp() {
        hilt.inject()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context, Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
    }

    private fun texts(v: View?): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** Pose un widget comme le ferait le lanceur, demande sa mise à jour et renvoie les textes affichés. */
    private fun render(receiver: Class<out AppWidgetProvider>, widget: GlanceAppWidget): List<String> {
        val shadow = shadowOf(AppWidgetManager.getInstance(context))
        val info = AppWidgetProviderInfo().apply {
            provider = ComponentName(context, receiver)
            initialLayout = androidx.glance.appwidget.R.layout.glance_default_loading_layout
        }
        shadow.addInstalledProvider(info)
        // Widget lié sans passer par onUpdate (hors Robolectric, le récepteur reçoit un PendingResult).
        val id = nextId++
        shadow.addBoundWidget(id, info)
        runBlocking { widget.update(context, GlanceAppWidgetManager(context).getGlanceIdBy(id)) }
        // La session Glance tourne sur le fil principal : on fait avancer son horloge.
        repeat(100) { ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS); Thread.sleep(10) }
        return texts(shadow.getViewFor(id))
    }

    @Test fun `le widget entrainement quitte l'ecran de chargement`() {
        val t = render(TrainingWidgetReceiver::class.java, TrainingWidget())
        assertTrue("Textes affichés : $t", context.getString(R.string.home_free_workout) in t)
    }

    @Test fun `le widget statistiques quitte l'ecran de chargement`() {
        val t = render(StatsWidgetReceiver::class.java, StatsWidget())
        assertTrue("Textes affichés : $t", context.getString(R.string.widget_total) in t)
    }

    @Test fun `premiere lecture bornee et sans exception`() = runBlocking {
        // Lecture qui ne répond jamais : valeur par défaut après le délai.
        assertEquals("défaut", loadInitial("défaut", timeoutMs = 50) { awaitCancellation() })
        // Lecture en erreur : valeur par défaut.
        assertEquals("défaut", loadInitial("défaut") { error("base indisponible") })
        // Lecture normale.
        assertEquals("ok", loadInitial("défaut") { "ok" })
    }
}
