package app.matthieu.beszelservermonitor.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NavGeometryTest {

    private val wide = listOf(90f, 130f, 100f, 110f)
    private val nav = NavGeometry(closed = 47f, wide = wide, padding = 8f, gap = 4f)

    private fun only(selected: Int): (Int) -> Float = { if (it == selected) 1f else 0f }

    @Test
    fun atRestThePillCoversTheSelectedItem() {
        for (i in wide.indices) {
            assertEquals(nav.itemLeft(i, only(i)), nav.pillLeft(only(i)), 0.01f)
            assertEquals(nav.itemLeft(i, only(i)) + wide[i], nav.pillRight(only(i)), 0.01f)
        }
    }

    @Test
    fun theBarFollowsTheWidthOfTheOpenItem() {
        assertEquals(8 + 90 + 3 * (4 + 47) + 8f, nav.width(only(0)), 0.01f)
        assertEquals(8 + 130 + 3 * (4 + 47) + 8f, nav.width(only(1)), 0.01f)
    }

    @Test
    fun halfWayThePillIsBetweenBothItemsAroundTheCentre() {
        val half: (Int) -> Float = { if (it == 0 || it == 3) 0.5f else 0f }
        fun fromCentre(open: (Int) -> Float) = nav.pillLeft(open) - nav.width(open) / 2
        assertEquals((fromCentre(only(0)) + fromCentre(only(3))) / 2, fromCentre(half), 0.01f)
        assertEquals(100f, nav.pillRight(half) - nav.pillLeft(half), 0.01f)
    }
}
