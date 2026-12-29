package app.matthieu.beszelservermonitor.data

import app.matthieu.beszelservermonitor.data.model.ContainerHealth
import app.matthieu.beszelservermonitor.data.model.ContainerRecord
import app.matthieu.beszelservermonitor.data.model.PveGuestRecord
import app.matthieu.beszelservermonitor.data.model.StatsRecord
import app.matthieu.beszelservermonitor.data.model.SystemInfo
import app.matthieu.beszelservermonitor.data.model.SystemRecord
import app.matthieu.beszelservermonitor.data.model.SystemStatus
import app.matthieu.beszelservermonitor.data.remote.BeszelJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Payloads shaped like Beszel 0.21 records (compact keys, nulls, legacy fields). */
class ModelsTest {

    @Test
    fun parsesSystemRecord() {
        val json = """
            {"id":"s1","name":"vps-ovh-01","status":"up","host":"10.0.0.5","port":"45876","users":["u1"],
             "updated":"2026-12-05 18:51:00.123Z",
             "info":{"u":1036800,"cpu":64.2,"mp":81.4,"dp":38,"bb":3250000,"v":"0.21.2","dt":58,
                     "la":[1.2,0.9,0.7],"sv":[38,1],"efs":{"data":61.5},"ct":2,"unknown":true}}
        """.trimIndent()
        val s = BeszelJson.decodeFromString(SystemRecord.serializer(), json)
        assertEquals(SystemStatus.UP, s.status)
        assertEquals(64.2, s.info.cpu, 0.001)
        assertEquals(1, s.info.failedServices)
        assertEquals(3_250_000L, s.info.bandwidthBytesPerSec)
        assertEquals(listOf(1.2, 0.9, 0.7), s.info.loadAvg)
    }

    @Test
    fun legacyBandwidthFallsBackToMegabytes() {
        val s = BeszelJson.decodeFromString(SystemRecord.serializer(), """{"id":"s","status":"paused","info":{"b":2.0,"la":null}}""")
        assertEquals(SystemStatus.PAUSED, s.status)
        assertEquals(2L * 1024 * 1024, s.info.bandwidthBytesPerSec)
        assertTrue(s.info.loadAvg.isEmpty())
    }

    @Test
    fun statsPreferByteArraysOverDeprecatedFields() {
        val json = """{"created":"2026-12-05 18:00:00.000Z","stats":{"cpu":12,"mp":50,"m":8,"mu":4,"dp":20,
            "b":[1000,2000],"ns":9,"nr":9,"dio":[300,400],"mem":[8000,4000,1000,0],"t":{"cpu":51.5,"nvme":44}}}"""
        val r = BeszelJson.decodeFromString(StatsRecord.serializer(), json)
        assertEquals(1000L, r.stats.netSentBps)
        assertEquals(2000L, r.stats.netRecvBps)
        assertEquals(300L, r.stats.diskReadBps)
        assertEquals(4000L, r.stats.memUsedBytes)
        assertEquals(51.5, r.stats.maxTemperature!!, 0.001)
    }

    @Test
    fun statsFromOldAgentsUseMegabyteFields() {
        val r = BeszelJson.decodeFromString(StatsRecord.serializer(), """{"created":"x","stats":{"ns":1.5,"nr":0.5,"m":2,"mu":1}}""")
        assertEquals((1.5 * 1024 * 1024).toLong(), r.stats.netSentBps)
        assertEquals(1024L * 1024 * 1024, r.stats.memUsedBytes)
    }

    @Test
    fun parsesContainers() {
        val c = BeszelJson.decodeFromString(
            ContainerRecord.serializer(),
            """{"id":"4f2a9c1b3d5e","system":"s1","name":"postgres","status":"Up 3 days (unhealthy)","health":3,"cpu":38,"memory":1945.6,"updated":1796500000000}""",
        )
        assertEquals(ContainerHealth.UNHEALTHY, c.health)
        assertTrue(c.isRunning)
        assertTrue(c.hasProblem)
    }

    @Test
    fun stoppedContainersAreAProblemOnlyWhenTheyFailed() {
        fun container(status: String) = ContainerRecord(id = "c", status = status)
        listOf("Exited (0) 2 hours ago", "Exited (143) 3 days ago", "Created", "Up 5 minutes (Paused)").forEach {
            assertFalse(it, container(it).isRunning)
            assertFalse(it, container(it).hasProblem)
        }
        assertTrue(container("Up 5 minutes (Paused)").isPaused)
        listOf("Exited (1) 2 hours ago", "Exited (137) 2 hours ago", "Restarting (1) 4 seconds ago", "Dead").forEach {
            assertFalse(it, container(it).isRunning)
            assertTrue(it, container(it).hasProblem)
        }
        // Old agents send running containers without a status.
        assertTrue(container("").isRunning)
    }

    @Test
    fun parsesProxmoxGuests() {
        val vm = BeszelJson.decodeFromString(
            PveGuestRecord.serializer(),
            """{"collectionName":"pve_guests","id":"g1","system":"s1","vmid":101,"name":"docker","type":"qemu","status":"running","cpu":9.41,
               "maxcpu":1.5,"mem":4294967296,"maxmem":17179869184,"disk":0,"maxdisk":214748364800,"netSent":10,"netRecv":20,
               "diskRead":30,"diskWrite":40,"uptime":3600,"tags":"prod; docker;","hastate":"started","updated":1796500000000}""",
        )
        assertTrue(vm.isRunning)
        assertTrue(vm.isVm)
        assertEquals(listOf("prod", "docker"), vm.tags)
        assertEquals(1.5, vm.vcpus, 0.0)
        assertEquals(25.0, vm.memPct, 0.001)
        assertEquals(214_748_364_800L, vm.diskTotal)
        val stopped = PveGuestRecord(id = "g2", type = "lxc", status = "stopped")
        assertFalse(stopped.isRunning)
        assertTrue(stopped.tags.isEmpty())
        assertEquals(0.0, stopped.memPct, 0.0)
    }

    @Test
    fun systemsWithoutTagsParse() {
        listOf("""{"id":"s","tags":null}""", """{"id":"s"}""", """{"id":"s","tags":[]}""").forEach {
            assertTrue(BeszelJson.decodeFromString(SystemRecord.serializer(), it).tags.isEmpty())
        }
    }

    @Test
    fun parsesBeszel022Fields() {
        val s = BeszelJson.decodeFromString(
            SystemRecord.serializer(),
            """{"id":"s1","status":"up","tags":["prod"],"info":{"cpu":3,"bb":3000,"bs":1000,"br":2000,"ip":41.5,"sp":null,
               "pu":[12,3,2],"cn":[8,1],"ls":1796500000,"pve":[4,2],"pvc":true,"os":4,"wf":{"wlan0":{"s":"x","a":true}}}}""",
        )
        assertEquals(listOf("prod"), s.tags)
        assertEquals(41.5, s.info.inodesPct, 0.0)
        assertEquals(listOf(12, 3, 2), s.info.packageUpdates)
        assertNull(s.info.swapPct)
        assertEquals(1_000L, s.info.sentBytes)
        assertEquals(2_000L, s.info.receivedBytes)
        assertEquals(listOf(8, 1), s.info.containers)
        assertEquals(1_796_500_000L, s.info.lastSeen)
        assertEquals(listOf(4, 2), s.info.guests)
        assertTrue(s.info.hasProxmox)
        // Configured, but the last poll failed; and a hub that knows nothing of Proxmox.
        assertTrue(SystemInfo(proxmoxConfigured = true).hasProxmox)
        assertFalse(SystemInfo().hasProxmox)
        val c = BeszelJson.decodeFromString(
            ContainerRecord.serializer(),
            """{"id":"c","status":"Up 2 days","net":1048576,"stack":"web","diskIo":true,"diskRead":10,"diskWrite":0}""",
        )
        assertEquals(1_048_576.0, c.net, 0.0)
        assertEquals("web", c.stack)
        assertTrue(c.diskIo)
        assertEquals(10.0, c.diskRead, 0.0)
        assertFalse(ContainerRecord(id = "old").diskIo)
    }
}
