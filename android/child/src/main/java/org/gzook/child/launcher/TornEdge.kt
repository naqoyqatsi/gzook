package org.gzook.child.launcher

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * The top panel's outline, with a bottom edge like torn paper around [edge] pixels from the top. The
 * same [seed] gives the same tear, so it doesn't change between frames. [depth] scales how far the
 * edge waves up and down.
 */
fun tornPanel(width: Float, edge: Float, unit: Float, seed: Int = 7, depth: Float = 1f): Path {
    val random = Random(seed)
    val step = 9 * unit
    val points = generateSequence(0f) { it + step * (0.5f + random.nextFloat()) }
        .takeWhile { it < width }
        .map { x ->
            val wave = sin(x / width * 2 * PI + 0.8).toFloat() * 26 * unit + sin(x / width * 7 * PI).toFloat() * 7 * unit
            Offset(x, edge + (wave + (random.nextFloat() - 0.5f) * 9 * unit) * depth)
        }
        .toList() + Offset(width, edge + sin(2 * PI + 0.8).toFloat() * 26 * unit * depth)
    return Path().apply {
        moveTo(0f, 0f)
        lineTo(width, 0f)
        for (point in points.asReversed()) lineTo(point.x, point.y)
        close()
    }
}
