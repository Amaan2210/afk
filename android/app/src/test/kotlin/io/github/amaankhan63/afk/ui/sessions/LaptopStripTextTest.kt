package io.github.amaankhan63.afk.ui.sessions

import io.github.amaankhan63.afk.data.protocol.Battery
import io.github.amaankhan63.afk.data.protocol.Stats
import org.junit.Assert.assertEquals
import org.junit.Test

class LaptopStripTextTest {
    @Test fun ramSharesItsUnit() = assertEquals(
        "12.6/13.9 GB",
        ramText(Stats("t", 13_529_146_982, 14_924_902_400, 34.0, false))
    )

    @Test fun ramKeepsBothUnitsWhenTheyDiffer() = assertEquals(
        "700 MB / 13.9 GB",
        ramText(Stats("t", 734_003_200, 14_924_902_400, 34.0, false))
    )

    @Test fun batteryShowsPowerSource() {
        assertEquals("⚡82%", batteryText(Battery(82, pluggedIn = true, charging = true)))
        assertEquals("🔋40%", batteryText(Battery(40, pluggedIn = false, charging = false)))
    }
}
