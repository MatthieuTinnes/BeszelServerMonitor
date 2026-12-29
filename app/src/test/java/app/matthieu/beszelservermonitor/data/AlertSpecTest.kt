package app.matthieu.beszelservermonitor.data

import app.matthieu.beszelservermonitor.data.model.AlertRecord
import app.matthieu.beszelservermonitor.data.model.AlertSpec
import app.matthieu.beszelservermonitor.data.model.HubVersion
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertDraft
import app.matthieu.beszelservermonitor.ui.screens.alerts.AlertEditorRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertSpecTest {
    private val cpu = AlertSpec.of("CPU")!!
    private val load = AlertSpec.of("LoadAvg5")!!

    @Test
    fun clampsAndRoundsToStep() {
        assertEquals(1.0, cpu.clamp(-5.0), 0.0)
        assertEquals(99.0, cpu.clamp(250.0), 0.0)
        assertEquals(43.0, cpu.clamp(42.6), 0.0)
        assertEquals(2.3, load.clamp(2.2999999), 0.0)
        assertEquals(0.1, load.clamp(0.0), 0.0)
        assertEquals(10.1, load.clamp(10.0 + 0.1), 0.0)
        assertEquals(1, AlertSpec.clampDuration(0))
        assertEquals(60, AlertSpec.clampDuration(90))
    }

    @Test
    fun highThresholdsSetInTheWebUiAreKept() {
        // Beszel 0.22 allows loads up to 1000, and bandwidth goes up to 5 GB/s.
        assertEquals(150.0, load.clamp(150.0), 0.0)
        val bandwidth = AlertSpec.of("Bandwidth")!!
        assertEquals(2000.0, bandwidth.clamp(2000.0), 0.0)
        val rule = AlertRecord(id = "a", system = "s1", name = "Bandwidth", value = 307.2, min = 10.0)
        assertEquals(307.2, AlertEditorRules.draftOf(bandwidth, rule).value, 0.0)
    }

    @Test
    fun packageUpdatesValueIsAChoice() {
        val updates = AlertSpec.of("PackageUpdates")!!
        assertTrue(updates.hasValue)
        assertFalse(updates.hasThreshold)
        assertEquals(1.0, updates.clamp(1.0), 0.0)
        assertEquals(2.0, updates.clamp(7.0), 0.0)
        assertFalse(AlertSpec.of("Reboot")!!.hasValue)
    }

    @Test
    fun parsesHubVersions() {
        assertEquals(HubVersion(0, 21, 2), HubVersion.parse("0.21.2"))
        assertEquals(HubVersion(0, 18, 0), HubVersion.parse("v0.18"))
        assertEquals(HubVersion(0, 19, 0), HubVersion.parse("0.19.0-beta.1"))
        assertNull(HubVersion.parse(""))
        assertNull(HubVersion.parse("dev"))
        assertTrue(HubVersion(0, 21, 1) > HubVersion(0, 20, 9))
    }

    @Test
    fun availableKindsFollowTheHubVersion() {
        val old = AlertSpec.available(HubVersion(0, 18, 7)).map { it.name }
        assertTrue("CPU" in old)
        assertFalse("SystemdFailed" in old)
        assertFalse("NetworkMonitorCert" in old)
        // A kind already in use stays editable even if the version looks too old.
        assertTrue("SystemdFailed" in AlertSpec.available(HubVersion(0, 18, 7), listOf("SystemdFailed")).map { it.name })
        val v0211 = AlertSpec.available(HubVersion(0, 21, 1)).map { it.name }
        assertTrue("NetworkMonitorCert" in v0211)
        val new = setOf("Inodes", "PackageUpdates", "Reboot")
        assertTrue(v0211.none { it in new })
        assertTrue(AlertSpec.available(HubVersion(0, 22, 0)).map { it.name }.containsAll(new))
        assertEquals(AlertSpec.ALL.size, AlertSpec.available(null).size)
    }

    @Test
    fun draftComesFromTheRuleOrTheDefaults() {
        val rule = AlertRecord(id = "a", system = "s1", name = "CPU", value = 73.4, min = 75.0)
        assertEquals(AlertDraft(true, 73.4, 60), AlertEditorRules.draftOf(cpu, rule))
        assertEquals(AlertDraft(false, 80.0, 10), AlertEditorRules.draftOf(cpu, null))
        val battery = AlertSpec.of("Battery")!!
        assertEquals(20.0, AlertEditorRules.draftOf(battery, null).value, 0.0)
        val failed = AlertSpec.of("SystemdFailed")!!
        assertEquals(0, AlertEditorRules.draftOf(failed, null).minutes)
    }

    @Test
    fun allSystemsTargetsOnlyLackingSystemsUnlessOverwriting() {
        val systems = listOf("s1", "s2", "s3")
        val alerts = listOf(
            AlertRecord(id = "a", system = "s1", name = "CPU"),
            AlertRecord(id = "b", system = "s2", name = "CPU"),
            AlertRecord(id = "c", system = "s2", name = "Memory"),
        )
        val lacking = AlertEditorRules.lacking(systems, alerts)
        assertEquals(setOf("s3"), AlertEditorRules.targets("CPU", false, systems, lacking))
        assertEquals(setOf("s1", "s3"), AlertEditorRules.targets("Memory", false, systems, lacking))
        assertEquals(systems.toSet(), AlertEditorRules.targets("CPU", true, systems, lacking))
        assertEquals(systems.toSet(), AlertEditorRules.targets("Disk", false, systems, lacking))
    }
}
