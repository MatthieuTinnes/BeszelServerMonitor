package app.matthieu.beszelservermonitor.ui

import app.matthieu.beszelservermonitor.data.local.RateUnit
import app.matthieu.beszelservermonitor.data.local.TempUnit
import app.matthieu.beszelservermonitor.data.local.UnitPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FormatUnitsTest {

    private lateinit var savedLocale: Locale

    @Before
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun tearDown() {
        Format.units = UnitPrefs()
        Locale.setDefault(savedLocale)
    }

    @Test
    fun temperatureFollowsTheChosenUnit() {
        assertEquals("60 °C", Format.temp(60.0))
        Format.units = UnitPrefs(temperature = TempUnit.FAHRENHEIT)
        assertEquals("140 °F", Format.temp(60.0))
        assertEquals("32 °F", Format.temp(0.0))
    }

    @Test
    fun ratesInBitsUseDecimalUnits() {
        assertEquals("1.5 Mbps", Format.rate(187_500, RateUnit.BITS))
        assertEquals("800 bps", Format.rate(100, RateUnit.BITS))
        assertEquals("1.5 KB/s", Format.rate(1500, RateUnit.BYTES))
    }

    @Test
    fun storageIsDecimalAndMemoryIsBinary() {
        assertEquals("2.0 TB", Format.bytes(2_000_000_000_000))
        assertEquals("16.0 GiB", Format.memory(16L * 1024 * 1024 * 1024))
        assertEquals("912 MiB", Format.megabytes(912.0))
    }

    @Test
    fun networkAndDiskUnitsAreIndependent() {
        Format.units = UnitPrefs(network = RateUnit.BITS)
        assertEquals("8.0 Kbps", Format.netRate(1000))
        assertEquals("1.0 KB/s", Format.diskRate(1000))
        Format.units = UnitPrefs(disk = RateUnit.BITS)
        assertEquals("1.0 KB/s", Format.netRate(1000))
        assertEquals("8.0 Kbps", Format.diskRate(1000))
    }
}
