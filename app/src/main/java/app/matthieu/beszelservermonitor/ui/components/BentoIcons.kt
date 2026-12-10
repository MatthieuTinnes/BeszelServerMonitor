package app.matthieu.beszelservermonitor.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The stroke icons of design C, redrawn from the canvas SVGs (24 × 24 grid). */
object BentoIcons {
    val Plus = stroke("M12 5v14M5 12h14", width = 2.2f)
    val Minus = stroke("M5 12h14", width = 2.2f)
    val Back = stroke("m15 18-6-6 6-6")
    val Chevron = stroke("m9 6 6 6-6 6")
    val Fleet = stroke(
        rect(3f, 3f, 8f, 10f), rect(13f, 3f, 8f, 6f), rect(13f, 11f, 8f, 10f), rect(3f, 15f, 8f, 6f),
    )
    val Containers = stroke("M12 3 3 7.5v9L12 21l9-4.5v-9z", "M3 7.5 12 12l9-4.5M12 12v9")
    val Bell = stroke("M6 9a6 6 0 1 1 12 0c0 6 2.5 7.5 2.5 7.5h-17S6 15 6 9M10 20a2 2 0 0 0 4 0")
    val Settings = stroke("M4 7h10M18 7h2M4 17h4M12 17h8", circle(16f, 7f, 2f), circle(10f, 17f, 2f))
    val Search = stroke(circle(11f, 11f, 7f), "m20 20-3.5-3.5")
    val List = stroke("M9 6h11M9 12h11M9 18h11", "M4.5 6h.01M4.5 12h.01M4.5 18h.01", width = 2.2f)
    val Sort = stroke("M7 4v16M3.5 16.5 7 20l3.5-3.5", "M17 20V4M13.5 7.5 17 4l3.5 3.5")
    val Columns = stroke(rect(3f, 4f, 18f, 16f), "M9 4v16M15 4v16")
    val Close = stroke("M6 6l12 12M18 6 6 18")
    val Logout = stroke("M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3", "M10 17l-5-5 5-5M5 12h11")
    val More = ImageVector.Builder("more", 24.dp, 24.dp, 24f, 24f).apply {
        listOf(5f, 12f, 19f).forEach { x ->
            addPath(PathParser().parsePathString(circle(x, 12f, 1.8f)).toNodes(), fill = SolidColor(Color.Black))
        }
    }.build()

    private fun stroke(vararg paths: String, width: Float = 2f): ImageVector =
        ImageVector.Builder("bento", 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { d ->
                addPath(
                    pathData = PathParser().parsePathString(d).toNodes(),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}" +
            "a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"
}
