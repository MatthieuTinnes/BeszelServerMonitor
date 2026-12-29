package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.local.FleetSortKey
import app.matthieu.beszelservermonitor.data.model.SmartAttributes
import app.matthieu.beszelservermonitor.data.model.SystemInfo
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemdServiceRecord
import app.matthieu.beszelservermonitor.data.remote.BeszelJson
import app.matthieu.beszelservermonitor.ui.screens.disks.ServiceFilter
import app.matthieu.beszelservermonitor.ui.screens.disks.ServiceSort
import app.matthieu.beszelservermonitor.ui.screens.disks.query
import app.matthieu.beszelservermonitor.ui.screens.fleet.FleetFilter
import app.matthieu.beszelservermonitor.ui.screens.fleet.FleetQuery
import app.matthieu.beszelservermonitor.ui.screens.fleet.FleetTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Search, filters and sorts of the fleet and services, and the S.M.A.R.T. attribute payload. */
class BrowseQueryTest {

    private fun sys(name: String, status: String = "up", cpu: Double = 0.0, host: String = "", agent: String = "") =
        SystemRecord(id = name, name = name, rawStatus = status, host = host, info = SystemInfo(cpu = cpu, agentVersion = agent))

    private val fleet = listOf(
        sys("web", cpu = 40.0, host = "10.0.0.2", agent = "0.12.0"),
        sys("db", cpu = 85.0, agent = "0.9.1"),
        sys("backup", status = "down", cpu = 99.0, agent = "0.10.0"),
        sys("lab", status = "paused"),
    )

    private fun names(list: List<SystemRecord>) = list.map { it.name }

    @Test
    fun searchMatchesNameAndHostIgnoringCase() {
        assertEquals(listOf("web"), names(FleetQuery(text = " 10.0.0 ").apply(fleet, emptyList())))
        assertEquals(listOf("db"), names(FleetQuery(text = "DB").apply(fleet, emptyList())))
    }

    @Test
    fun filterKeepsOneStatus() {
        assertEquals(listOf("backup"), names(FleetQuery(filter = FleetFilter.DOWN).apply(fleet, emptyList())))
        assertEquals(listOf("db", "web"), names(FleetQuery(filter = FleetFilter.UP).apply(fleet, emptyList())))
    }

    @Test
    fun tagsFilterAndSearchIgnoringCase() {
        val tagged = listOf(
            sys("a").copy(tags = listOf("Prod", "rack-10")),
            sys("b").copy(tags = listOf("prod", "rack-2")),
            sys("c").copy(tags = listOf("lab")),
            sys("d"),
        )
        val tags = FleetTag.of(tagged)
        // First spelling kept, numbers in numeric order.
        assertEquals(listOf("lab" to 1, "Prod" to 2, "rack-2" to 1, "rack-10" to 1), tags.map { it.name to it.count })
        assertEquals(listOf("a", "b"), names(FleetQuery(tags = setOf("prod")).apply(tagged, emptyList())))
        // Several tags: a system with any of them is kept.
        assertEquals(listOf("b", "c"), names(FleetQuery(tags = setOf("lab", "rack-2")).apply(tagged, emptyList())))
        assertEquals(listOf("a", "b"), names(FleetQuery(text = "PROD").apply(tagged, emptyList())))
        assertFalse(FleetQuery(tags = setOf("lab")).isDefault)
        assertTrue(FleetTag.of(fleet).isEmpty())
    }

    @Test
    fun metricSortPutsStaleSystemsLastInBothDirections() {
        // "backup" is down: its 99 % CPU is stale and must not lead the list.
        assertEquals(listOf("db", "web", "backup", "lab"), names(FleetQuery(sort = FleetSortKey.CPU, descending = true).apply(fleet, emptyList())))
        assertEquals(listOf("web", "db", "backup", "lab"), names(FleetQuery(sort = FleetSortKey.CPU, descending = false).apply(fleet, emptyList())))
    }

    @Test
    fun hubColumnsSortAndLeaveOldHubsLast() {
        fun info(name: String, info: SystemInfo, status: String = "up") = SystemRecord(id = name, name = name, rawStatus = status, info = info)
        val systems = listOf(
            info("a", SystemInfo(swapPct = 0.0, sentBytes = 0, receivedBytes = 9, containers = listOf(3, 1), lastSeen = 2_000)),
            info("b", SystemInfo(swapPct = 40.0, sentBytes = 5, receivedBytes = 1, containers = listOf(8, 0), lastSeen = 1_900)),
            info("down", SystemInfo(swapPct = 90.0, sentBytes = 99, lastSeen = 1_000), status = "down"),
            info("old", SystemInfo()),
        )
        fun sorted(key: FleetSortKey) = names(FleetQuery().sortedBy(key).apply(systems, emptyList()))
        assertEquals(listOf("b", "a", "down", "old"), sorted(FleetSortKey.SWAP))
        assertEquals(listOf("b", "a", "down", "old"), sorted(FleetSortKey.SENT))
        assertEquals(listOf("a", "b", "down", "old"), sorted(FleetSortKey.RECEIVED))
        assertEquals(listOf("b", "a", "down", "old"), sorted(FleetSortKey.CONTAINERS))
        // Longest silence first, offline systems included.
        assertEquals(listOf("down", "b", "a", "old"), sorted(FleetSortKey.LAST_SEEN))
        // Zero is a reading; a missing field is not.
        assertEquals(0.0, FleetQuery.metric(systems[0], FleetSortKey.SENT)!!, 0.0)
        assertNull(FleetQuery.metric(systems[3], FleetSortKey.SENT))
        assertNull(FleetQuery.metric(systems[3], FleetSortKey.SWAP))
    }

    @Test
    fun agentVersionsSortNumerically() {
        assertEquals(listOf("db", "backup", "web", "lab"), names(FleetQuery(sort = FleetSortKey.AGENT).apply(fleet, emptyList())))
    }

    @Test
    fun pickingASortSetsItsDefaultDirectionThenToggles() {
        val byCpu = FleetQuery().sortedBy(FleetSortKey.CPU)
        assertTrue(byCpu.descending)
        assertFalse(byCpu.sortedBy(FleetSortKey.CPU).descending)
        assertFalse(byCpu.sortedBy(FleetSortKey.NAME).descending)
        assertFalse(FleetQuery(sort = FleetSortKey.NAME).isDefault)
        assertTrue(FleetQuery(sort = FleetSortKey.NAME).sortedBy(FleetSortKey.URGENCY).isDefault)
    }

    @Test
    fun servicesFilterSearchAndKeepFailedFirst() {
        fun svc(name: String, state: Int, cpu: Double = 0.0) = SystemdServiceRecord(id = name, name = name, rawState = state, cpu = cpu)
        // states: 0 active, 1 inactive, 2 failed, 3 activating, 4 deactivating
        val services = listOf(svc("nginx", 0, 2.0), svc("cron", 0, 9.0), svc("backup", 2), svc("cups", 1), svc("docker", 3))
        assertEquals(listOf("backup", "cron", "cups", "docker", "nginx"), services.query("", ServiceFilter.ALL, ServiceSort.NAME).map { it.name })
        assertEquals(listOf("backup", "cron", "nginx", "cups", "docker"), services.query("", ServiceFilter.ALL, ServiceSort.CPU).map { it.name })
        assertEquals(listOf("cron", "docker", "nginx"), services.query("", ServiceFilter.ACTIVE, ServiceSort.NAME).map { it.name })
        assertEquals(listOf("cups"), services.query("cu", ServiceFilter.ALL, ServiceSort.NAME).map { it.name })
        assertEquals(listOf("backup"), services.query("BACK", ServiceFilter.ALL, ServiceSort.NAME).map { it.name })
    }

    @Test
    fun parsesSmartAttributesOfAtaAndNvmeDisks() {
        val json = """
            {"attributes":[
              {"id":5,"n":"Reallocated_Sector_Ct","v":100,"w":100,"t":10,"rv":0},
              {"id":194,"n":"Temperature_Celsius","v":64,"w":45,"t":0,"rv":36,"rs":"36 (Min/Max 20/45)"},
              {"id":197,"n":"Current_Pending_Sector","v":1,"w":1,"t":5,"rv":8,"wf":"now"},
              {"n":"Data Units Written","rv":18446744073709551615}
            ]}
        """.trimIndent()
        val a = BeszelJson.decodeFromString(SmartAttributes.serializer(), json).attributes
        assertEquals(4, a.size)
        assertFalse(a[0].failing)
        assertEquals("36 (Min/Max 20/45)", a[1].rawText)
        assertTrue(a[2].failing)
        // NVMe counters: no normalised values, and raw values can use the whole uint64 range.
        assertFalse(a[3].hasNormalised)
        assertEquals("18446744073709551615", a[3].rawText)
    }

    @Test
    fun missingAttributesParseAsEmpty() {
        assertTrue(BeszelJson.decodeFromString(SmartAttributes.serializer(), """{"attributes":null}""").attributes.isEmpty())
    }
}
