package com.abanana.abattery.data.health

import java.util.Locale

object HealthChartColors {
    fun normalize(value: String?): String? {
        val hex = value?.trim()?.removePrefix("#") ?: return null
        return if (hex.matches(Regex("[0-9a-fA-F]{6}"))) "#${hex.uppercase(Locale.ROOT)}" else null
    }
    fun argb(value: String?): Long? = normalize(value)?.removePrefix("#")?.toLong(16)?.or(0xFF000000L)
    fun hex(argb: Int): String = "#%06X".format(Locale.ROOT, argb and 0xFFFFFF)
}
