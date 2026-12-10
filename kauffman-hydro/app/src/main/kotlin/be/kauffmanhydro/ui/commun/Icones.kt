package be.kauffmanhydro.ui.commun

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Quelques icônes dessinées (le jeu d'icônes de base ne les contient pas). */
object IconesHydro {
    private fun icone(nom: String, chemin: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(nom, 24.dp, 24.dp, 24f, 24f).apply { path(fill = SolidColor(Color.Black), pathBuilder = chemin) }.build()

    val Nuage: ImageVector = icone("nuage") {
        moveTo(3f, 3f); lineTo(5f, 3f); lineTo(5f, 19f); lineTo(21f, 19f); lineTo(21f, 21f); lineTo(3f, 21f); close()
        listOf(8f to 15f, 11f to 12f, 14f to 13f, 17f to 8f, 19f to 6f).forEach { (x, y) ->
            moveTo(x - 1.5f, y); arcToRelative(1.5f, 1.5f, 0f, true, true, 3f, 0f); arcToRelative(1.5f, 1.5f, 0f, true, true, -3f, 0f); close()
        }
    }
    val Barres: ImageVector = icone("barres") {
        moveTo(4f, 4f); lineTo(12f, 4f); lineTo(12f, 7f); lineTo(4f, 7f); close()
        moveTo(4f, 9f); lineTo(20f, 9f); lineTo(20f, 12f); lineTo(4f, 12f); close()
        moveTo(4f, 14f); lineTo(16f, 14f); lineTo(16f, 17f); lineTo(4f, 17f); close()
        moveTo(4f, 19f); lineTo(8f, 19f); lineTo(8f, 22f); lineTo(4f, 22f); close()
    }
    val Goutte: ImageVector = icone("goutte") {
        moveTo(12f, 2.5f); curveTo(12f, 2.5f, 5.5f, 9.6f, 5.5f, 14.2f)
        arcToRelative(6.5f, 6.5f, 0f, false, false, 13f, 0f); curveTo(18.5f, 9.6f, 12f, 2.5f, 12f, 2.5f); close()
    }
    val Regle: ImageVector = icone("regle") {
        moveTo(9f, 2f); lineTo(15f, 2f); lineTo(15f, 22f); lineTo(9f, 22f); close()
        moveTo(15f, 5f); lineTo(18f, 5f); lineTo(18f, 6.5f); lineTo(15f, 6.5f); close()
        moveTo(15f, 10f); lineTo(19f, 10f); lineTo(19f, 11.5f); lineTo(15f, 11.5f); close()
        moveTo(15f, 15f); lineTo(18f, 15f); lineTo(18f, 16.5f); lineTo(15f, 16.5f); close()
    }
}
