package app.matthieu.beszelservermonitor.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.matthieu.beszelservermonitor.R
import app.matthieu.beszelservermonitor.ui.components.NAV_GESTURE_MILLIS
import app.matthieu.beszelservermonitor.ui.components.NavIcon
import app.matthieu.beszelservermonitor.ui.theme.BentoType
import app.matthieu.beszelservermonitor.ui.theme.LocalBento
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Bottom padding that keeps content clear of the floating navigation pill. */
val FloatingNavClearance = 110.dp

private val BarHeight = 64.dp
private val ItemHeight = 48.dp
private val BarPadding = 8.dp
private val ItemGap = 4.dp
private val IconSize = 21.dp
private val ClosedInset = 13.dp
private val OpenInset = 16.dp
private val LabelGap = 8.dp

/**
 * The floating pill of design C: the accent slides to the selected item, which opens on its label
 * while its icon plays a short gesture of its own.
 *
 * The motion is only read in the layout and draw phases, so an animation never recomposes. It
 * follows the system's animator duration scale: with animations off, the change is immediate.
 */
@Composable
internal fun FloatingNav(current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val bento = LocalBento.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val icons = NavIcon.entries
    val labels = listOf(
        stringResource(R.string.nav_fleet),
        stringResource(R.string.nav_containers),
        stringResource(R.string.nav_alerts),
        stringResource(R.string.nav_settings),
    )

    // How open each item is, 0 to 1. They share one spring, and so always add up to 1.
    val open = icons.indices.map { i ->
        animateFloatAsState(
            targetValue = if (i == current) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f, visibilityThreshold = 0.001f),
            label = "nav item",
        )
    }

    // Time spent in each icon's gesture; it ends at rest, which is also where it starts.
    val gestures = remember { icons.map { Animatable(NAV_GESTURE_MILLIS.toFloat()) } }
    val scope = rememberCoroutineScope()
    var previous by remember { mutableIntStateOf(current) }
    LaunchedEffect(current) {
        if (current == previous) return@LaunchedEffect
        previous = current
        // Outside this effect: a gesture finishes even when another item is selected meanwhile.
        scope.launch {
            gestures[current].snapTo(0f)
            gestures[current].animateTo(NAV_GESTURE_MILLIS.toFloat(), tween(NAV_GESTURE_MILLIS, easing = LinearEasing))
        }
    }

    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val geometry: NavGeometry
        val texts = with(density) {
            val closed = (ClosedInset * 2 + IconSize).roundToPx()
            val chrome = (OpenInset * 2 + IconSize + LabelGap).roundToPx()
            val padding = BarPadding.roundToPx()
            val gap = ItemGap.roundToPx()
            // With a very large font, a label is cut rather than pushing the bar off the screen.
            val labelRoom = (room - padding * 2 - (closed + gap) * (labels.size - 1) - chrome).coerceAtLeast(0)
            labels.map {
                measurer.measure(
                    it, BentoType.label, overflow = TextOverflow.Ellipsis, maxLines = 1,
                    constraints = Constraints(maxWidth = labelRoom),
                )
            }.also { texts ->
                geometry = NavGeometry(
                    closed = closed.toFloat(),
                    wide = texts.map { (chrome + it.size.width).toFloat() },
                    padding = padding.toFloat(),
                    gap = gap.toFloat(),
                )
            }
        }
        val openness = { i: Int -> open[i].value }

        Layout(
            modifier = Modifier
                // The light pill is white like the cards it floats over: a shadow lifts it off them.
                .shadow(if (bento.isDark) 0.dp else 10.dp, RoundedCornerShape(32.dp))
                .clip(RoundedCornerShape(32.dp))
                .background(bento.nav)
                .border(1.dp, bento.navLine, RoundedCornerShape(32.dp))
                .drawBehind {
                    val left = geometry.pillLeft(openness)
                    val height = ItemHeight.toPx()
                    drawRoundRect(
                        bento.accent,
                        topLeft = Offset(left, (size.height - height) / 2),
                        size = Size(geometry.pillRight(openness) - left, height),
                        cornerRadius = CornerRadius(height / 2),
                    )
                },
            content = {
                icons.forEachIndexed { i, icon ->
                    val interactions = remember { MutableInteractionSource() }
                    val focused by interactions.collectIsFocusedAsState()
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(24.dp))
                            // No ripple: it would tint the sliding accent, whose motion already answers
                            // the touch. Keyboards and D-pads get an outline instead.
                            .clickable(interactions, indication = null, role = Role.Tab) { onSelect(i) }
                            .then(if (focused) Modifier.border(2.dp, bento.ink, RoundedCornerShape(24.dp)) else Modifier)
                            .semantics {
                                selected = i == current
                                contentDescription = labels[i]
                            }
                            .drawBehind {
                                val o = openness(i)
                                val itemLeft = geometry.itemLeft(i, openness)
                                val pillLeft = geometry.pillLeft(openness) - itemLeft
                                val pillRight = geometry.pillRight(openness) - itemLeft
                                val iconSize = IconSize.toPx()
                                val iconLeft = lerp(ClosedInset.toPx(), OpenInset.toPx(), o)

                                // The icon darkens as the accent slides under it.
                                val covered = (minOf(pillRight, iconLeft + iconSize) - maxOf(pillLeft, iconLeft)) / iconSize
                                val cover = covered.coerceIn(0f, 1f)
                                withTransform({
                                    translate(iconLeft, (size.height - iconSize) / 2)
                                    scale(iconSize / 24f, iconSize / 24f, pivot = Offset.Zero)
                                }) {
                                    with(icon) { draw(lerp(bento.navMute, bento.onAccent, cover), gestures[i].value / 1000f) }
                                }

                                // The label only shows where the accent is under it.
                                val alpha = ((o - 0.35f) / 0.55f).coerceIn(0f, 1f) * cover
                                val inset = LabelGap.toPx()
                                if (alpha > 0f && pillRight - pillLeft > inset * 2) {
                                    clipRect(left = pillLeft + inset, right = pillRight - inset) {
                                        drawText(
                                            texts[i], bento.onAccent,
                                            topLeft = Offset(iconLeft + iconSize + inset, (size.height - texts[i].size.height) / 2),
                                            alpha = alpha,
                                        )
                                    }
                                }
                            },
                    )
                }
            },
        ) { measurables, _ ->
            val height = ItemHeight.roundToPx()
            val placeables = measurables.mapIndexed { i, item ->
                item.measure(Constraints.fixed(geometry.itemWidth(i, openness).roundToInt().coerceAtLeast(0), height))
            }
            val barHeight = BarHeight.roundToPx()
            layout(geometry.width(openness).roundToInt(), barHeight) {
                placeables.forEachIndexed { i, item ->
                    item.place(geometry.itemLeft(i, openness).roundToInt(), (barHeight - height) / 2)
                }
            }
        }
    }
}

/**
 * Where the items and the accent pill are, in pixels from the bar's left edge, for a given
 * openness of each item (0: icon only, [closed] wide; 1: icon and label, [wide]).
 */
internal class NavGeometry(
    private val closed: Float,
    private val wide: List<Float>,
    private val padding: Float,
    private val gap: Float,
) {
    fun itemWidth(i: Int, open: (Int) -> Float): Float = lerp(closed, wide[i], open(i))

    fun itemLeft(i: Int, open: (Int) -> Float): Float {
        var x = padding
        for (j in 0 until i) x += itemWidth(j, open) + gap
        return x
    }

    fun width(open: (Int) -> Float): Float = itemLeft(wide.size, open) - gap + padding

    /*
     * The bar grows and shrinks around its centre, so the pill travels in positions measured from
     * there: a mix of the places it takes under each item, weighted by how open that item is.
     */
    fun pillLeft(open: (Int) -> Float): Float = width(open) / 2 + mix(open) { restLeft(it) }

    fun pillRight(open: (Int) -> Float): Float = width(open) / 2 + mix(open) { restLeft(it) + wide[it] }

    /** Left edge of item [i] from the bar's centre, once it is the only one open. */
    private fun restLeft(i: Int): Float {
        val width = padding * 2 + (closed + gap) * (wide.size - 1) + wide[i]
        return -width / 2 + padding + (closed + gap) * i
    }

    private inline fun mix(open: (Int) -> Float, place: (Int) -> Float): Float {
        var sum = 0f
        for (i in wide.indices) sum += open(i) * place(i)
        return sum
    }
}
