package be.noulez.body.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Mini-graphique sans axes (tendance du poids sur l'accueil). */
@Composable
fun Sparkline(values: List<Double>, description: String, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.semantics { contentDescription = description }) {
        if (values.size < 2) return@Canvas
        val min = values.min()
        val max = values.max()
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val stepX = size.width / (values.size - 1)
        val pad = 4f
        val h = size.height - 2 * pad
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = pad + h - ((v - min) / range * h).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 4f, cap = StrokeCap.Round))
        val lastY = pad + h - ((values.last() - min) / range * h).toFloat()
        drawCircle(color, radius = 6f, center = Offset(size.width, lastY))
    }
}
