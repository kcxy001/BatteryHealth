package com.abanana.abattery.data.health

import org.junit.Assert.*
import org.junit.Test

class HealthChartColorsTest {
    @Test fun customColorsRoundTripWithoutChangingWeightOpacity() {
        assertEquals("#12ABEF", HealthChartColors.normalize(" 12abef "))
        assertEquals(0xFF12ABEFL, HealthChartColors.argb("#12ABEF"))
        assertEquals("#12ABEF", HealthChartColors.hex(0xFF12ABEF.toInt()))
        for (invalid in listOf("", "#12345", "#GGGGGG", "#8012ABEF")) assertNull(HealthChartColors.normalize(invalid))
        assertNull(HealthChartColors.argb(null))
    }
}
