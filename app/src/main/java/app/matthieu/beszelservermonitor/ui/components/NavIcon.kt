package app.matthieu.beszelservermonitor.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** How long the longest gesture of a [NavIcon] lasts. */
internal const val NAV_GESTURE_MILLIS = 1400

private val Line = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round)

/**
 * The navigation icons of [BentoIcons], cut into parts that move when their screen is selected.
 * [draw] works on the 24 × 24 grid, `time` seconds into the gesture; at 0 and past its end the
 * icon is at rest and looks like its [BentoIcons] counterpart.
 */
internal enum class NavIcon {
    /** The tiles dip one after the other. */
    FLEET {
        override fun DrawScope.draw(color: Color, time: Float) {
            FleetTiles.forEachIndexed { i, tile ->
                scale(1f - 0.5f * bump(time - 0.06f - 0.07f * i, 0.34f), pivot = tile.center) {
                    drawRoundRect(color, tile.topLeft, tile.size, CornerRadius(2f), style = Line)
                }
            }
        }
    },

    /** The lid lifts and falls back. */
    CONTAINERS {
        override fun DrawScope.draw(color: Color, time: Float) {
            drawPath(BoxBody, color, style = Line)
            rotate(-17f * bump(time - 0.06f, 0.62f), pivot = Offset(3f, 7.5f)) {
                drawPath(BoxLid, color, style = Line)
            }
        }
    },

    /** The bell rings, its clapper a little behind. */
    ALERTS {
        override fun DrawScope.draw(color: Color, time: Float) {
            val hook = Offset(12f, 3f)
            rotate(swing(time - 0.06f), hook) { drawPath(BellBody, color, style = Line) }
            rotate(1.35f * swing(time - 0.11f), hook) { drawPath(BellClapper, color, style = Line) }
        }
    },

    /** The knobs slide along their rails and come back. */
    SETTINGS {
        override fun DrawScope.draw(color: Color, time: Float) {
            slider(color, y = 7f, knob = 16f - 8f * bump(time - 0.06f, 0.66f))
            slider(color, y = 17f, knob = 10f + 6f * bump(time - 0.14f, 0.66f))
        }

        private fun DrawScope.slider(color: Color, y: Float, knob: Float) {
            drawLine(color, Offset(4f, y), Offset(knob - 2f, y), Line.width, Line.cap)
            drawLine(color, Offset(knob + 2f, y), Offset(20f, y), Line.width, Line.cap)
            drawCircle(color, radius = 2f, center = Offset(knob, y), style = Line)
        }
    };

    abstract fun DrawScope.draw(color: Color, time: Float)
}

private class Tile(x: Float, y: Float, height: Float) {
    val topLeft = Offset(x, y)
    val size = Size(8f, height)
    val center = Offset(x + size.width / 2, y + size.height / 2)
}

private val FleetTiles = listOf(Tile(3f, 3f, 10f), Tile(13f, 3f, 6f), Tile(13f, 11f, 10f), Tile(3f, 15f, 6f))
private val BoxBody = path("M3 7.5v9L12 21l9-4.5v-9M3 7.5 12 12l9-4.5M12 12v9")
private val BoxLid = path("M12 3 3 7.5 12 12l9-4.5z")
private val BellBody = path("M6 9a6 6 0 1 1 12 0c0 6 2.5 7.5 2.5 7.5h-17S6 15 6 9")
private val BellClapper = path("M10 20a2 2 0 0 0 4 0")

private fun path(data: String): Path = PathParser().parsePathString(data).toPath()

/** Goes smoothly from 0 up to 1 and back to 0 in [duration] seconds. */
private fun bump(time: Float, duration: Float): Float {
    if (time <= 0f || time >= duration) return 0f
    val s = sin(PI.toFloat() * time / duration)
    return s * s
}

/** Angle in degrees of a bell struck at 0 and dying out. */
private fun swing(time: Float): Float =
    if (time <= 0f || time >= 1.28f) 0f else 20f * sin(time * 19f) * exp(-3.6f * time)
