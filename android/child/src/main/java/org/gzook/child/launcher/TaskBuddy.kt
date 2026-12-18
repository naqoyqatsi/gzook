package org.gzook.child.launcher

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.gzook.child.R
import kotlin.random.Random

/**
 * A small snail that carries one parcel for each of today's tasks [left] and opens the to-do list.
 * Now and then it blinks, waves its eyes or wiggles; it never hurries the child. When the last task
 * is done it dances once, then naps until the next tasks. It keeps still when Android's
 * "Remove animations" is on, and isn't there on a day without tasks.
 */
@Composable
fun TaskBuddy(color: Color, left: Int, total: Int, onClick: () -> Unit) {
    if (total == 0) return
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val blink = remember { Animatable(0f) }
    val wave = remember { Animatable(0f) }
    val hop = remember { Animatable(0f) }
    val tilt = remember { Animatable(0f) }
    val asleep = left == 0

    LaunchedEffect(asleep, still) {
        if (still || asleep) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(20_000, 30_000))
            when (Random.nextInt(3)) {
                0 -> {
                    blink.animateTo(1f, tween(90))
                    blink.animateTo(0f, tween(120))
                }
                1 -> {
                    repeat(2) {
                        wave.animateTo(1f, tween(220))
                        wave.animateTo(-1f, tween(220))
                    }
                    wave.animateTo(0f, tween(180))
                }
                else -> {
                    tilt.animateTo(-0.6f, tween(160))
                    tilt.animateTo(0.6f, tween(220))
                    tilt.animateTo(0f, tween(160))
                }
            }
        }
    }

    // The count before this one, to see the last task being done.
    var before by remember { mutableIntStateOf(left) }
    LaunchedEffect(left) {
        val finished = before > 0 && left == 0
        before = left
        if (!finished || still) return@LaunchedEffect
        repeat(3) { i ->
            launch { tilt.animateTo(if (i % 2 == 0) 1f else -1f, tween(200)) }
            hop.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
            hop.animateTo(0f, tween(200))
        }
        tilt.animateTo(0f, tween(150))
    }

    val lift = with(LocalDensity.current) { 6.dp.toPx() }
    val label = if (asleep) stringResource(R.string.buddy_done) else pluralStringResource(R.plurals.buddy_label, left, left)
    Canvas(
        Modifier
            .size(48.dp, 36.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .graphicsLayer {
                translationY = -hop.value * lift
                rotationZ = tilt.value * 8f
            },
    ) {
        drawSnail(color, parcels = left.coerceAtMost(3), eyesShut = asleep || blink.value > 0.5f, wave = wave.value, asleep = asleep)
    }
}

/** Draws the snail on a 48 by 36 grid. */
private fun DrawScope.drawSnail(color: Color, parcels: Int, eyesShut: Boolean, wave: Float, asleep: Boolean) {
    val u = size.width / 48f
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    val line = Stroke(width = 2f * u, cap = StrokeCap.Round)
    val soft = color.copy(alpha = 0.22f)

    // The foot and the head.
    drawRoundRect(soft, p(4f, 26f), Size(38f * u, 7f * u), CornerRadius(3.5f * u))
    drawRoundRect(color, p(4f, 26f), Size(38f * u, 7f * u), CornerRadius(3.5f * u), style = line)
    drawCircle(soft, 6f * u, p(38f, 23f))
    drawCircle(color, 6f * u, p(38f, 23f), style = line)
    drawArc(color, 20f, 140f, false, p(35f, 22f), Size(6f * u, 4f * u), style = line)

    // The eyes on their stalks, which sway together.
    rotate(wave * 15f, pivot = p(39f, 18f)) {
        for (x in listOf(36f, 43f)) {
            drawLine(color, p(39f, 18f), p(x, 9f), 2f * u, StrokeCap.Round)
            if (eyesShut) {
                drawLine(color, p(x - 1.8f, 8f), p(x + 1.8f, 8f), 2f * u, StrokeCap.Round)
            } else {
                drawCircle(color, 2.2f * u, p(x, 8f))
            }
        }
    }

    // The shell, with its spiral.
    drawCircle(soft, 11f * u, p(20f, 18f))
    drawCircle(color, 11f * u, p(20f, 18f), style = line)
    drawCircle(color, 6f * u, p(21f, 18.5f), style = line)
    drawCircle(color, 1.6f * u, p(21.5f, 19f))

    // A parcel on the shell for each task left, at most three.
    for (i in 0 until parcels) {
        val x = 13f + i * 6f
        drawRoundRect(color, p(x, 1f), Size(5f * u, 5f * u), CornerRadius(1.2f * u))
    }

    // A small "z" while it naps.
    if (asleep) {
        drawLine(color, p(44f, 1f), p(47f, 1f), 1.5f * u, StrokeCap.Round)
        drawLine(color, p(47f, 1f), p(44f, 5f), 1.5f * u, StrokeCap.Round)
        drawLine(color, p(44f, 5f), p(47f, 5f), 1.5f * u, StrokeCap.Round)
    }
}
