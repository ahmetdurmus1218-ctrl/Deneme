package io.github.ahmetdurmus1218.jarvis.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode

/**
 * Brush.radialGradient that never gets a zero or broken radius. Android throws "ending radius must be > 0"
 * when a glow shrinks to nothing (a sphere animating from size 0, a fading light), which closed Rick (D128).
 */
fun safeRadialGradient(
    colors: List<Color>,
    center: Offset = Offset.Unspecified,
    radius: Float = Float.POSITIVE_INFINITY,
    tileMode: TileMode = TileMode.Clamp,
): Brush = Brush.radialGradient(colors, center, safeRadius(radius), tileMode)

fun safeRadialGradient(
    vararg colorStops: Pair<Float, Color>,
    center: Offset = Offset.Unspecified,
    radius: Float = Float.POSITIVE_INFINITY,
    tileMode: TileMode = TileMode.Clamp,
): Brush = Brush.radialGradient(*colorStops, center = center, radius = safeRadius(radius), tileMode = tileMode)

/** A radius Android accepts: at least half a pixel; "fill the shape" (infinity) is kept. */
fun safeRadius(radius: Float): Float = when {
    radius == Float.POSITIVE_INFINITY -> radius
    radius.isNaN() || radius < MIN_RADIUS -> MIN_RADIUS
    else -> radius
}

const val MIN_RADIUS = 0.5f
