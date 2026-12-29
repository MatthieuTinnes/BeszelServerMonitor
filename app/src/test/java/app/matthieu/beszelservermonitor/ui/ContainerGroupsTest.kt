package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.ui.screens.containers.grouped
import app.matthieu.beszelservermonitor.ui.screens.containers.matches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContainerGroupsTest {
    private val systems = listOf(SystemRecord("s1", "web-01"), SystemRecord("s2", "db")).associateBy { it.id }

    private fun container(id: String, system: String, stack: String = "", memory: Double = 1.0, status: String = "Up 2 days") =
        ContainerRecord(id = id, system = system, name = "name-$id", status = status, memory = memory, stack = stack)

    private val containers = listOf(
        container("a", "s1", "shop", memory = 10.0),
        container("b", "s2", "shop", memory = 50.0),
        container("c", "s1", memory = 5.0, status = "Exited (1) 2 hours ago"),
        container("d", "s1", "Blog"),
        container("e", "s2", "wiki", status = "Restarting (1) 4 seconds ago"),
    )

    private fun groups(byStack: Boolean) = containers.grouped(systems, byStack).map { g -> g.title to g.containers.map { it.id } }

    @Test
    fun groupsBySystemWithProblemsFirst() {
        assertEquals(listOf("db" to listOf("e", "b"), "web-01" to listOf("c", "a", "d")), groups(byStack = false))
        // A system the hub did not list falls back to its id.
        assertEquals(listOf("s9"), listOf(container("x", "s9")).grouped(systems, byStack = false).map { it.title })
    }

    @Test
    fun aStackGathersItsContainersAcrossSystems() {
        // "wiki" has a crashed container; the containers without a stack stay last even so.
        assertEquals(
            listOf("wiki" to listOf("e"), "Blog" to listOf("d"), "shop" to listOf("b", "a"), null to listOf("c")),
            groups(byStack = true),
        )
    }

    @Test
    fun searchCoversStackAndSystem() {
        assertTrue(containers[0].matches(" SHOP ", systems))
        assertTrue(containers[0].matches("web-0", systems))
        assertTrue(containers[2].matches("", systems))
        assertFalse(containers[2].matches("shop", systems))
    }
}
